package com.notifyhub.message;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import com.jayway.jsonpath.JsonPath;
import com.notifyhub.MessagingFixture;
import com.notifyhub.TestDatabaseConfiguration;
import com.notifyhub.common.CurrentUser;
import com.notifyhub.common.CurrentUserProvider;
import com.notifyhub.common.Role;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
@WithMockUser(roles = "ADMIN")
class BatchApiTests {

	private static final String BATCHES = "/api/v1/batches";

	private static final String MESSAGES = "/api/v1/messages";

	private static final Instant NOW = Instant.parse("2020-01-01T00:00:00Z");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JsonMapper json;

	@Autowired
	private BatchService service;

	@Autowired
	private EntityManager entityManager;

	@MockitoSpyBean
	private MessageBulkRepository bulkMessages;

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
		organizationId = fixture.createOrganization(1000);
		templateId = fixture.createTemplate(organizationId, "{{name}}", "ACTIVE");
		loginAs(organizationId);
	}

	@Test
	void createsMessagesAndReservesEachMessagesOwnSegments() throws Exception {
		// 段數交錯且跨越多個分段，若依順序對應 OUTPUT 就會寫錯點數
		List<Map<String, Object>> recipients = new ArrayList<>();
		long expected = 0;
		for (int i = 0; i < 450; i++) {
			int segments = i % 5 + 1;
			recipients.add(recipient(MessagingFixture.phone(i), textOfSegments(segments)));
			expected += segments;
		}
		jdbc.update("UPDATE quota_accounts SET available = 5000 WHERE organization_id = ?", organizationId);
		jdbc.update("UPDATE quota_transactions SET points = 5000 WHERE organization_id = ?", organizationId);
		long id = id(create("k1", body(recipients)).andExpect(status().isAccepted())
			.andExpect(jsonPath("$.totalCount").value(450))
			.andExpect(jsonPath("$.reservedPoints").value((int) expected)));

		for (int i = 0; i < 450; i++) {
			assertThat(jdbc.queryForMap("""
					SELECT m.segments, t.points, t.type FROM messages m
					JOIN quota_transactions t ON t.message_id = m.id
					WHERE m.batch_id = ? AND m.phone = ?""", id, "+886" + MessagingFixture.phone(i).substring(1)))
				.containsEntry("segments", i % 5 + 1)
				.containsEntry("points", (long) (i % 5 + 1))
				.containsEntry("type", "RESERVE");
		}
		fixture.assertBalance(organizationId, 5000 - expected, expected);
		mvc.perform(get(BATCHES + "/" + id))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("一月會員通知"))
			.andExpect(jsonPath("$.createdAt").value("2020-01-01T00:00:00Z"))
			.andExpect(jsonPath("$.cancelledAt").isEmpty())
			.andExpect(jsonPath("$.statusCounts.PENDING").value(450))
			.andExpect(jsonPath("$.statusCounts.SENT").value(0));
	}

	@Test
	void anyInvalidRecipientLeavesNoData() throws Exception {
		expectError(create("k1", body(List.of(recipient("0900005678", "小明"), recipient("+886900005678", "小華"),
				recipient("0212345678", " "), recipient(null, "小美"),
				recipient("0900005679", textOfSegments(6))))), 422, "INVALID_RECIPIENTS")
			.andExpect(jsonPath("$.errors[*].field", contains("recipients[1].phone", "recipients[2].phone",
					"recipients[2].variables.name", "recipients[3].phone", "recipients[4]")))
			.andExpect(content().string(not(containsString("900005678"))));
		expectError(create("k1", body(List.of(recipient("0900005678", "小明"),
				recipient("0900005679", textOfSegments(6))))), 422, "MESSAGE_TOO_LONG")
			.andExpect(jsonPath("$.errors[*].field", contains("recipients[1]")));
		assertNothingCreated();

		// 失敗的請求不占用 key
		create("k1", body(List.of(recipient("0900005678", "小明")))).andExpect(status().isAccepted());
	}

	@Test
	void insufficientQuotaLeavesNoData() throws Exception {
		List<Map<String, Object>> recipients = new ArrayList<>();
		for (int i = 0; i < 201; i++) {
			recipients.add(recipient(MessagingFixture.phone(i), textOfSegments(5)));
		}
		expectError(create("k1", body(recipients)), 422, "INSUFFICIENT_QUOTA");
		assertNothingCreated();
	}

	@Test
	void rejectsMalformedRequests() throws Exception {
		expectError(create("k1", body(List.of())), 400, "VALIDATION_FAILED")
			.andExpect(jsonPath("$.errors[*].field", contains("recipients")));
		expectError(create("k1", body(Collections.nCopies(1001, recipient("0900005678", "小明")))), 400,
				"VALIDATION_FAILED");
		expectError(create("k1", body(Collections.singletonList(null))), 400, "VALIDATION_FAILED");
		expectError(create("k1", Map.of()), 400, "VALIDATION_FAILED")
			.andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("name", "templateId", "recipients")));
		templateId = fixture.createTemplate(organizationId, "內容", "DRAFT");
		expectError(create("k1", body(List.of(recipient("0900005678", "小明")))), 409, "INVALID_STATE");
		assertNothingCreated();
	}

	@Test
	void repeatedRequestReturnsOriginalBatch() throws Exception {
		Map<String, Object> request = new HashMap<>(body(List.of(recipient("0900005678", textOfSegments(2)))));
		request.put("scheduledAt", "2020-01-02T08:00:00+08:00");
		String original = create("same", request).andExpect(status().isAccepted())
			.andReturn()
			.getResponse()
			.getContentAsString();

		// 預約時間已過、模板已封存、號碼與時區寫法不同，仍視為相同內容
		now.set(NOW.plus(Duration.ofDays(2)));
		jdbc.update("UPDATE templates SET status = 'ARCHIVED' WHERE id = ?", templateId);
		request.put("recipients", List.of(recipient("+886900005678", textOfSegments(2))));
		request.put("scheduledAt", "2020-01-02T00:00:00Z");
		create("same", request).andExpect(status().isAccepted()).andExpect(content().json(original));

		request.put("scheduledAt", "2020-01-02T00:00:01Z");
		expectError(create("same", request), 409, "IDEMPOTENCY_CONFLICT");
		fixture.assertBalance(organizationId, 998, 2);
	}

	@Test
	void concurrentIdenticalRequestsCreateOneBatch() throws Exception {
		CreateBatchRequest request = new CreateBatchRequest("批次", templateId,
				List.of(new CreateBatchRequest.Recipient("0900005678", Map.of("name", "小明")),
						new CreateBatchRequest.Recipient("0900005679", Map.of("name", "小華"))),
				null);
		List<CreateBatchResponse> results = MessagingFixture
			.runConcurrently(Collections.nCopies(20, () -> service.create("same", request)));
		assertThat(results).hasSize(20).containsOnly(results.getFirst());
		fixture.assertBalance(organizationId, 998, 2);
	}

	@Test
	void scheduleMustBeInTheFutureWithin90Days() throws Exception {
		Instant limit = NOW.plus(Duration.ofDays(90));
		Map<String, Object> batch = new HashMap<>(body(List.of(recipient("0900005678", "小明"))));
		Map<String, Object> single = new HashMap<>(
				Map.of("templateId", templateId, "phone", "0900005678", "variables", Map.of("name", "小明")));
		for (Instant invalid : List.of(NOW.minusSeconds(1), NOW, limit.plusSeconds(1))) {
			batch.put("scheduledAt", invalid.toString());
			single.put("scheduledAt", invalid.toString());
			expectError(create("k1", batch), 400, "VALIDATION_FAILED")
				.andExpect(jsonPath("$.errors[*].field", contains("scheduledAt")));
			expectError(send("k1", single), 400, "VALIDATION_FAILED")
				.andExpect(jsonPath("$.errors[*].field", contains("scheduledAt")));
		}
		assertNothingCreated();

		batch.put("scheduledAt", limit.toString());
		create("k1", batch).andExpect(status().isAccepted());
		single.put("scheduledAt", NOW.plusSeconds(1).toString());
		send("k1", single).andExpect(status().isAccepted())
			.andExpect(jsonPath("$.scheduledAt").value("2020-01-01T00:00:01Z"));
		// 單筆的雜湊包含預約時間
		single.put("scheduledAt", NOW.plusSeconds(2).toString());
		expectError(send("k1", single), 409, "IDEMPOTENCY_CONFLICT");
	}

	@Test
	void hashOfUnscheduledMessageIsUnchanged() {
		// 開放預約之前的算法所得的值，改變會使既有的 key 無法重送
		assertThat(new SendMessageRequest(12L, "0900005678", Map.of("name", "小明"), null).hash())
			.isEqualTo("8b590cd9d0741b59f3022da97dc840409a3adaa90784566ef3cc3d441e0d7235");
	}

	@Test
	void cancelReleasesOnlyUnsentMessages() throws Exception {
		long id = id(create("k1", body(List.of(recipient("0900005671", textOfSegments(1)),
				recipient("0900005672", textOfSegments(2)), recipient("0900005673", textOfSegments(3)),
				recipient("0900005674", textOfSegments(4))))));
		setStatus(id, "+886900005672", "RETRY_WAIT");
		setStatus(id, "+886900005673", "PROCESSING");
		setStatus(id, "+886900005674", "PROCESSING");
		mvc.perform(post(BATCHES + "/" + id + "/cancel"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.cancelledAt").value("2020-01-01T00:00:00Z"))
			.andExpect(jsonPath("$.statusCounts.CANCELLED").value(2))
			.andExpect(jsonPath("$.statusCounts.PROCESSING").value(2));
		fixture.assertBalance(organizationId, 993, 7);

		// 當時正在處理的訊息之後等待重試，可以再次取消，並保留第一次取消的時間
		now.set(NOW.plusSeconds(60));
		setStatus(id, "+886900005673", "RETRY_WAIT");
		mvc.perform(post(BATCHES + "/" + id + "/cancel"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.cancelledAt").value("2020-01-01T00:00:00Z"))
			.andExpect(jsonPath("$.statusCounts.CANCELLED").value(3));
		expectError(mvc.perform(post(BATCHES + "/" + id + "/cancel")), 409, "INVALID_STATE");
		fixture.assertBalance(organizationId, 996, 4);
	}

	@Test
	void cancelWithNothingToCancelLeavesNoTrace() throws Exception {
		long id = id(create("k1", body(List.of(recipient("0900005678", "小明")))));
		setStatus(id, "+886900005678", "SENT");
		expectError(mvc.perform(post(BATCHES + "/" + id + "/cancel")), 409, "INVALID_STATE");
		mvc.perform(get(BATCHES + "/" + id)).andExpect(jsonPath("$.cancelledAt").isEmpty());
	}

	@Test
	void batchesAndMessagesAreListedPerOrganization() throws Exception {
		int first = (int) id(create("k1", body(List.of(recipient("0900005678", "小明")))));
		int second = (int) id(create("k2", body(List.of(recipient("0900005678", "小明"),
				recipient("0900005679", "小華")))));
		mvc.perform(get(BATCHES)).andExpect(jsonPath("$.items[*].id", contains(second, first)));
		mvc.perform(get(BATCHES).param("size", "1").param("page", "1"))
			.andExpect(jsonPath("$.items[*].id", contains(first)))
			.andExpect(jsonPath("$.totalItems").value(2));
		mvc.perform(get(MESSAGES).param("batchId", "" + second)).andExpect(jsonPath("$.totalItems").value(2));
		mvc.perform(get(MESSAGES)).andExpect(jsonPath("$.totalItems").value(3));

		loginAs(fixture.createOrganization(10));
		mvc.perform(get(BATCHES)).andExpect(jsonPath("$.items", empty()));
		mvc.perform(get(MESSAGES).param("batchId", "" + second)).andExpect(jsonPath("$.items", empty()));
		expectError(mvc.perform(get(BATCHES + "/" + first)), 404, "NOT_FOUND");
		expectError(mvc.perform(post(BATCHES + "/" + first + "/cancel")), 404, "NOT_FOUND");
		fixture.assertBalance(organizationId, 997, 3);
	}

	@Test
	void duplicatePhoneFromJdbcIsNotLogged(CapturedOutput output) throws Exception {
		AtomicReference<Throwable> thrown = new AtomicReference<>();
		// 略過號碼檢查，直接重複寫入同一則，觸發真正的 uq_messages_batch_phone 衝突
		willAnswer(invocation -> {
			List<BatchMessage> messages = invocation.getArgument(1);
			invocation.getArguments()[1] = List.of(messages.getFirst(), messages.getFirst());
			return recordFailure(thrown, invocation::callRealMethod);
		}).given(bulkMessages).insertAll(any(), any());

		assertViolationIsNotLogged(output, thrown);
	}

	@Test
	void duplicatePhoneFromHibernateIsNotLogged(CapturedOutput output) throws Exception {
		AtomicReference<Throwable> thrown = new AtomicReference<>();
		willAnswer(invocation -> {
			invocation.callRealMethod();
			MessageBatch batch = invocation.getArgument(0);
			return recordFailure(thrown, () -> entityManager.createNativeQuery("""
					INSERT INTO messages (organization_id, template_id, batch_id, phone, content, encoding, segments,
					                      created_by, created_at)
					SELECT organization_id, template_id, batch_id, phone, content, encoding, segments, created_by,
					       created_at
					FROM messages WHERE batch_id = :batchId""").setParameter("batchId", batch.getId()).executeUpdate());
		}).given(bulkMessages).insertAll(any(), any());

		assertViolationIsNotLogged(output, thrown);
	}

	private void assertViolationIsNotLogged(CapturedOutput output, AtomicReference<Throwable> thrown)
			throws Exception {
		expectError(create("k1", body(List.of(recipient("0900005678", "機密內容")))), 500, "INTERNAL_ERROR")
			.andExpect(content().string(not(containsString("900005678"))));
		// 先確認例外真的帶有完整號碼，否則這個測試沒有意義
		assertThat(rootCause(thrown.get())).hasMessageContaining("+886900005678");
		assertThat(output).contains("Unhandled exception", "Caused by: ", "constraint=uq_messages_batch_phone",
				"BatchService.create")
			.doesNotContain("900005678", "機密內容");
		assertNothingCreated();
	}

	private static Object recordFailure(AtomicReference<Throwable> thrown, ThrowingSupplier action) throws Throwable {
		try {
			return action.get();
		}
		catch (Throwable ex) {
			thrown.set(ex);
			throw ex;
		}
	}

	private static Throwable rootCause(Throwable ex) {
		return ex.getCause() == null ? ex : rootCause(ex.getCause());
	}

	private interface ThrowingSupplier {

		Object get() throws Throwable;

	}

	private void assertNothingCreated() {
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM message_batches WHERE organization_id = ?", Integer.class,
				organizationId))
			.isZero();
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM messages WHERE organization_id = ?", Integer.class,
				organizationId))
			.isZero();
		fixture.assertBalance(organizationId, 1000, 0);
	}

	private void setStatus(long batchId, String phone, String status) {
		assertThat(jdbc.update("UPDATE messages SET status = ? WHERE batch_id = ? AND phone = ?", status, batchId,
				phone))
			.isEqualTo(1);
	}

	private void loginAs(long organizationId) {
		given(currentUserProvider.currentUser())
			.willReturn(new CurrentUser(fixture.memberId(organizationId), organizationId, Role.ADMIN));
	}

	private Map<String, Object> body(List<Map<String, Object>> recipients) {
		return Map.of("name", " 一月會員通知 ", "templateId", templateId, "recipients", recipients);
	}

	private static Map<String, Object> recipient(String phone, String name) {
		Map<String, Object> recipient = new HashMap<>();
		recipient.put("phone", phone);
		recipient.put("variables", Map.of("name", name));
		return recipient;
	}

	/** UCS-2 單則最多 70 字，長簡訊每段 67 字。 */
	private static String textOfSegments(int segments) {
		return "名".repeat(segments == 1 ? 1 : segments * 67);
	}

	private ResultActions create(String key, Map<String, Object> body) throws Exception {
		return submit(BATCHES, key, body);
	}

	private ResultActions send(String key, Map<String, Object> body) throws Exception {
		return submit(MESSAGES, key, body);
	}

	private ResultActions submit(String path, String key, Map<String, Object> body) throws Exception {
		return mvc.perform(post(path)
			.header("Idempotency-Key", key)
			.contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(body)));
	}

	private static long id(ResultActions result) throws Exception {
		return JsonPath.<Number>read(result.andReturn().getResponse().getContentAsString(), "$.id").longValue();
	}

	private static ResultActions expectError(ResultActions result, int status, String code) throws Exception {
		return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
	}

}
