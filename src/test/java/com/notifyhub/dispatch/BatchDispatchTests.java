package com.notifyhub.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

import com.jayway.jsonpath.JsonPath;
import com.notifyhub.MessagingFixture;
import com.notifyhub.TestDatabaseConfiguration;
import com.notifyhub.common.CurrentUser;
import com.notifyhub.common.CurrentUserProvider;
import com.notifyhub.common.Role;
import com.notifyhub.message.AttemptFailure;
import com.notifyhub.message.ClaimedMessage;
import com.notifyhub.message.MessageClaimService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/**
 * 批次與預約訊息的背景處理。Clock 固定在遠早於資料庫的時間，與 {@link MessageDispatcherTests} 相同。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
@WithMockUser(roles = "ADMIN")
class BatchDispatchTests {

	private static final Instant NOW = Instant.parse("2020-01-01T00:00:00Z");

	private static final Duration LOCK = Duration.ofMinutes(2);

	private static final int QUOTA = 10_000;

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JsonMapper json;

	@Autowired
	private MessageDispatcher dispatcher;

	@Autowired
	private MessageRecovery recovery;

	@MockitoSpyBean
	private MessageClaimService claims;

	@MockitoBean
	private CurrentUserProvider currentUserProvider;

	@MockitoBean
	private Clock clock;

	private final AtomicReference<Instant> now = new AtomicReference<>(NOW);

	private MessagingFixture fixture;

	private long organizationId;

	private long templateId;

	@BeforeEach
	void useNewOrganization() {
		given(clock.instant()).willAnswer(invocation -> now.get());
		fixture = new MessagingFixture(jdbc);
		fixture.excludeExistingMessagesFromDispatch();
		organizationId = fixture.createOrganization(QUOTA);
		templateId = fixture.createTemplate(organizationId, "{{text}}", "ACTIVE");
		given(currentUserProvider.currentUser())
			.willReturn(new CurrentUser(fixture.memberId(organizationId), organizationId, Role.ADMIN));
	}

	@Test
	void thousandRecipientsAreCreatedAndSent() throws Exception {
		long id = createBatch(1000, null);
		assertThat(statusCounts(id)).isEqualTo(Map.of("PENDING", 1000));
		dispatchAll();

		assertThat(statusCounts(id)).isEqualTo(Map.of("SENT", 1000));
		assertLedgerMatchesStatus(id);
		// 段數為 1、2、3 循環
		fixture.assertBalance(organizationId, QUOTA - 1999, 0);
	}

	@Test
	void scheduledMessagesAreNotSentEarly() throws Exception {
		Instant scheduledAt = NOW.plus(Duration.ofDays(3));
		long id = createBatch(3, scheduledAt);
		submit("/api/v1/messages", Map.of("templateId", templateId, "phone", "0900005678", "variables",
				Map.of("text", "a"), "scheduledAt", scheduledAt.toString()));

		now.set(scheduledAt.minusMillis(1));
		assertThat(dispatcher.dispatchDue()).isZero();
		assertThat(statusCounts(id)).isEqualTo(Map.of("PENDING", 3));

		now.set(scheduledAt);
		assertThat(dispatcher.dispatchDue()).isEqualTo(4);
		assertThat(statusCounts(id)).isEqualTo(Map.of("SENT", 3));
	}

	/** 批次取消、單則取消、領取與回寫同時進行，另外建立其他批次，增加額度帳戶的競爭。 */
	@Test
	void cancelRacesHaveOneWinnerPerMessageAndNoDeadlock() throws Exception {
		long deadlocks = deadlockCount();
		Map<String, Integer> totals = new HashMap<>();
		for (int round = 0; round < 15; round++) {
			long id = createBatch(120, null);
			List<Long> messageIds = jdbc.queryForList("SELECT id FROM messages WHERE batch_id = ? ORDER BY id",
					Long.class, id);
			List<Callable<Integer>> tasks = new ArrayList<>();
			for (int worker = 0; worker < 4; worker++) {
				tasks.add(this::claimAndSaveResults);
			}
			for (int i = 0; i < 20; i++) {
				long messageId = messageIds.get(messageIds.size() - 1 - i * 3);
				tasks.add(() -> cancelStatus("/api/v1/messages/" + messageId));
				if (i == 3 || i == 6) {
					tasks.add(() -> cancelStatus("/api/v1/batches/" + id));
				}
			}
			tasks.add(() -> {
				createBatch(30, NOW.plus(Duration.ofDays(1)));
				return 0;
			});

			assertThat(MessagingFixture.runConcurrently(tasks)).allMatch(code -> code == 0 || code == 200 || code == 409);
			assertLedgerMatchesStatus(id);
			fixture.assertLedgerMatchesAccount(organizationId);
			statusCounts(id).forEach((status, count) -> totals.merge(status, count, Integer::sum));
			fixture.excludeExistingMessagesFromDispatch();
		}
		assertThat(deadlockCount()).isEqualTo(deadlocks);
		// 確認各方都有成功過，而不是其中一方總是先完成
		assertThat(totals).containsKeys("CANCELLED", "SENT", "FAILED");
	}

	@Test
	void databaseErrorsInBackgroundJobsAreLoggedWithoutPhone(CapturedOutput output) throws Exception {
		createBatch(1, null);
		RuntimeException failure = new DataIntegrityViolationException("value is (1, +886900005678)", new SQLException(
				"unique index 'uq_messages_batch_phone'. The duplicate key value is (1, +886900005678).", "23000", 2601));
		willThrow(failure).given(claims).markSent(any(), any(), any());
		willThrow(failure).given(claims).recover(any(), any());

		dispatcher.dispatchDue();
		now.set(NOW.plus(LOCK));
		recovery.recoverExpired();

		assertThat(output).contains("result could not be saved", "could not be recovered", "Caused by: ",
				"constraint=uq_messages_batch_phone")
			.doesNotContain("900005678");
	}

	/** 小批領取，拉長與取消重疊的時間；結果輪流為成功、等待重試、失敗。 */
	private int claimAndSaveResults() {
		List<ClaimedMessage> claimed;
		while (!(claimed = claims.claimDue(5, LOCK)).isEmpty()) {
			for (ClaimedMessage message : claimed) {
				boolean saved = switch ((int) (message.id() % 3)) {
					case 0 -> claims.markSent(message, "mock", "mock-D-" + message.id());
					case 1 -> claims.markUnsuccessful(message, new AttemptFailure(true, "TIMEOUT", null),
							now.get().plusSeconds(30));
					default -> claims.markUnsuccessful(message, new AttemptFailure(false, "INVALID_NUMBER", null), null);
				};
				assertThat(saved).isTrue();
			}
		}
		return 0;
	}

	/** 逐則確認明細與最終狀態一致，且每筆點數都等於該則的段數。 */
	private void assertLedgerMatchesStatus(long batchId) {
		Map<String, String> expected = Map.of("PENDING", "RESERVE", "RETRY_WAIT", "RESERVE", "SENT", "RESERVE,CAPTURE",
				"FAILED", "RESERVE,RELEASE", "CANCELLED", "RESERVE,RELEASE");
		jdbc.query("""
				SELECT m.id, m.status, STRING_AGG(t.type, ',') WITHIN GROUP (ORDER BY t.id) AS types,
				       SUM(CASE WHEN t.points <> m.segments THEN 1 ELSE 0 END) AS mismatched
				FROM messages m JOIN quota_transactions t ON t.message_id = m.id
				WHERE m.batch_id = ? GROUP BY m.id, m.status""", row -> {
			assertThat(row.getString("types")).as("message %d", row.getLong("id"))
				.isEqualTo(expected.get(row.getString("status")));
			assertThat(row.getInt("mismatched")).isZero();
		}, batchId);
		assertThat(jdbc.queryForObject("""
				SELECT COALESCE(SUM(t.points), 0) FROM quota_transactions t JOIN messages m ON m.id = t.message_id
				WHERE m.batch_id = ? AND m.status = 'CANCELLED' AND t.type = 'RELEASE'""", Long.class, batchId))
			.isEqualTo(jdbc.queryForObject("""
					SELECT COALESCE(SUM(segments), 0) FROM messages
					WHERE batch_id = ? AND status = 'CANCELLED'""", Long.class, batchId));
	}

	/** 啟動後累計的死結數。 */
	private long deadlockCount() {
		return jdbc.queryForObject("""
				SELECT cntr_value FROM sys.dm_os_performance_counters
				WHERE counter_name LIKE 'Number of Deadlocks/sec%' AND instance_name LIKE '[_]Total%'""", Long.class);
	}

	private Map<String, Integer> statusCounts(long batchId) {
		Map<String, Integer> counts = new HashMap<>();
		jdbc.query("SELECT status, COUNT(*) FROM messages WHERE batch_id = ? GROUP BY status",
				row -> {
					counts.put(row.getString(1), row.getInt(2));
				}, batchId);
		return counts;
	}

	private void dispatchAll() {
		while (dispatcher.dispatchDue() > 0) {
			// 每次最多領取 50 則
		}
	}

	private int cancelStatus(String path) throws Exception {
		return mvc.perform(post(path + "/cancel")).andReturn().getResponse().getStatus();
	}

	private long createBatch(int count, Instant scheduledAt) throws Exception {
		List<Map<String, Object>> recipients = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			int segments = i % 3 + 1;
			recipients.add(Map.of("phone", MessagingFixture.phone(i), "variables",
					Map.of("text", "a".repeat(segments == 1 ? 1 : segments * 153))));
		}
		Map<String, Object> body = new HashMap<>(
				Map.of("name", "批次", "templateId", templateId, "recipients", recipients));
		if (scheduledAt != null) {
			body.put("scheduledAt", scheduledAt.toString());
		}
		return submit("/api/v1/batches", body);
	}

	private long submit(String path, Map<String, Object> body) throws Exception {
		String response = mvc
			.perform(post(path).header("Idempotency-Key", UUID.randomUUID().toString())
				.contentType(MediaType.APPLICATION_JSON)
				.content(json.writeValueAsString(body)))
			.andExpect(status().isAccepted())
			.andReturn()
			.getResponse()
			.getContentAsString();
		return JsonPath.<Number>read(response, "$.id").longValue();
	}

}
