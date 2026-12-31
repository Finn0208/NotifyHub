package com.notifyhub;

import static org.assertj.core.api.Assertions.assertThat;

import com.notifyhub.common.CurrentUserProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 使用獨立資料庫，避免 dev 的示範資料與 migration 紀錄影響其他測試。
 */
@SpringBootTest(properties = "notifyhub.dispatch.enabled=false")
@ActiveProfiles("dev")
class DevProfileTests {

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private CurrentUserProvider currentUserProvider;

	@DynamicPropertySource
	static void dataSourceProperties(DynamicPropertyRegistry registry) {
		SqlServerTestContainer sqlServer = SqlServerTestContainer.SHARED;
		sqlServer.start();
		sqlServer.createDatabase("notifyhub_dev");
		registry.add("spring.datasource.url", () -> sqlServer.jdbcUrl("notifyhub_dev"));
		registry.add("spring.datasource.username", sqlServer::getUsername);
		registry.add("spring.datasource.password", sqlServer::getPassword);
		registry.add("notifyhub.jwt.secret", () -> TestJwtSecret.VALUE);
	}

	@Test
	void fixedUserBelongsToDemoOrganization() {
		assertThat(jdbc.queryForObject("SELECT name FROM organizations WHERE id = ?", String.class,
				currentUserProvider.currentUser().organizationId()))
			.isEqualTo("示範企業");
	}

}
