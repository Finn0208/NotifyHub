package com.notifyhub.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import com.jayway.jsonpath.JsonPath;
import com.notifyhub.MessagingFixture;
import com.notifyhub.TestDatabaseConfiguration;
import com.notifyhub.common.CurrentUser;
import com.notifyhub.common.CurrentUserProvider;
import com.notifyhub.common.Role;
import com.notifyhub.message.ClaimedMessage;
import com.notifyhub.message.MessageClaimService;
import com.notifyhub.provider.SmsProvider;
import com.notifyhub.provider.SmsRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Clock 固定在遠早於資料庫的時間，任何地方誤用資料庫時間都會使測試失敗。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class MessageDispatcherTests {

	private static final String MESSAGES = "/api/v1/messages";

	private static final Instant NOW = Instant.parse("2020-01-01T00:00:00Z");

	private static final Duration LOCK = Duration.ofMinutes(2);

	private static final int QUOTA = 1000;

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private MessageDispatcher dispatcher;

	@Autowired
	private MessageClaimService claims;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@MockitoSpyBean
	private SmsProvider provider;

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
		templateId = fixture.createTemplate(organizationId, "測試內容", "ACTIVE");
		given(currentUserProvider.currentUser()).willReturn(new CurrentUser(7, organizationId, Role.ADMIN));
	}

	@Test
	void acceptedMessageIsSentAndCaptured() throws Exception {
		long id = send("0900005678");
		assertThat(dispatcher.dispatchDue()).isEqualTo(1);

		mvc.perform(get(MESSAGES + "/" + id))
			.andExpect(jsonPath("$.status").value("SENT"))
			.andExpect(jsonPath("$.attemptCount").value(1))
			.andExpect(jsonPath("$.lastErrorCode").isEmpty())
			.andExpect(jsonPath("$.sentAt").value("2020-01-01T00:00:00Z"));
		assertThat(jdbc.queryForObject("SELECT provider_message_id FROM messages WHERE id = ?", String.class, id))
			.isEqualTo("mock-D-" + id);
		assertThat(fixture.ledger(id)).containsExactly("RESERVE", "CAPTURE");
		fixture.assertBalance(organizationId, QUOTA - 1, 0);
		assertThat(dispatcher.dispatchDue()).isZero();
	}

	/** 階段 5 之前，暫時性錯誤也直接失敗。 */
	@ParameterizedTest
	@CsvSource({ "0001, INVALID_NUMBER", "0002, TIMEOUT", "0003, PROVIDER_UNAVAILABLE" })
	void rejectedMessageFailsAndReleasesQuota(String suffix, String errorCode) throws Exception {
		long id = send("090000" + suffix);
		dispatcher.dispatchDue();

		mvc.perform(get(MESSAGES + "/" + id))
			.andExpect(jsonPath("$.status").value("FAILED"))
			.andExpect(jsonPath("$.attemptCount").value(1))
			.andExpect(jsonPath("$.lastErrorCode").value(errorCode))
			.andExpect(jsonPath("$.completedAt").value("2020-01-01T00:00:00Z"));
		assertThat(fixture.ledger(id)).containsExactly("RESERVE", "RELEASE");
		fixture.assertBalance(organizationId, QUOTA, 0);
	}

	@Test
	void unexpectedProviderExceptionFailsMessageWithoutLoggingItsText(CapturedOutput output) throws Exception {
		long id = send("0900005678");
		willThrow(new IllegalStateException("failed for +886900005678")).given(provider).send(any());
		dispatcher.dispatchDue();

		mvc.perform(get(MESSAGES + "/" + id))
			.andExpect(jsonPath("$.status").value("FAILED"))
			.andExpect(jsonPath("$.lastErrorCode").value("PROVIDER_UNAVAILABLE"));
		fixture.assertBalance(organizationId, QUOTA, 0);
		assertThat(output).contains("+8869****5678")
			.doesNotContain("900005678")
			.doesNotContain("測試內容");
	}

	@Test
	void claimAndTimestampsUseClockInsteadOfDatabaseTime() throws Exception {
		long id = send("0900005678");
		assertThat(time(id, "created_at")).isEqualTo(NOW);
		assertThat(time(id, "next_attempt_at")).isEqualTo(NOW);

		// 資料庫時間早已超過 next_attempt_at，但以 Clock 來看還沒到
		now.set(NOW.minusSeconds(1));
		assertThat(claims.claimDue(50, LOCK)).isEmpty();
		now.set(NOW.plusSeconds(1));
		assertThat(claims.claimDue(50, LOCK)).extracting(ClaimedMessage::id).containsExactly(id);
		assertThat(time(id, "locked_until")).isEqualTo(NOW.plusSeconds(121));
	}

	/** 第一個 worker 的領取交易尚未結束時，另一個 worker 不必等待，也不會領到相同訊息。 */
	@Test
	void secondWorkerSkipsRowsLockedByFirst() throws Exception {
		Set<Long> ids = sendMany(20);
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			List<ClaimedMessage> first = claims.claimDue(10, LOCK);
			List<ClaimedMessage> second = CompletableFuture.supplyAsync(() -> claims.claimDue(50, LOCK))
				.orTimeout(10, TimeUnit.SECONDS)
				.join();
			Set<Long> claimed = new HashSet<>();
			first.forEach(message -> claimed.add(message.id()));
			second.forEach(message -> claimed.add(message.id()));
			assertThat(first).hasSize(10);
			assertThat(second).hasSize(10);
			assertThat(claimed).isEqualTo(ids);
		});
	}

	@Test
	void concurrentWorkersSendEachMessageOnce() throws Exception {
		Set<Long> ids = sendMany(120);
		List<Long> sent = Collections.synchronizedList(new ArrayList<>());
		willAnswer(invocation -> {
			sent.add(invocation.<SmsRequest>getArgument(0).messageId());
			return invocation.callRealMethod();
		}).given(provider).send(any());

		Callable<Integer> worker = () -> {
			int total = 0;
			for (int i = 0; i < 10; i++) {
				total += dispatcher.dispatchDue();
			}
			return total;
		};
		assertThat(MessagingFixture.runConcurrently(List.of(worker, worker)).stream().mapToInt(Integer::intValue).sum())
			.isEqualTo(120);
		assertThat(sent).hasSize(120).containsExactlyInAnyOrderElementsOf(ids);
		fixture.assertBalance(organizationId, QUOTA - 120, 0);
	}

	@Test
	void cancelAndClaimHaveExactlyOneWinner() throws Exception {
		List<Long> ids = List.copyOf(sendMany(60));
		List<Callable<Integer>> tasks = new ArrayList<>();
		for (int i = 0; i < ids.size(); i++) {
			long id = ids.get(i);
			tasks.add(() -> cancelStatus(id));
			if (i % 5 == 0) {
				tasks.add(() -> {
					// 小批領取，拉長與取消重疊的時間
					claims.claimDue(5, LOCK).forEach(message -> claims.markSent(message, "mock", "mock-D-" + message.id()));
					return 0;
				});
			}
		}
		List<Integer> results = MessagingFixture.runConcurrently(tasks);

		assertThat(results).allMatch(code -> code == 0 || code == 200 || code == 409);
		long cancelled = 0;
		for (long id : ids) {
			String status = fixture.status(id);
			if (status.equals("CANCELLED")) {
				cancelled++;
				assertThat(fixture.ledger(id)).containsExactly("RESERVE", "RELEASE");
			}
			else {
				assertThat(status).isEqualTo("SENT");
				assertThat(fixture.ledger(id)).containsExactly("RESERVE", "CAPTURE");
			}
		}
		assertThat(results).filteredOn(code -> code == 200).hasSize((int) cancelled);
		fixture.assertBalance(organizationId, QUOTA - (ids.size() - cancelled), 0);
	}

	@Test
	void staleClaimCannotChangeStatusOrQuota() throws Exception {
		long id = send("0900005678");
		ClaimedMessage claim = claims.claimDue(50, LOCK).getFirst();
		ClaimedMessage stale = new ClaimedMessage(id, organizationId, claim.phone(), claim.content(),
				claim.segments(), 1, UUID.randomUUID());

		assertThat(claims.markSent(stale, "mock", "x")).isFalse();
		assertThat(claims.markFailed(stale, "TIMEOUT")).isFalse();
		assertThat(fixture.status(id)).isEqualTo("PROCESSING");
		fixture.assertBalance(organizationId, QUOTA - 1, 1);

		assertThat(claims.markSent(claim, "mock", "x")).isTrue();
		assertThat(claims.markFailed(claim, "TIMEOUT")).isFalse();
		assertThat(fixture.ledger(id)).containsExactly("RESERVE", "CAPTURE");
		fixture.assertBalance(organizationId, QUOTA - 1, 0);
	}

	@Test
	void providerIsCalledWithoutHoldingLocks() throws Exception {
		long id = send("0900005678");
		AtomicReference<String> statusDuringSend = new AtomicReference<>();
		willAnswer(invocation -> {
			// NOWAIT：若領取的交易還沒提交，這裡會直接失敗
			statusDuringSend.set(jdbc.queryForObject(
					"SELECT status FROM messages WITH (READCOMMITTEDLOCK, NOWAIT) WHERE id = ?", String.class, id));
			return invocation.callRealMethod();
		}).given(provider).send(any());
		dispatcher.dispatchDue();

		assertThat(statusDuringSend).hasValue("PROCESSING");
		assertThat(fixture.status(id)).isEqualTo("SENT");
	}

	@Test
	void ledgerMatchesAccountAfterConcurrentMixedOperations() throws Exception {
		List<Long> existing = List.copyOf(sendMany(40));
		List<Callable<Integer>> tasks = new ArrayList<>();
		for (int i = 0; i < 40; i++) {
			int number = i;
			tasks.add(() -> (int) send("090000000" + number % 6));
			tasks.add(() -> {
				int code = cancelStatus(existing.get(number));
				assertThat(code).isIn(200, 409);
				return code;
			});
			tasks.add(() -> {
				mvc.perform(post("/api/v1/quota/top-ups").header("Idempotency-Key", "mixed-" + number)
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"points\": 1}")).andExpect(status().isCreated());
				return 0;
			});
			if (i % 8 == 0) {
				tasks.add(dispatcher::dispatchDue);
			}
		}
		MessagingFixture.runConcurrently(tasks);
		while (dispatcher.dispatchDue() > 0) {
			// 送完剩下的訊息
		}

		assertThat(jdbc.queryForObject("""
				SELECT COUNT(*) FROM messages
				WHERE organization_id = ? AND status NOT IN ('SENT', 'FAILED', 'CANCELLED')""", Integer.class,
				organizationId))
			.isZero();
		assertThat(jdbc.queryForObject("""
				SELECT COALESCE(SUM(segments), 0) FROM messages WHERE organization_id = ? AND status = 'SENT'""",
				Long.class, organizationId))
			.satisfies(sent -> fixture.assertBalance(organizationId, QUOTA + 40 - sent, 0));
	}

	private Set<Long> sendMany(int count) throws Exception {
		Set<Long> ids = new HashSet<>();
		for (int i = 0; i < count; i++) {
			ids.add(send("0900005678"));
		}
		return ids;
	}

	private long send(String phone) throws Exception {
		String response = mvc
			.perform(post(MESSAGES).header("Idempotency-Key", UUID.randomUUID().toString())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"templateId\": %d, \"phone\": \"%s\"}".formatted(templateId, phone)))
			.andExpect(status().isAccepted())
			.andReturn()
			.getResponse()
			.getContentAsString();
		return JsonPath.<Number>read(response, "$.id").longValue();
	}

	private int cancelStatus(long id) throws Exception {
		return mvc.perform(post(MESSAGES + "/" + id + "/cancel")).andReturn().getResponse().getStatus();
	}

	private Instant time(long id, String column) {
		return jdbc.queryForObject("SELECT " + column + " FROM messages WHERE id = ?", OffsetDateTime.class, id)
			.toInstant();
	}

}
