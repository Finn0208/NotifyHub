package com.notifyhub.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import com.notifyhub.MessagingFixture;
import com.notifyhub.TestDatabaseConfiguration;
import com.notifyhub.common.CurrentUser;
import com.notifyhub.common.CurrentUserProvider;
import com.notifyhub.common.Role;
import com.notifyhub.provider.SendResult;
import com.notifyhub.provider.SmsProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 以實際的發送流程確認報表的扣點等於額度明細的 CAPTURE。放在這個套件才能直接呼叫背景程序。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@WithMockUser(roles = "ADMIN")
class ReportReconciliationTests {

	/** 台北時間 2020-01-01 23:59，扣款會發生在隔天。 */
	private static final Instant BEFORE_MIDNIGHT = Instant.parse("2020-01-01T15:59:00Z");

	private static final Instant AFTER_MIDNIGHT = Instant.parse("2020-01-01T16:01:00Z");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JsonMapper json;

	@Autowired
	private MessageDispatcher dispatcher;

	@Autowired
	private ReceiptChecker checker;

	@MockitoSpyBean
	private SmsProvider provider;

	@MockitoBean
	private CurrentUserProvider currentUserProvider;

	@MockitoBean
	private Clock clock;

	private final AtomicReference<Instant> now = new AtomicReference<>(BEFORE_MIDNIGHT);

	private MessagingFixture fixture;

	private long organizationId;

	private long templateId;

	@BeforeEach
	void useNewOrganization() {
		given(clock.instant()).willAnswer(invocation -> now.get());
		fixture = new MessagingFixture(jdbc);
		fixture.excludeExistingMessagesFromDispatch();
		organizationId = fixture.createOrganization(1000);
		templateId = fixture.createTemplate(organizationId, "{{name}}", "ACTIVE");
		given(currentUserProvider.currentUser())
			.willReturn(new CurrentUser(fixture.memberId(organizationId), organizationId, Role.ADMIN));
	}

	@Test
	void pointsEqualCapturedPointsOfTheSameMessages() throws Exception {
		long delivered = send("0912345678", 1);
		long undelivered = send("0912340004", 2);
		long failed = send("0912340001", 3);
		long retried = send("0987650001", 4);
		long cancelled = send("0912345679", 5);
		mvc.perform(post("/api/v1/messages/{id}/cancel", cancelled)).andExpect(status().isOk());

		now.set(AFTER_MIDNIGHT);
		long nextDay = send("0912345680", 3);
		dispatcher.dispatchDue();
		assertThat(fixture.status(failed)).isEqualTo("FAILED");
		assertThat(fixture.status(retried)).isEqualTo("FAILED");

		// 第二輪改為接受：預扣兩次、退還一次，只扣款一次
		willReturn(new SendResult.Accepted("mock", "mock-D-" + retried)).given(provider)
			.send(argThat(request -> request != null && request.messageId() == retried));
		mvc.perform(post("/api/v1/messages/{id}/retry", retried)).andExpect(status().isOk());
		dispatcher.dispatchDue();
		assertThat(fixture.ledger(retried)).containsExactly("RESERVE", "RELEASE", "RESERVE", "CAPTURE");
		assertThat(fixture.status(delivered)).isEqualTo("SENT");
		assertReportMatchesLedger();

		// 送達結果不影響扣點
		now.set(AFTER_MIDNIGHT.plus(Duration.ofMinutes(1)));
		checker.checkDue();
		assertThat(fixture.status(delivered)).isEqualTo("DELIVERED");
		assertThat(fixture.status(undelivered)).isEqualTo("UNDELIVERED");
		assertThat(fixture.status(nextDay)).isEqualTo("DELIVERED");
		assertReportMatchesLedger();
		fixture.assertBalance(organizationId, 1000 - 10, 0);
	}

	private void assertReportMatchesLedger() throws Exception {
		JsonNode daily = report("daily");
		assertThat(daily.size()).isEqualTo(2);
		// 1 + 2 + 4 點歸在建立日，雖然都在隔天才扣款
		assertThat(daily.get(0).get("points").asLong()).isEqualTo(7)
			.isEqualTo(captured("m.created_at < ?"));
		assertThat(daily.get(1).get("points").asLong()).isEqualTo(3)
			.isEqualTo(captured("m.created_at >= ?"));

		JsonNode templates = report("templates");
		assertThat(templates.size()).isEqualTo(1);
		assertThat(templates.get(0).get("points").asLong()).isEqualTo(10);
	}

	private long captured(String createdCondition) {
		return jdbc.queryForObject("""
				SELECT SUM(q.points) FROM quota_transactions q JOIN messages m ON m.id = q.message_id
				WHERE q.type = 'CAPTURE' AND q.organization_id = ? AND\s""" + createdCondition, Long.class,
				organizationId, OffsetDateTime.parse("2020-01-02T00:00:00+08:00"));
	}

	private JsonNode report(String name) throws Exception {
		return json.readTree(mvc
			.perform(get("/api/v1/reports/" + name).param("from", "2020-01-01").param("to", "2020-01-02"))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsByteArray()).get("items");
	}

	/** 中文每段 67 字。 */
	private long send(String phone, int segments) throws Exception {
		String body = json.writeValueAsString(Map.of("templateId", templateId, "phone", phone, "variables",
				Map.of("name", "字".repeat(segments == 1 ? 1 : 67 * segments))));
		JsonNode message = json.readTree(mvc
			.perform(post("/api/v1/messages").header("Idempotency-Key", UUID.randomUUID().toString())
				.contentType(MediaType.APPLICATION_JSON)
				.content(body))
			.andExpect(status().isAccepted())
			.andReturn()
			.getResponse()
			.getContentAsByteArray());
		assertThat(message.get("segments").asInt()).isEqualTo(segments);
		return message.get("id").asLong();
	}

}
