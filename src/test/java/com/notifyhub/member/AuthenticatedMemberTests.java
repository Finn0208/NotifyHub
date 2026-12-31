package com.notifyhub.member;

import static com.notifyhub.member.MemberAccounts.bearer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.notifyhub.TestDatabaseConfiguration;
import com.notifyhub.member.MemberAccounts.Account;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

/**
 * 不模擬 CurrentUserProvider，確認業務資料使用登入會員的 ID 與企業。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
class AuthenticatedMemberTests {

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JsonMapper json;

	@Test
	void dataBelongsToAuthenticatedMemberAndOrganization() throws Exception {
		MemberAccounts accounts = new MemberAccounts(mvc, jdbc, json);
		Account owner = accounts.register();
		Account outsider = accounts.register();

		String body = mvc
			.perform(post("/api/v1/templates").with(bearer(accounts.token(owner)))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\": \"通知\", \"content\": \"內容\"}"))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();
		long id = JsonPath.<Number>read(body, "$.id").longValue();

		assertThat(jdbc.queryForMap("SELECT organization_id, created_by FROM templates WHERE id = ?", id))
			.containsEntry("organization_id", owner.organizationId())
			.containsEntry("created_by", owner.id());
		mvc.perform(get("/api/v1/templates/" + id).with(bearer(accounts.token(owner)))).andExpect(status().isOk());
		mvc.perform(get("/api/v1/templates/" + id).with(bearer(accounts.token(outsider))))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

}
