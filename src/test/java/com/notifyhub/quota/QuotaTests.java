package com.notifyhub.quota;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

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
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 每個測試建立自己的企業，因此不需要清除資料。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@WithMockUser(roles = "ADMIN")
class QuotaTests {

	private static final String QUOTA = "/api/v1/quota";

	private static final String TOP_UPS = QUOTA + "/top-ups";

	private static final String TRANSACTIONS = QUOTA + "/transactions";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private QuotaService service;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@MockitoBean
	private CurrentUserProvider currentUserProvider;

	private long organizationId;

	private long memberId;

	@BeforeEach
	void useNewOrganization() {
		organizationId = createOrganization();
		memberId = new MessagingFixture(jdbc).memberId(organizationId);
		loginAs(organizationId);
	}

	@Test
	void organizationWithoutAccountHasNoQuota() throws Exception {
		mvc.perform(get(QUOTA))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.available").value(0))
			.andExpect(jsonPath("$.reserved").value(0));
		assertInsufficient(1);
	}

	@Test
	void topUpAddsPointsAndRecordsTransaction() throws Exception {
		topUp("k1", "{\"points\": 100, \"note\": \" 一月加值 \"}").andExpect(status().isCreated())
			.andExpect(jsonPath("$.type").value("TOP_UP"))
			.andExpect(jsonPath("$.points").value(100))
			.andExpect(jsonPath("$.note").value("一月加值"));
		topUp("k2", "{\"points\": 50}").andExpect(status().isCreated());

		mvc.perform(get(QUOTA)).andExpect(jsonPath("$.available").value(150));
		assertThat(jdbc.queryForList("SELECT DISTINCT created_by FROM quota_transactions WHERE organization_id = ?",
				Long.class, organizationId))
			.containsExactly(memberId);
		assertBalance(150, 0);
	}

	@Test
	void repeatedTopUpReturnsOriginalResult() throws Exception {
		String first = topUp("same", "{\"points\": 100, \"note\": \"備註\"}").andReturn().getResponse().getContentAsString();
		String second = topUp("same", "{\"points\": 100, \"note\": \"備註\"}").andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();

		assertThat(second).isEqualTo(first);
		assertBalance(100, 0);
	}

	@Test
	void sameKeyWithDifferentContentIsRejected() throws Exception {
		topUp("same", "{\"points\": 100, \"note\": \"備註\"}").andExpect(status().isCreated());
		expectError(topUp("same", "{\"points\": 101, \"note\": \"備註\"}"), 409, "IDEMPOTENCY_CONFLICT");
		expectError(topUp("same", "{\"points\": 100}"), 409, "IDEMPOTENCY_CONFLICT");
		assertBalance(100, 0);

		// key 區分大小寫，且只在同一企業內唯一
		topUp("SAME", "{\"points\": 1}").andExpect(status().isCreated());
		assertBalance(101, 0);
		loginAs(createOrganization());
		topUp("same", "{\"points\": 5}").andExpect(status().isCreated());
	}

	/** 企業還沒有帳戶，因此也涵蓋同時建立帳戶的競爭。 */
	@Test
	void concurrentIdenticalTopUpsAreCreditedOnce() throws Exception {
		List<QuotaTransactionResponse> results = runConcurrently(
				Collections.nCopies(20, () -> service.topUp("same", new TopUpRequest(100L, null))));

		assertThat(results).hasSize(20).containsOnly(results.getFirst());
		assertBalance(100, 0);
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"points\": 0}", "{\"points\": -1}", "{\"points\": 1000001}",
			"{\"points\": 1.5}" })
	void rejectsInvalidPoints(String body) throws Exception {
		expectError(topUp("key", body), 400, "VALIDATION_FAILED");
		assertBalance(0, 0);
	}

	@Test
	void rejectsInvalidNoteAndKey() throws Exception {
		expectError(topUp("key", "{\"points\": 1, \"note\": \"" + "a".repeat(201) + "\"}"), 400, "VALIDATION_FAILED")
			.andExpect(jsonPath("$.errors[0].field").value("note"));
		expectError(topUp("a".repeat(101), "{\"points\": 1}"), 400, "VALIDATION_FAILED");
		expectError(topUp(" ", "{\"points\": 1}"), 400, "VALIDATION_FAILED");
		expectError(mvc.perform(post(TOP_UPS).contentType(MediaType.APPLICATION_JSON).content("{\"points\": 1}")), 400,
				"VALIDATION_FAILED");
		assertBalance(0, 0);
	}

	@Test
	void reservedPointsAreCapturedOrReleased() {
		givenQuota(10);
		long first = createMessage();
		long second = createMessage();
		inTransaction(() -> service.reserve(organizationId, first, 4, memberId));
		assertBalance(6, 4);
		inTransaction(() -> service.reserve(organizationId, second, 6, memberId));
		assertBalance(0, 10);
		inTransaction(() -> service.capture(organizationId, first, 4));
		assertBalance(0, 6);
		inTransaction(() -> service.release(organizationId, second, 6, null));
		assertBalance(6, 0);
	}

	@Test
	void insufficientQuotaChangesNothing() {
		givenQuota(10);
		assertInsufficient(11);
		assertBalance(10, 0);
		assertThat(countTransactions("RESERVE")).isZero();
	}

	@Test
	void cannotCaptureOrReleaseMoreThanReserved() {
		givenQuota(10);
		long messageId = createMessage();
		inTransaction(() -> service.reserve(organizationId, messageId, 3, memberId));
		assertThatIllegalStateException()
			.isThrownBy(() -> inTransaction(() -> service.capture(organizationId, messageId, 4)));
		assertThatIllegalStateException()
			.isThrownBy(() -> inTransaction(() -> service.release(organizationId, messageId, 4, null)));
		assertBalance(7, 3);
	}

	@Test
	void quotaChangesRollBackWithCallersTransaction() {
		givenQuota(10);
		long messageId = createMessage();
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			service.reserve(organizationId, messageId, 4, memberId);
			status.setRollbackOnly();
		});
		assertBalance(10, 0);
		assertThat(countTransactions("RESERVE")).isZero();
	}

	@Test
	void quotaChangesRequireCallersTransaction() {
		givenQuota(10);
		assertThatExceptionOfType(IllegalTransactionStateException.class)
			.isThrownBy(() -> service.reserve(organizationId, 1, 1, memberId));
		assertThatExceptionOfType(IllegalTransactionStateException.class)
			.isThrownBy(() -> service.capture(organizationId, 1, 1));
		assertThatExceptionOfType(IllegalTransactionStateException.class)
			.isThrownBy(() -> service.release(organizationId, 1, 1, null));
		assertBalance(10, 0);
	}

	@Test
	void concurrentReservationsNeverOverspend() throws Exception {
		givenQuota(50);
		List<Callable<Boolean>> tasks = new ArrayList<>();
		for (int i = 1; i <= 40; i++) {
			long messageId = createMessage();
			tasks.add(() -> tryReserve(messageId, 3));
		}

		// 50 點最多容納 16 次 3 點的預扣，剩下 2 點
		assertThat(runConcurrently(tasks)).filteredOn(Boolean::booleanValue).hasSize(16);
		assertThat(countTransactions("RESERVE")).isEqualTo(16);
		assertBalance(2, 48);
	}

	@Test
	void ledgerMatchesBalanceAfterConcurrentMixedOperations() throws Exception {
		givenQuota(60);
		List<Callable<Boolean>> tasks = new ArrayList<>();
		for (int i = 1; i <= 60; i++) {
			int number = i;
			long messageId = createMessage();
			long points = i % 5 + 1;
			tasks.add(() -> {
				if (number % 6 == 0) {
					service.topUp("mixed-" + number, new TopUpRequest(points, null));
					return true;
				}
				if (!tryReserve(messageId, points)) {
					return false;
				}
				if (number % 3 == 1) {
					inTransaction(() -> service.capture(organizationId, messageId, points));
				}
				else if (number % 3 == 2) {
					inTransaction(() -> service.release(organizationId, messageId, points, null));
				}
				return true;
			});
		}
		runConcurrently(tasks);

		assertThat(countTransactions("RESERVE")).isPositive();
		assertThat(countTransactions("CAPTURE")).isPositive();
		assertThat(countTransactions("RELEASE")).isPositive();
		assertLedgerMatchesAccount();
	}

	@Test
	void transactionsAreFilteredSortedAndPaged() throws Exception {
		insertTopUp(1, "2026-12-01T00:00:00Z");
		insertTopUp(2, "2026-12-02T00:00:00Z");
		insertTopUp(3, "2026-12-03T00:00:00Z");
		long messageId = createMessage();
		jdbc.update("""
				INSERT INTO quota_transactions (organization_id, message_id, type, points, created_at)
				VALUES (?, ?, 'RESERVE', 4, '2026-12-03T00:00:00Z')""", organizationId, messageId);

		// 時間相同時以 id 排序
		mvc.perform(get(TRANSACTIONS))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[*].points", contains(4, 3, 2, 1)))
			.andExpect(jsonPath("$.items[0].messageId").value(messageId))
			.andExpect(jsonPath("$.totalItems").value(4));
		mvc.perform(get(TRANSACTIONS).param("page", "1").param("size", "3"))
			.andExpect(jsonPath("$.items[*].points", contains(1)));
		mvc.perform(get(TRANSACTIONS).param("type", "TOP_UP"))
			.andExpect(jsonPath("$.items[*].points", contains(3, 2, 1)));
		// 包含 from，不包含 to，並接受非 UTC 的時區
		mvc.perform(get(TRANSACTIONS).param("from", "2026-12-01T08:00:00+08:00").param("to", "2026-12-03T00:00:00Z"))
			.andExpect(jsonPath("$.items[*].points", contains(2, 1)));
		mvc.perform(get(TRANSACTIONS).param("from", "-1000000-01-01T00:00:00Z").param("to", "+1000000-01-01T00:00:00Z"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(4));
	}

	@Test
	void rejectsInvalidTransactionFilters() throws Exception {
		expectError(mvc.perform(
				get(TRANSACTIONS).param("from", "2026-12-02T00:00:00Z").param("to", "2026-12-01T00:00:00Z")), 400,
				"VALIDATION_FAILED")
			.andExpect(jsonPath("$.errors[0].field").value("from"));
		// 沒有時區
		expectError(mvc.perform(get(TRANSACTIONS).param("from", "2026-12-01T00:00:00")), 400, "VALIDATION_FAILED");
		expectError(mvc.perform(get(TRANSACTIONS).param("type", "UNKNOWN")), 400, "VALIDATION_FAILED");
		expectError(mvc.perform(get(TRANSACTIONS).param("size", "101")), 400, "VALIDATION_FAILED");
	}

	@Test
	void otherOrganizationsQuotaIsNotVisible() throws Exception {
		givenQuota(100);
		loginAs(createOrganization());
		mvc.perform(get(QUOTA)).andExpect(jsonPath("$.available").value(0));
		mvc.perform(get(TRANSACTIONS)).andExpect(jsonPath("$.items", empty()));
		topUp("other", "{\"points\": 5}").andExpect(status().isCreated());
		assertBalance(100, 0);
	}

	private long createOrganization() {
		long id = jdbc.queryForObject("INSERT INTO organizations (name) OUTPUT inserted.id VALUES (N'測試企業')", Long.class);
		new MessagingFixture(jdbc).createMember(id);
		return id;
	}

	/** 明細的外鍵需要訊息存在。next_attempt_at 為 NULL，不會被其他測試領取。 */
	private long createMessage() {
		String key = UUID.randomUUID().toString();
		long templateId = jdbc.queryForObject("""
				INSERT INTO templates (organization_id, name, content, created_by)
				OUTPUT inserted.id VALUES (?, ?, N'內容', ?)""", Long.class, organizationId, key, memberId);
		return jdbc.queryForObject("""
				INSERT INTO messages (organization_id, template_id, phone, content, encoding, segments,
				                      idempotency_key, request_hash, created_by, created_at)
				OUTPUT inserted.id
				VALUES (?, ?, '+886900000000', N'內容', 'UCS2', 1, ?, 'hash', ?, '2026-12-01T00:00:00Z')""",
				Long.class, organizationId, templateId, key, memberId);
	}

	private void loginAs(long organizationId) {
		given(currentUserProvider.currentUser()).willReturn(
				new CurrentUser(new MessagingFixture(jdbc).memberId(organizationId), organizationId, Role.ADMIN));
	}

	private void givenQuota(long points) {
		service.topUp("initial", new TopUpRequest(points, null));
	}

	private void insertTopUp(long points, String createdAt) {
		jdbc.update("""
				INSERT INTO quota_transactions (organization_id, type, points, idempotency_key, created_at)
				VALUES (?, 'TOP_UP', ?, ?, ?)""", organizationId, points, "key-" + points, createdAt);
	}

	private ResultActions topUp(String key, String body) throws Exception {
		return mvc.perform(
				post(TOP_UPS).header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private void inTransaction(Runnable operation) {
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> operation.run());
	}

	private boolean tryReserve(long messageId, long points) {
		try {
			inTransaction(() -> service.reserve(organizationId, messageId, points, memberId));
			return true;
		}
		catch (ApiException ex) {
			assertThat(ex.code()).isEqualTo(ErrorCode.INSUFFICIENT_QUOTA);
			return false;
		}
	}

	private void assertInsufficient(long points) {
		assertThat(tryReserve(createMessage(), points)).isFalse();
	}

	private static <T> List<T> runConcurrently(List<Callable<T>> tasks) throws Exception {
		try (ExecutorService executor = Executors.newFixedThreadPool(10)) {
			List<T> results = new ArrayList<>();
			for (Future<T> future : executor.invokeAll(tasks)) {
				results.add(future.get());
			}
			return results;
		}
	}

	private int countTransactions(String type) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM quota_transactions WHERE organization_id = ? AND type = ?",
				Integer.class, organizationId, type);
	}

	private void assertBalance(long available, long reserved) {
		assertThat(accountBalance()).isEqualTo(new QuotaResponse(available, reserved));
		assertLedgerMatchesAccount();
	}

	/** 以 docs/database.md 的恆等式由明細重算餘額。 */
	private void assertLedgerMatchesAccount() {
		QuotaResponse ledger = jdbc.queryForObject("""
				SELECT COALESCE(SUM(CASE type WHEN 'TOP_UP' THEN points WHEN 'RELEASE' THEN points
				                              WHEN 'RESERVE' THEN -points ELSE 0 END), 0) AS available,
				       COALESCE(SUM(CASE type WHEN 'RESERVE' THEN points WHEN 'CAPTURE' THEN -points
				                              WHEN 'RELEASE' THEN -points ELSE 0 END), 0) AS reserved
				FROM quota_transactions WHERE organization_id = ?""",
				(row, index) -> new QuotaResponse(row.getLong("available"), row.getLong("reserved")), organizationId);
		assertThat(ledger).isEqualTo(accountBalance());
	}

	private QuotaResponse accountBalance() {
		return jdbc
			.query("SELECT available, reserved FROM quota_accounts WHERE organization_id = ?",
					(row, index) -> new QuotaResponse(row.getLong("available"), row.getLong("reserved")), organizationId)
			.stream()
			.findFirst()
			.orElse(new QuotaResponse(0, 0));
	}

	private static ResultActions expectError(ResultActions result, int status, String code) throws Exception {
		return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
	}

}
