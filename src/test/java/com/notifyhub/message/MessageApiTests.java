package com.notifyhub.message;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import com.jayway.jsonpath.JsonPath;
import com.notifyhub.MessagingFixture;
import com.notifyhub.TestDatabaseConfiguration;
import com.notifyhub.common.ApiException;
import com.notifyhub.common.CurrentUser;
import com.notifyhub.common.CurrentUserProvider;
import com.notifyhub.common.ErrorCode;
import com.notifyhub.common.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/**
 * 每個測試建立自己的企業，因此不需要清除資料。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@WithMockUser(roles = "ADMIN")
class MessageApiTests {

	private static final String MESSAGES = "/api/v1/messages";

	private static final String PHONE = "0900005678";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JsonMapper json;

	@Autowired
	private MessageService service;

	@MockitoBean
	private CurrentUserProvider currentUserProvider;

	private MessagingFixture fixture;

	private long organizationId;

	private long templateId;

	@BeforeEach
	void useNewOrganization() {
		fixture = new MessagingFixture(jdbc);
		organizationId = fixture.createOrganization(10);
		templateId = fixture.createTemplate(organizationId, "{{name}} 您好", "ACTIVE");
		loginAs(organizationId);
	}

	@Test
	void sendCreatesPendingMessageAndReservesQuota() throws Exception {
		// 71 字的 UCS-2 為 2 則
		long id = id(send("k1", body(PHONE, "名".repeat(68))).andExpect(status().isAccepted())
			.andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.phone").value("+886900005678"))
			.andExpect(jsonPath("$.encoding").value("UCS2"))
			.andExpect(jsonPath("$.segments").value(2)));

		mvc.perform(get(MESSAGES + "/" + id))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.templateId").value(templateId))
			.andExpect(jsonPath("$.content").value("名".repeat(68) + " 您好"))
			.andExpect(jsonPath("$.attemptCount").value(0))
			.andExpect(jsonPath("$.lastErrorCode").isEmpty());
		assertThat(fixture.ledger(id)).containsExactly("RESERVE");
		fixture.assertBalance(organizationId, 8, 2);
	}

	@Test
	void repeatedRequestReturnsOriginalMessageEvenAfterTemplateIsArchived() throws Exception {
		long id = id(send("same", body(PHONE, "小明")));
		jdbc.update("UPDATE templates SET status = 'ARCHIVED' WHERE id = ?", templateId);

		// 同一號碼的另一種寫法也是相同內容
		assertThat(id(send("same", body("+886900005678", "小明")).andExpect(status().isAccepted()))).isEqualTo(id);
		mvc.perform(post(MESSAGES + "/" + id + "/cancel")).andExpect(status().isOk());
		send("same", body(PHONE, "小明")).andExpect(status().isAccepted())
			.andExpect(jsonPath("$.status").value("CANCELLED"));
		assertThat(countMessages()).isEqualTo(1);
	}

	@Test
	void sameKeyWithDifferentContentIsRejected() throws Exception {
		send("same", body(PHONE, "小明")).andExpect(status().isAccepted());
		expectError(send("same", body(PHONE, "小華")), 409, "IDEMPOTENCY_CONFLICT");
		expectError(send("same", body("0900005679", "小明")), 409, "IDEMPOTENCY_CONFLICT");
		fixture.assertBalance(organizationId, 9, 1);

		// key 區分大小寫，且只在同一企業內唯一
		send("SAME", body(PHONE, "小明")).andExpect(status().isAccepted());
		loginAs(fixture.createOrganization(10));
		templateId = fixture.createTemplate(currentUserProvider.currentUser().organizationId(), "內容", "ACTIVE");
		send("same", body(PHONE, "小明")).andExpect(status().isAccepted());
	}

	@Test
	void concurrentIdenticalRequestsCreateOneMessage() throws Exception {
		SendMessageRequest request = new SendMessageRequest(templateId, PHONE, Map.of("name", "小明"), null);
		List<MessageResponse> results = MessagingFixture
			.runConcurrently(Collections.nCopies(20, () -> service.send("same", request)));

		assertThat(results).hasSize(20).containsOnly(results.getFirst());
		assertThat(countMessages()).isEqualTo(1);
		fixture.assertBalance(organizationId, 9, 1);
	}

	@Test
	void insufficientQuotaLeavesNoMessageAndKeyCanBeReused() throws Exception {
		jdbc.update("UPDATE quota_accounts SET available = 0 WHERE organization_id = ?", organizationId);
		expectError(send("k1", body(PHONE, "小明")), 422, "INSUFFICIENT_QUOTA");
		assertThat(countMessages()).isZero();

		jdbc.update("UPDATE quota_accounts SET available = 10 WHERE organization_id = ?", organizationId);
		send("k1", body(PHONE, "小明")).andExpect(status().isAccepted());
		fixture.assertBalance(organizationId, 9, 1);
	}

	@Test
	void concurrentRequestsNeverOverspend() throws Exception {
		List<Callable<Boolean>> tasks = new ArrayList<>();
		for (int i = 0; i < 25; i++) {
			String key = "k" + i;
			tasks.add(() -> {
				try {
					service.send(key, new SendMessageRequest(templateId, PHONE, Map.of("name", "小明"), null));
					return true;
				}
				catch (ApiException ex) {
					assertThat(ex.code()).isEqualTo(ErrorCode.INSUFFICIENT_QUOTA);
					return false;
				}
			});
		}
		assertThat(MessagingFixture.runConcurrently(tasks)).filteredOn(Boolean::booleanValue).hasSize(10);
		assertThat(countMessages()).isEqualTo(10);
		fixture.assertBalance(organizationId, 0, 10);
	}

	@Test
	void rejectsInvalidRecipient() throws Exception {
		expectError(send("k1", body("0212345678", "小明")), 422, "INVALID_RECIPIENTS")
			.andExpect(jsonPath("$.errors[0].field").value("phone"));
		expectError(send("k1", body(PHONE, " ")), 422, "INVALID_RECIPIENTS")
			.andExpect(jsonPath("$.errors[0].field").value("variables.name"));
		expectError(send("k1", Map.of("templateId", templateId, "phone", PHONE)), 422, "INVALID_RECIPIENTS");
		expectError(send("k1", body(PHONE, "名".repeat(400))), 422, "MESSAGE_TOO_LONG");
		assertThat(countMessages()).isZero();
	}

	@Test
	void rejectsMissingFieldsAndSchedule() throws Exception {
		expectError(send("k1", Map.of("phone", PHONE)), 400, "VALIDATION_FAILED")
			.andExpect(jsonPath("$.errors[0].field").value("templateId"));
		expectError(send("k1", Map.of("templateId", templateId)), 400, "VALIDATION_FAILED")
			.andExpect(jsonPath("$.errors[0].field").value("phone"));
		Map<String, Object> scheduled = new HashMap<>(body(PHONE, "小明"));
		scheduled.put("scheduledAt", "2030-01-01T00:00:00Z");
		expectError(send("k1", scheduled), 400, "VALIDATION_FAILED")
			.andExpect(jsonPath("$.errors[0].field").value("scheduledAt"));
		expectError(send(" ", body(PHONE, "小明")), 400, "VALIDATION_FAILED");
		expectError(send("a".repeat(101), body(PHONE, "小明")), 400, "VALIDATION_FAILED");
		expectError(mvc.perform(post(MESSAGES).contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(body(PHONE, "小明")))), 400, "VALIDATION_FAILED");
		assertThat(countMessages()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = { "DRAFT", "ARCHIVED" })
	void onlyActiveTemplateCanBeSent(String templateStatus) throws Exception {
		templateId = fixture.createTemplate(organizationId, "內容", templateStatus);
		expectError(send("k1", body(PHONE, "小明")), 409, "INVALID_STATE");
	}

	@Test
	void otherOrganizationsDataIsNotAccessible() throws Exception {
		long id = id(send("k1", body(PHONE, "小明")));
		loginAs(fixture.createOrganization(10));

		mvc.perform(get(MESSAGES)).andExpect(jsonPath("$.items", empty()));
		expectError(mvc.perform(get(MESSAGES + "/" + id)), 404, "NOT_FOUND");
		expectError(mvc.perform(post(MESSAGES + "/" + id + "/cancel")), 404, "NOT_FOUND");
		expectError(send("k1", body(PHONE, "小明")), 404, "NOT_FOUND");
		assertThat(fixture.status(id)).isEqualTo("PENDING");
		fixture.assertBalance(organizationId, 9, 1);
	}

	@Test
	void cancelReleasesQuotaOnce() throws Exception {
		long id = id(send("k1", body(PHONE, "小明")));
		mvc.perform(post(MESSAGES + "/" + id + "/cancel"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("CANCELLED"))
			.andExpect(jsonPath("$.completedAt").isNotEmpty());
		expectError(mvc.perform(post(MESSAGES + "/" + id + "/cancel")), 409, "INVALID_STATE");
		assertThat(fixture.ledger(id)).containsExactly("RESERVE", "RELEASE");
		fixture.assertBalance(organizationId, 10, 0);
	}

	@Test
	void concurrentCancelsReleaseOnce() throws Exception {
		long id = id(send("k1", body(PHONE, "小明")));
		List<Boolean> results = MessagingFixture.runConcurrently(Collections.nCopies(10, () -> {
			try {
				service.cancel(id);
				return true;
			}
			catch (ApiException ex) {
				assertThat(ex.code()).isEqualTo(ErrorCode.INVALID_STATE);
				return false;
			}
		}));
		assertThat(results).filteredOn(Boolean::booleanValue).hasSize(1);
		fixture.assertBalance(organizationId, 10, 0);
	}

	@ParameterizedTest
	@ValueSource(strings = { "PROCESSING", "SENT", "DELIVERED", "UNDELIVERED", "FAILED" })
	void cannotCancelAfterDispatchStarted(String messageStatus) throws Exception {
		long id = id(send("k1", body(PHONE, "小明")));
		jdbc.update("UPDATE messages SET status = ? WHERE id = ?", messageStatus, id);
		expectError(mvc.perform(post(MESSAGES + "/" + id + "/cancel")), 409, "INVALID_STATE");
		fixture.assertBalance(organizationId, 9, 1);
	}

	@Test
	void manualRetryReservesAgainAndClearsPreviousResult() throws Exception {
		long id = failedMessage();
		mvc.perform(post(MESSAGES + "/" + id + "/retry"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.attemptCount").value(1))
			.andExpect(jsonPath("$.lastErrorCode").isEmpty())
			.andExpect(jsonPath("$.completedAt").isEmpty())
			.andExpect(jsonPath("$.sentAt").isEmpty())
			.andExpect(jsonPath("$.attempts.length()").value(1))
			.andExpect(jsonPath("$.attempts[0].errorCode").value("INVALID_NUMBER"));
		assertThat(jdbc.queryForMap("""
				SELECT max_attempts, completed_at, last_error_code, provider, provider_message_id, sent_at,
				       claim_token, locked_until
				FROM messages WHERE id = ?""", id)).containsEntry("max_attempts", 5)
			.satisfies(row -> assertThat(row.entrySet()).filteredOn(entry -> !entry.getKey().equals("max_attempts"))
				.allMatch(entry -> entry.getValue() == null));
		assertThat(fixture.ledger(id)).containsExactly("RESERVE", "RELEASE", "RESERVE");
		fixture.assertBalance(organizationId, 9, 1);
	}

	@Test
	void manualRetryWithoutQuotaLeavesMessageFailed() throws Exception {
		long id = failedMessage();
		for (int i = 0; i < 10; i++) {
			send("other" + i, body(PHONE, "小明")).andExpect(status().isAccepted());
		}
		Map<String, Object> before = jdbc.queryForMap("SELECT * FROM messages WHERE id = ?", id);
		expectError(mvc.perform(post(MESSAGES + "/" + id + "/retry")), 422, "INSUFFICIENT_QUOTA");

		assertThat(fixture.status(id)).isEqualTo("FAILED");
		assertThat(jdbc.queryForMap("SELECT * FROM messages WHERE id = ?", id)).isEqualTo(before);
		assertThat(fixture.ledger(id)).containsExactly("RESERVE", "RELEASE");
		fixture.assertBalance(organizationId, 0, 10);
	}

	@Test
	void concurrentManualRetriesSucceedOnce() throws Exception {
		long id = failedMessage();
		List<Boolean> results = MessagingFixture.runConcurrently(Collections.nCopies(10, () -> {
			try {
				service.retry(id);
				return true;
			}
			catch (ApiException ex) {
				assertThat(ex.code()).isEqualTo(ErrorCode.INVALID_STATE);
				return false;
			}
		}));
		assertThat(results).filteredOn(Boolean::booleanValue).hasSize(1);
		assertThat(fixture.ledger(id)).containsExactly("RESERVE", "RELEASE", "RESERVE");
		fixture.assertBalance(organizationId, 9, 1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "PENDING", "PROCESSING", "RETRY_WAIT", "SENT", "DELIVERED", "UNDELIVERED", "CANCELLED" })
	void onlyFailedMessageCanBeRetried(String messageStatus) throws Exception {
		long id = id(send("k1", body(PHONE, "小明")));
		jdbc.update("UPDATE messages SET status = ? WHERE id = ?", messageStatus, id);
		expectError(mvc.perform(post(MESSAGES + "/" + id + "/retry")), 409, "INVALID_STATE");
		fixture.assertBalance(organizationId, 9, 1);
	}

	@Test
	void otherOrganizationsMessageCannotBeRetried() throws Exception {
		long id = failedMessage();
		loginAs(fixture.createOrganization(10));
		expectError(mvc.perform(post(MESSAGES + "/" + id + "/retry")), 404, "NOT_FOUND");
		assertThat(fixture.status(id)).isEqualTo("FAILED");
	}

	@Test
	void messagesAreFilteredSortedAndPaged() throws Exception {
		int first = (int) id(send("k1", body(PHONE, "小明")));
		int second = (int) id(send("k2", body("0900005679", "小明")));
		int third = (int) id(send("k3", body(PHONE, "小明")));
		jdbc.update("UPDATE messages SET created_at = '2026-12-01T00:00:00Z' WHERE id = ?", first);
		jdbc.update("UPDATE messages SET created_at = '2026-12-02T00:00:00Z' WHERE id IN (?, ?)", second, third);
		jdbc.update("UPDATE messages SET status = 'FAILED' WHERE id = ?", second);

		// 時間相同時以 id 排序
		mvc.perform(get(MESSAGES))
			.andExpect(jsonPath("$.items[*].id", contains(third, second, first)))
			.andExpect(jsonPath("$.totalItems").value(3));
		mvc.perform(get(MESSAGES).param("page", "1").param("size", "2"))
			.andExpect(jsonPath("$.items[*].id", contains(first)));
		mvc.perform(get(MESSAGES).param("status", "FAILED"))
			.andExpect(jsonPath("$.items[*].id", contains(second)));
		mvc.perform(get(MESSAGES).param("phone", PHONE))
			.andExpect(jsonPath("$.items[*].id", contains(third, first)));
		mvc.perform(get(MESSAGES).param("phone", "+886900005679"))
			.andExpect(jsonPath("$.items[*].id", contains(second)));
		// 包含 from，不包含 to
		mvc.perform(get(MESSAGES).param("from", "2026-12-01T08:00:00+08:00").param("to", "2026-12-02T00:00:00Z"))
			.andExpect(jsonPath("$.items[*].id", contains(first)));
		expectError(mvc.perform(get(MESSAGES).param("phone", "%")), 400, "VALIDATION_FAILED");
		expectError(mvc.perform(
				get(MESSAGES).param("from", "2026-12-02T00:00:00Z").param("to", "2026-12-01T00:00:00Z")), 400,
				"VALIDATION_FAILED");
	}

	private void loginAs(long organizationId) {
		given(currentUserProvider.currentUser())
			.willReturn(new CurrentUser(fixture.memberId(organizationId), organizationId, Role.ADMIN));
	}

	/** 已失敗一次並退還額度的訊息；結果欄位刻意全部填值，用來確認重試時會清除。 */
	private long failedMessage() throws Exception {
		long id = id(send("failed", body(PHONE, "小明")));
		jdbc.update("""
				UPDATE messages
				SET status = 'FAILED', attempt_count = 1, next_attempt_at = NULL, last_error_code = 'INVALID_NUMBER',
				    completed_at = created_at, provider = 'mock', provider_message_id = 'old', sent_at = created_at
				WHERE id = ?""", id);
		jdbc.update("""
				INSERT INTO message_attempts (message_id, attempt_no, result, error_code, started_at, finished_at)
				SELECT id, 1, 'PERMANENT_ERROR', 'INVALID_NUMBER', created_at, created_at FROM messages WHERE id = ?""",
				id);
		jdbc.update("""
				INSERT INTO quota_transactions (organization_id, message_id, type, points)
				VALUES (?, ?, 'RELEASE', 1)""", organizationId, id);
		jdbc.update("UPDATE quota_accounts SET available = available + 1, reserved = reserved - 1 WHERE organization_id = ?",
				organizationId);
		return id;
	}

	private Map<String, Object> body(String phone, String name) {
		return Map.of("templateId", templateId, "phone", phone, "variables", Map.of("name", name));
	}

	private ResultActions send(String key, Map<String, Object> body) throws Exception {
		return mvc.perform(post(MESSAGES).header("Idempotency-Key", key)
			.contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(body)));
	}

	private static long id(ResultActions result) throws Exception {
		return JsonPath.<Number>read(result.andReturn().getResponse().getContentAsString(), "$.id").longValue();
	}

	private int countMessages() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM messages WHERE organization_id = ?", Integer.class,
				organizationId);
	}

	private static ResultActions expectError(ResultActions result, int status, String code) throws Exception {
		return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
	}

}
