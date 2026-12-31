package com.notifyhub.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;

import com.notifyhub.MessagingFixture;
import com.notifyhub.TestDatabaseConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
class RegistrationTests {

	private static final String PASSWORD = "correct horse battery";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JsonMapper json;

	@Autowired
	private PasswordEncoder passwordEncoder;

	private final String email = UUID.randomUUID() + "@example.com";

	private final String organizationName = "企業 " + UUID.randomUUID();

	@Test
	void createsOrganizationWithFirstAdmin() throws Exception {
		register(Map.of()).andExpect(status().isCreated())
			.andExpect(jsonPath("$.id").isNumber())
			.andExpect(jsonPath("$.email").value(email))
			.andExpect(jsonPath("$.name").value("小明"))
			.andExpect(jsonPath("$.role").value("ADMIN"))
			.andExpect(jsonPath("$.status").value("ACTIVE"))
			.andExpect(jsonPath("$.createdAt").isNotEmpty())
			.andExpect(jsonPath("$.length()").value(6))
			.andExpect(content().string(not(containsString("bcrypt"))));

		Map<String, Object> member = jdbc.queryForMap("""
				SELECT o.name AS organization_name, m.password_hash, m.token_version, m.failed_login_count
				FROM members m JOIN organizations o ON o.id = m.organization_id WHERE m.email = ?""", email);
		assertThat(member).containsEntry("organization_name", organizationName)
			.containsEntry("token_version", 0)
			.containsEntry("failed_login_count", 0);
		String hash = (String) member.get("password_hash");
		assertThat(hash).startsWith("{bcrypt}");
		assertThat(passwordEncoder.matches(PASSWORD, hash)).isTrue();
	}

	@Test
	void emailAndNamesAreNormalized() throws Exception {
		register(Map.of("email", "  " + email.toUpperCase() + " ", "name", " 小明 ", "organizationName",
				" " + organizationName + " "))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.email").value(email))
			.andExpect(jsonPath("$.name").value("小明"));
		assertThat(countOrganizations()).isEqualTo(1);

		register(Map.of("email", email.toUpperCase())).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("DUPLICATE_EMAIL"));
	}

	@Test
	void duplicateEmailLeavesNoOrganization() throws Exception {
		register(Map.of()).andExpect(status().isCreated());
		String other = "企業 " + UUID.randomUUID();
		register(Map.of("organizationName", other)).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("DUPLICATE_EMAIL"))
			.andExpect(content().string(not(containsString(email))));
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM organizations WHERE name = ?", Integer.class, other))
			.isZero();
	}

	@Test
	void concurrentRegistrationsWithSameEmailCreateOneOrganization() throws Exception {
		Callable<Integer> attempt = () -> register(Map.of()).andReturn().getResponse().getStatus();
		List<Integer> statuses = MessagingFixture.runConcurrently(Collections.nCopies(6, attempt));

		assertThat(statuses).containsOnly(201, 409).containsOnlyOnce(201);
		assertThat(countOrganizations()).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "organizationName", "email", "name", "password" })
	void allFieldsAreRequired(String field) throws Exception {
		expectInvalid(field, null);
		expectInvalid(field, " ");
	}

	@Test
	void rejectsInvalidFormats() throws Exception {
		expectInvalid("email", "not-an-email");
		expectInvalid("email", "a@" + "b".repeat(60) + ("." + "c".repeat(60)).repeat(4));
		expectInvalid("name", "a".repeat(101));
		expectInvalid("organizationName", "a".repeat(101));
	}

	@Test
	void passwordLengthIsLimitedInCharactersAndBytes() throws Exception {
		expectInvalid("password", "a".repeat(11));
		// 表情符號占兩個 char，但只算一個字元
		expectInvalid("password", "😀".repeat(11));
		expectInvalid("password", "a".repeat(73));
		expectInvalid("password", "密".repeat(25));

		for (String password : List.of("a".repeat(12), "a".repeat(72), "密".repeat(24))) {
			register(Map.of("email", UUID.randomUUID() + "@example.com", "password", password))
				.andExpect(status().isCreated());
		}
	}

	/** 登入會拒絕全為空白的密碼，若能註冊，帳號就無法登入。 */
	@Test
	void passwordCannotBeAllWhitespace() throws Exception {
		expectInvalid("password", " ".repeat(12));
		// 全形空白
		expectInvalid("password", "\u3000".repeat(12));
	}

	@Test
	void whitespaceAroundPasswordIsKept() throws Exception {
		String password = "  " + PASSWORD + " ";
		register(Map.of("password", password)).andExpect(status().isCreated());

		String hash = jdbc.queryForObject("SELECT password_hash FROM members WHERE email = ?", String.class, email);
		assertThat(passwordEncoder.matches(password, hash)).isTrue();
		assertThat(passwordEncoder.matches(PASSWORD, hash)).isFalse();
	}

	private void expectInvalid(String field, String value) throws Exception {
		Map<String, String> change = new HashMap<>();
		change.put(field, value);
		register(change).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.errors[0].field").value(field));
		assertThat(countOrganizations()).isZero();
	}

	private int countOrganizations() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM organizations WHERE name = ?", Integer.class,
				organizationName);
	}

	private ResultActions register(Map<String, String> changes) throws Exception {
		Map<String, String> body = new HashMap<>(
				Map.of("organizationName", organizationName, "email", email, "name", "小明", "password", PASSWORD));
		body.putAll(changes);
		return mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(body)));
	}

}
