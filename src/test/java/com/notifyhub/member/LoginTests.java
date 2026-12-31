package com.notifyhub.member;

import static com.notifyhub.member.MemberAccounts.PASSWORD;
import static com.notifyhub.member.MemberAccounts.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

import com.jayway.jsonpath.JsonPath;
import com.notifyhub.MessagingFixture;
import com.notifyhub.TestDatabaseConfiguration;
import com.notifyhub.TestJwtSecret;
import com.notifyhub.member.MemberAccounts.Account;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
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
class LoginTests {

	private static final Instant NOW = Instant.parse("2027-01-05T02:00:00Z");

	private static final String WRONG_PASSWORD = "wrong horse battery";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JsonMapper json;

	@MockitoBean
	private Clock clock;

	@MockitoSpyBean
	private PasswordEncoder passwordEncoder;

	private final AtomicReference<Instant> now = new AtomicReference<>(NOW);

	private MemberAccounts accounts;

	private Account account;

	@BeforeEach
	void registerAccount() throws Exception {
		given(clock.instant()).willAnswer(invocation -> now.get());
		accounts = new MemberAccounts(mvc, jdbc, json);
		account = accounts.register();
	}

	@Test
	void loginReturnsTokenWithOnlyMemberIdAndVersion() throws Exception {
		String body = accounts.login(" " + account.email().toUpperCase() + " ", PASSWORD)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.tokenType").value("Bearer"))
			.andExpect(jsonPath("$.expiresIn").value(7200))
			.andExpect(jsonPath("$.length()").value(3))
			.andReturn()
			.getResponse()
			.getContentAsString();
		String token = JsonPath.read(body, "$.accessToken");

		String claims = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
		assertThat(json.readTree(claims).propertyNames()).containsExactlyInAnyOrder("sub", "ver", "iat", "exp");
		assertThat(JsonPath.<String>read(claims, "$.sub")).isEqualTo(String.valueOf(account.id()));
		callApi(token).andExpect(status().isOk());
	}

	@Test
	void blankCredentialsAreValidationErrors() throws Exception {
		accounts.login(" ", PASSWORD).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("email"));
		accounts.login(account.email(), "").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("password"));
	}

	/** 例外不可讓失敗次數一起復原。 */
	@Test
	void failedLoginIsPersisted() throws Exception {
		expectInvalidCredentials(account.email(), WRONG_PASSWORD);
		assertThat(failedLoginCount()).isEqualTo(1);
		expectInvalidCredentials(account.email(), WRONG_PASSWORD);
		assertThat(failedLoginCount()).isEqualTo(2);

		accounts.login(account.email(), PASSWORD).andExpect(status().isOk());
		assertThat(failedLoginCount()).isZero();
	}

	@Test
	void concurrentFailuresLockAccountFor15Minutes() throws Exception {
		String token = accounts.token(account);
		failConcurrently(5);
		assertThat(failedLoginCount()).isEqualTo(5);
		expectInvalidCredentials(account.email(), PASSWORD);
		// 鎖定只影響登入
		callApi(token).andExpect(status().isOk());

		now.set(NOW.plus(Duration.ofMinutes(15)).minusMillis(1));
		expectInvalidCredentials(account.email(), PASSWORD);
		now.set(NOW.plus(Duration.ofMinutes(15)));
		accounts.login(account.email(), PASSWORD).andExpect(status().isOk());
		assertThat(jdbc.queryForMap("SELECT failed_login_count, locked_until FROM members WHERE id = ?", account.id()))
			.containsEntry("failed_login_count", 0)
			.containsEntry("locked_until", null);
	}

	@Test
	void failuresAreCountedFromOneAfterLockExpires() throws Exception {
		failConcurrently(5);
		// 鎖定中的嘗試不會延長鎖定
		now.set(NOW.plus(Duration.ofMinutes(10)));
		expectInvalidCredentials(account.email(), WRONG_PASSWORD);

		now.set(NOW.plus(Duration.ofMinutes(15)));
		expectInvalidCredentials(account.email(), WRONG_PASSWORD);
		assertThat(failedLoginCount()).isEqualTo(1);
		accounts.login(account.email(), PASSWORD).andExpect(status().isOk());
	}

	/** 任何失敗原因都只比對一次，且使用 bcrypt 與可雜湊的密碼，回應內容也相同。 */
	@Test
	void everyFailureHashesOnceAndLooksTheSame() throws Exception {
		Account locked = accounts.register();
		jdbc.update("UPDATE members SET failed_login_count = 5, locked_until = '2027-01-05T02:15:00Z' WHERE id = ?",
				locked.id());
		Account disabled = accounts.register();
		disable(disabled.id());

		String expected = expectOneHash(account.email(), WRONG_PASSWORD);
		assertThat(List.of(expectOneHash(UUID.randomUUID() + "@example.com", PASSWORD),
				expectOneHash("not-an-email", PASSWORD), expectOneHash(locked.email(), PASSWORD),
				expectOneHash(locked.email(), WRONG_PASSWORD), expectOneHash(disabled.email(), PASSWORD),
				expectOneHash(disabled.email(), WRONG_PASSWORD), expectOneHash(account.email(), "a".repeat(73)),
				expectOneHash(account.email(), "密".repeat(1000))))
			.containsOnly(expected);
	}

	/** bcrypt 只看前 72 bytes，不可因此接受更長的密碼。 */
	@Test
	void passwordLongerThan72BytesNeverMatches() throws Exception {
		String password = "p".repeat(72);
		jdbc.update("UPDATE members SET password_hash = ? WHERE id = ?", passwordEncoder.encode(password),
				account.id());
		accounts.login(account.email(), password).andExpect(status().isOk());
		expectInvalidCredentials(account.email(), password + "x");
		assertThat(failedLoginCount()).isEqualTo(1);
	}

	/** 比對雜湊期間會員被停用或修改密碼，不可簽發 token。 */
	@Test
	void changeDuringPasswordCheckPreventsLogin() throws Exception {
		for (String change : List.of("token_version = token_version + 1", "status = 'DISABLED'")) {
			doAnswer(invocation -> {
				Object matched = invocation.callRealMethod();
				jdbc.update("UPDATE members SET " + change + " WHERE id = ?", account.id());
				return matched;
			}).doCallRealMethod().when(passwordEncoder).matches(any(), any());
			expectInvalidCredentials(account.email(), PASSWORD);
		}
	}

	@Test
	void requestsWithoutValidTokenAreRejected() throws Exception {
		expectUnauthenticated(mvc.perform(get("/api/v1/quota")));
		expectUnauthenticated(callApi("not-a-token"));
		expectUnauthenticated(mvc.perform(get("/no-such-path")));
		mvc.perform(get("/no-such-path").with(bearer(accounts.token(account))))
			.andExpect(status().isForbidden())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("FORBIDDEN"));
	}

	@Test
	void expiredTokenIsRejected() throws Exception {
		String token = accounts.token(account);
		// 允許 60 秒的時鐘誤差
		now.set(NOW.plus(Duration.ofHours(2)).plusSeconds(60));
		callApi(token).andExpect(status().isOk());
		now.set(NOW.plus(Duration.ofHours(2)).plusSeconds(61));
		expectUnauthenticated(callApi(token));
	}

	@Test
	void tokenSignedWithOtherKeyIsRejected() throws Exception {
		JwtService other = new JwtService(new JwtConfig(TestJwtSecret.random(32)).jwtEncoder(), clock);
		expectUnauthenticated(callApi(other.issue(account.id(), 0)));
		JwtService same = new JwtService(new JwtConfig(TestJwtSecret.VALUE).jwtEncoder(), clock);
		callApi(same.issue(account.id(), 0)).andExpect(status().isOk());
	}

	@Test
	void unsignedTokenIsRejected() throws Exception {
		String[] parts = accounts.token(account).split("\\.");
		String header = Base64.getUrlEncoder()
			.withoutPadding()
			.encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));
		expectUnauthenticated(callApi(header + "." + parts[1] + "."));
	}

	@Test
	void tokenOfDisabledMemberIsRejected() throws Exception {
		String token = accounts.token(account);
		disable(account.id());
		expectUnauthenticated(callApi(token));
	}

	@Test
	void tokenWithOldVersionIsRejected() throws Exception {
		String token = accounts.token(account);
		jdbc.update("UPDATE members SET token_version = token_version + 1 WHERE id = ?", account.id());
		expectUnauthenticated(callApi(token));
		callApi(accounts.token(account)).andExpect(status().isOk());
	}

	private String expectOneHash(String email, String password) throws Exception {
		clearInvocations(passwordEncoder);
		String body = expectInvalidCredentials(email, password).andReturn().getResponse().getContentAsString();
		verify(passwordEncoder, times(1)).matches(any(), any());
		verify(passwordEncoder).matches(
				argThat(raw -> !raw.isEmpty() && raw.toString().getBytes(StandardCharsets.UTF_8).length <= 72),
				startsWith("{bcrypt}$2a$10$"));
		return body;
	}

	private void failConcurrently(int times) throws Exception {
		Callable<Integer> attempt = () -> accounts.login(account.email(), WRONG_PASSWORD)
			.andReturn()
			.getResponse()
			.getStatus();
		assertThat(MessagingFixture.runConcurrently(Collections.nCopies(times, attempt))).containsOnly(401);
	}

	private ResultActions expectInvalidCredentials(String email, String password) throws Exception {
		return accounts.login(email, password)
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
	}

	private static void expectUnauthenticated(ResultActions result) throws Exception {
		result.andExpect(status().isUnauthorized())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(header().string("WWW-Authenticate", "Bearer"))
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	private ResultActions callApi(String token) throws Exception {
		return mvc.perform(get("/api/v1/quota").with(bearer(token)));
	}

	private void disable(long memberId) {
		jdbc.update("UPDATE members SET status = 'DISABLED' WHERE id = ?", memberId);
	}

	private int failedLoginCount() {
		return jdbc.queryForObject("SELECT failed_login_count FROM members WHERE id = ?", Integer.class, account.id());
	}

}
