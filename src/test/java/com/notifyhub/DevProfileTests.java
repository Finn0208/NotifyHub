package com.notifyhub;

import static org.assertj.core.api.Assertions.assertThat;

import com.notifyhub.common.CurrentUserProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * dev profile 只提供本機資料庫的連線設定，沒有假使用者與示範資料。
 */
@SpringBootTest(properties = "notifyhub.dispatch.enabled=false")
@ActiveProfiles("dev")
@Import(TestDatabaseConfiguration.class)
class DevProfileTests {

	@Autowired
	private ApplicationContext context;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void hasNoFakeUserOrDemoData() {
		assertThat(context.getBeansOfType(CurrentUserProvider.class))
			.containsOnlyKeys("authenticatedCurrentUserProvider");
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version IS NULL",
				Integer.class))
			.isZero();
	}

}
