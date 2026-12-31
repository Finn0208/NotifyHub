package com.notifyhub;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import com.notifyhub.common.CurrentUserProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
class NotifyHubApplicationTests {

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private MockMvc mvc;

	@Autowired
	private Map<String, CurrentUserProvider> currentUserProviders;

	@Test
	void databaseUsesReadCommittedSnapshot() {
		assertThat(jdbc.queryForObject(
				"SELECT is_read_committed_snapshot_on FROM sys.databases WHERE name = DB_NAME()", Boolean.class))
			.isTrue();
	}

	@Test
	void migrationCreatesOrganizationsWithoutDemoData() {
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM organizations WHERE name = N'示範企業'", Integer.class))
			.isZero();
	}

	@Test
	void createdByReferencesMembers() {
		assertThat(jdbc.queryForList("""
				SELECT OBJECT_NAME(parent_object_id) FROM sys.foreign_keys
				WHERE referenced_object_id = OBJECT_ID('members') AND is_not_trusted = 0 AND is_disabled = 0""",
				String.class))
			.containsExactlyInAnyOrder("templates", "message_batches", "messages", "quota_transactions");
	}

	@Test
	void testProfileHasNoFakeUser() {
		assertThat(currentUserProviders).containsOnlyKeys("authenticatedCurrentUserProvider");
	}

	@Test
	void swaggerUiAndApiDocsAreAvailable() throws Exception {
		mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
		mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andExpect(jsonPath("$.openapi").exists())
			.andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
			.andExpect(jsonPath("$.security[0].bearerAuth").exists())
			.andExpect(jsonPath("$.paths['/api/v1/auth/login'].post.security").isEmpty())
			.andExpect(jsonPath("$.paths['/api/v1/me'].get.security").doesNotExist());
	}

}
