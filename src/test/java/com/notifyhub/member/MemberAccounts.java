package com.notifyhub.member;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import com.notifyhub.common.Role;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.json.JsonMapper;

/**
 * 透過 API 註冊與登入，取得真正的 token。
 */
record MemberAccounts(MockMvc mvc, JdbcTemplate jdbc, JsonMapper json) {

	static final String PASSWORD = "correct horse battery";

	record Account(long id, long organizationId, String email) {
	}

	/** 註冊新企業，回傳第一位 ADMIN。 */
	Account register() throws Exception {
		String email = UUID.randomUUID() + "@example.com";
		String body = mvc
			.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
				.content(json.writeValueAsString(
						Map.of("organizationName", "測試企業", "email", email, "name", "測試會員", "password", PASSWORD))))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();
		long id = JsonPath.<Number>read(body, "$.id").longValue();
		return new Account(id,
				jdbc.queryForObject("SELECT organization_id FROM members WHERE id = ?", Long.class, id), email);
	}

	/** 在同一個企業新增會員，密碼與 admin 相同。 */
	Account addMember(Account admin, Role role) {
		String email = UUID.randomUUID() + "@example.com";
		long id = jdbc.queryForObject("""
				INSERT INTO members (organization_id, email, name, password_hash, role, created_at, updated_at)
				OUTPUT inserted.id
				SELECT organization_id, ?, name, password_hash, ?, created_at, updated_at FROM members WHERE id = ?""",
				Long.class, email, role.name(), admin.id());
		return new Account(id, admin.organizationId(), email);
	}

	ResultActions login(String email, String password) throws Exception {
		return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("email", email, "password", password))));
	}

	String token(Account account) throws Exception {
		return token(account.email(), PASSWORD);
	}

	String token(String email, String password) throws Exception {
		return JsonPath.read(login(email, password).andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString(), "$.accessToken");
	}

	static RequestPostProcessor bearer(String token) {
		return request -> {
			request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
			return request;
		};
	}

}
