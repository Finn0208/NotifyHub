package com.notifyhub.member;

import static com.notifyhub.member.MemberAccounts.PASSWORD;
import static com.notifyhub.member.MemberAccounts.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.jayway.jsonpath.JsonPath;
import com.notifyhub.TestDatabaseConfiguration;
import com.notifyhub.common.Role;
import com.notifyhub.member.MemberAccounts.Account;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class MemberManagementTests {

	private static final String MEMBERS = "/api/v1/members";

	private static final String NEW_PASSWORD = "another long password";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JsonMapper json;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@MockitoSpyBean
	private PasswordEncoder passwordEncoder;

	private MemberAccounts accounts;

	private Account admin;

	private String adminToken;

	@BeforeEach
	void registerAdmin() throws Exception {
		accounts = new MemberAccounts(mvc, jdbc, json);
		admin = accounts.register();
		adminToken = accounts.token(admin);
	}

	@Test
	void adminCreatesMemberWhoCanLogIn() throws Exception {
		String email = UUID.randomUUID() + "@example.com";
		String body = create(" " + email.toUpperCase() + " ", "OPERATOR").andExpect(status().isCreated())
			.andExpect(jsonPath("$.email").value(email))
			.andExpect(jsonPath("$.role").value("OPERATOR"))
			.andExpect(jsonPath("$.status").value("ACTIVE"))
			.andExpect(jsonPath("$.length()").value(6))
			.andReturn()
			.getResponse()
			.getContentAsString();
		long id = JsonPath.<Number>read(body, "$.id").longValue();
		mvc.perform(get(MEMBERS + "/" + id).with(bearer(adminToken)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.email").value(email));

		mvc.perform(get("/api/v1/me").with(bearer(accounts.token(email, PASSWORD))))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(id))
			.andExpect(jsonPath("$.role").value("OPERATOR"))
			.andExpect(jsonPath("$.organizationName").value("測試企業"))
			.andExpect(jsonPath("$.length()").value(7));
	}

	@Test
	void createRejectsInvalidAndDuplicateData() throws Exception {
		expectError(create(admin.email(), "VIEWER"), 409, "DUPLICATE_EMAIL");
		// email 全系統唯一，不限同一企業
		expectError(create(accounts.register().email(), "VIEWER"), 409, "DUPLICATE_EMAIL");
		expectError(create("not-an-email", "VIEWER"), 400, "VALIDATION_FAILED");
		expectError(create(UUID.randomUUID() + "@example.com", "OWNER"), 400, "VALIDATION_FAILED");
		expectError(send(post(MEMBERS), adminToken,
				Map.of("email", UUID.randomUUID() + "@example.com", "name", "會員", "role", "VIEWER", "password", "short")),
				400, "VALIDATION_FAILED")
			.andExpect(jsonPath("$.errors[0].field").value("password"));
	}

	@Test
	void listsOwnOrganizationNewestFirst() throws Exception {
		accounts.register();
		Account first = accounts.addMember(admin, Role.OPERATOR);
		Account second = accounts.addMember(admin, Role.VIEWER);
		action(first.id(), "disable").andExpect(status().isOk());

		mvc.perform(get(MEMBERS).with(bearer(adminToken)))
			.andExpect(jsonPath("$.items[*].email", contains(second.email(), first.email(), admin.email())))
			.andExpect(jsonPath("$.totalItems").value(3));
		mvc.perform(get(MEMBERS).param("status", "DISABLED").with(bearer(adminToken)))
			.andExpect(jsonPath("$.items[*].email", contains(first.email())));
		mvc.perform(get(MEMBERS).param("page", "1").param("size", "2").with(bearer(adminToken)))
			.andExpect(jsonPath("$.items[*].email", contains(admin.email())));
		expectError(mvc.perform(get(MEMBERS).param("size", "101").with(bearer(adminToken))), 400, "VALIDATION_FAILED");
	}

	@Test
	void roleChangeAppliesToNextRequest() throws Exception {
		Account operator = accounts.addMember(admin, Role.OPERATOR);
		String token = accounts.token(operator);
		Map<String, String> template = Map.of("name", "通知", "content", "內容");
		send(post("/api/v1/templates"), token, template).andExpect(status().isCreated());

		update(operator.id(), "改名", "VIEWER").andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("改名"))
			.andExpect(jsonPath("$.role").value("VIEWER"));
		expectError(send(post("/api/v1/templates"), token, template), 403, "FORBIDDEN");
		mvc.perform(get("/api/v1/templates").with(bearer(token))).andExpect(status().isOk());
	}

	@Test
	void disabledMemberIsLockedOutUntilEnabledAndLoggedInAgain() throws Exception {
		Account member = accounts.addMember(admin, Role.VIEWER);
		String token = accounts.token(member);
		action(member.id(), "disable").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DISABLED"));
		expectError(me(token), 401, "UNAUTHENTICATED");
		expectError(accounts.login(member.email(), PASSWORD), 401, "INVALID_CREDENTIALS");
		expectError(action(member.id(), "disable"), 409, "INVALID_STATE");

		action(member.id(), "enable").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
		expectError(action(member.id(), "enable"), 409, "INVALID_STATE");
		// 重新啟用不會讓停用前的 token 恢復
		expectError(me(token), 401, "UNAUTHENTICATED");
		me(accounts.token(member)).andExpect(status().isOk());
	}

	@Test
	void adminCannotLockThemselvesOut() throws Exception {
		expectError(action(admin.id(), "disable"), 409, "INVALID_STATE");
		expectError(update(admin.id(), "改名", "OPERATOR"), 409, "INVALID_STATE");
		expectError(resetPassword(admin.id()), 409, "INVALID_STATE");
		// 可以修改自己的姓名
		update(admin.id(), "改名", "ADMIN").andExpect(status().isOk()).andExpect(jsonPath("$.name").value("改名"));
		me(adminToken).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("改名"));
	}

	@Test
	void resetPasswordUnlocksAccountAndInvalidatesTokens() throws Exception {
		Account member = accounts.addMember(admin, Role.VIEWER);
		String token = accounts.token(member);
		for (int i = 0; i < 5; i++) {
			expectError(accounts.login(member.email(), "wrong horse battery"), 401, "INVALID_CREDENTIALS");
		}
		expectError(accounts.login(member.email(), PASSWORD), 401, "INVALID_CREDENTIALS");

		resetPassword(member.id()).andExpect(status().isNoContent());
		expectError(me(token), 401, "UNAUTHENTICATED");
		expectError(accounts.login(member.email(), PASSWORD), 401, "INVALID_CREDENTIALS");
		accounts.login(member.email(), NEW_PASSWORD).andExpect(status().isOk());
	}

	@Test
	void changingOwnPasswordInvalidatesTokens() throws Exception {
		expectError(changePassword(adminToken, "wrong horse battery", NEW_PASSWORD), 400, "VALIDATION_FAILED")
			.andExpect(jsonPath("$.errors[0].field").value("currentPassword"));
		expectError(changePassword(adminToken, "a".repeat(100), NEW_PASSWORD), 400, "VALIDATION_FAILED")
			.andExpect(jsonPath("$.errors[0].field").value("currentPassword"));
		expectError(changePassword(adminToken, PASSWORD, "short"), 400, "VALIDATION_FAILED")
			.andExpect(jsonPath("$.errors[0].field").value("newPassword"));
		me(adminToken).andExpect(status().isOk());

		changePassword(adminToken, PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());
		expectError(me(adminToken), 401, "UNAUTHENTICATED");
		expectError(accounts.login(admin.email(), PASSWORD), 401, "INVALID_CREDENTIALS");
		me(accounts.token(admin.email(), NEW_PASSWORD)).andExpect(status().isOk());
	}

	/** 會員比對目前密碼時，ADMIN 重設密碼或停用該會員，以 ADMIN 的操作為準。 */
	@Test
	void changingOwnPasswordDoesNotOverwriteConcurrentAdminAction() throws Exception {
		Account member = accounts.addMember(admin, Role.VIEWER);
		String token = accounts.token(member);
		duringNextPasswordCheck(() -> resetPassword(member.id()).andExpect(status().isNoContent()));
		expectError(changePassword(token, PASSWORD, "password chosen by member"), 401, "UNAUTHENTICATED");
		String newToken = accounts.token(member.email(), NEW_PASSWORD);

		duringNextPasswordCheck(() -> action(member.id(), "disable").andExpect(status().isOk()));
		expectError(changePassword(newToken, NEW_PASSWORD, "password chosen by member"), 401, "UNAUTHENTICATED");
		action(member.id(), "enable").andExpect(status().isOk());
		accounts.login(member.email(), NEW_PASSWORD).andExpect(status().isOk());
	}

	/** 兩個請求都通過登入檢查並等待同一個鎖，後取得鎖的一方必須看到自己已被停用。 */
	@Test
	void twoAdminsDisablingEachOtherLeaveOneAdmin() throws Exception {
		Account other = accounts.addMember(admin, Role.ADMIN);
		String otherToken = accounts.token(other);
		List<CompletableFuture<Integer>> requests = new TransactionTemplate(transactionManager).execute(status -> {
			jdbc.queryForObject("SELECT id FROM organizations WITH (UPDLOCK, ROWLOCK) WHERE id = ?", Long.class,
					admin.organizationId());
			List<CompletableFuture<Integer>> waiting = List.of(
					statusOf(() -> action(adminToken, other.id(), "disable")),
					statusOf(() -> action(otherToken, admin.id(), "disable")));
			awaitBlockedRequests(2);
			return waiting;
		});

		assertThat(requests.stream().map(request -> request.orTimeout(10, TimeUnit.SECONDS).join()))
			.containsExactlyInAnyOrder(200, 403);
		assertThat(jdbc.queryForObject("""
				SELECT COUNT(*) FROM members WHERE organization_id = ? AND role = 'ADMIN' AND status = 'ACTIVE'""",
				Integer.class, admin.organizationId()))
			.isEqualTo(1);
	}

	@Test
	void otherOrganizationsMembersAreNotAccessible() throws Exception {
		Account outsider = accounts.register();
		Map<String, Object> before = jdbc.queryForMap("SELECT * FROM members WHERE id = ?", outsider.id());

		expectError(mvc.perform(get(MEMBERS + "/" + outsider.id()).with(bearer(adminToken))), 404, "NOT_FOUND");
		expectError(update(outsider.id(), "竄改", "VIEWER"), 404, "NOT_FOUND");
		expectError(action(outsider.id(), "disable"), 404, "NOT_FOUND");
		expectError(action(outsider.id(), "enable"), 404, "NOT_FOUND");
		expectError(resetPassword(outsider.id()), 404, "NOT_FOUND");

		assertThat(jdbc.queryForMap("SELECT * FROM members WHERE id = ?", outsider.id()).values())
			.containsExactlyElementsOf(before.values());
	}

	/** 雜湊很慢，不可在持有資料庫連線時執行。 */
	@Test
	void passwordsAreNeverHashedInsideTransaction() throws Exception {
		AtomicBoolean insideTransaction = new AtomicBoolean();
		doAnswer(invocation -> {
			insideTransaction.compareAndSet(false, TransactionSynchronizationManager.isActualTransactionActive());
			return invocation.callRealMethod();
		}).when(passwordEncoder).encode(any());
		doAnswer(invocation -> {
			insideTransaction.compareAndSet(false, TransactionSynchronizationManager.isActualTransactionActive());
			return invocation.callRealMethod();
		}).when(passwordEncoder).matches(any(), any());

		Account registered = accounts.register();
		accounts.token(registered);
		create(UUID.randomUUID() + "@example.com", "VIEWER").andExpect(status().isCreated());
		resetPassword(accounts.addMember(admin, Role.VIEWER).id()).andExpect(status().isNoContent());
		changePassword(adminToken, PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());
		assertThat(insideTransaction).isFalse();
	}

	@Test
	void logsContainNoPasswordTokenOrEmail(CapturedOutput output) throws Exception {
		Account member = accounts.register();
		String token = accounts.token(member);
		expectError(accounts.login(member.email(), "wrong horse battery"), 401, "INVALID_CREDENTIALS");
		expectError(create(member.email(), "VIEWER"), 409, "DUPLICATE_EMAIL");
		expectError(create("invalid " + member.email(), "VIEWER"), 400, "VALIDATION_FAILED");
		expectError(changePassword(token, "wrong horse battery", NEW_PASSWORD), 400, "VALIDATION_FAILED");
		changePassword(token, PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());
		expectError(me(token), 401, "UNAUTHENTICATED");
		// 未預期的資料庫例外會寫入日誌，其中不可帶出 email
		jdbc.execute("ALTER TABLE members ADD CONSTRAINT ck_test_reject CHECK (name <> N'拒絕寫入')");
		try {
			expectError(send(post(MEMBERS), adminToken,
					Map.of("email", "rejected-" + member.email(), "name", "拒絕寫入", "role", "VIEWER", "password", PASSWORD)),
					500, "INTERNAL_ERROR");
		}
		finally {
			jdbc.execute("ALTER TABLE members DROP CONSTRAINT ck_test_reject");
		}

		assertThat(output).contains("ck_test_reject")
			.doesNotContain(member.email(), PASSWORD, NEW_PASSWORD, "wrong horse battery", token, "{bcrypt}");
	}

	private interface Request {

		ResultActions perform() throws Exception;

	}

	private void duringNextPasswordCheck(Request request) {
		doAnswer(invocation -> {
			Object matched = invocation.callRealMethod();
			request.perform();
			return matched;
		}).doCallRealMethod().when(passwordEncoder).matches(any(), any());
	}

	private static CompletableFuture<Integer> statusOf(Request request) {
		Callable<Integer> status = () -> request.perform().andReturn().getResponse().getStatus();
		return CompletableFuture.supplyAsync(() -> {
			try {
				return status.call();
			}
			catch (Exception ex) {
				throw new IllegalStateException(ex);
			}
		});
	}

	private void awaitBlockedRequests(int count) {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (jdbc.queryForObject("SELECT COUNT(*) FROM sys.dm_exec_requests WHERE blocking_session_id <> 0",
				Integer.class) < count) {
			assertThat(System.nanoTime()).as("timed out waiting for the lock").isLessThan(deadline);
		}
	}

	private ResultActions create(String email, String role) throws Exception {
		return send(post(MEMBERS), adminToken,
				Map.of("email", email, "name", "會員", "role", role, "password", PASSWORD));
	}

	private ResultActions update(long id, String name, String role) throws Exception {
		return send(put(MEMBERS + "/" + id), adminToken, Map.of("name", name, "role", role));
	}

	private ResultActions action(long id, String action) throws Exception {
		return action(adminToken, id, action);
	}

	private ResultActions action(String token, long id, String action) throws Exception {
		return mvc.perform(post(MEMBERS + "/" + id + "/" + action).with(bearer(token)));
	}

	private ResultActions resetPassword(long id) throws Exception {
		return send(put(MEMBERS + "/" + id + "/password"), adminToken, Map.of("newPassword", NEW_PASSWORD));
	}

	private ResultActions changePassword(String token, String currentPassword, String newPassword) throws Exception {
		return send(put("/api/v1/me/password"), token,
				Map.of("currentPassword", currentPassword, "newPassword", newPassword));
	}

	private ResultActions me(String token) throws Exception {
		return mvc.perform(get("/api/v1/me").with(bearer(token)));
	}

	private ResultActions send(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
		return mvc.perform(request.with(bearer(token))
			.contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(body)));
	}

	private static ResultActions expectError(ResultActions result, int status, String code) throws Exception {
		return result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
	}

}
