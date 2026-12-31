package com.notifyhub;

import static org.assertj.core.api.Assertions.assertThat;

import com.notifyhub.common.CurrentUserProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;

/**
 * 沒有任何 profile 時，只要提供資料庫與金鑰就能啟動，且沒有假使用者。
 */
@SpringBootTest(properties = "notifyhub.dispatch.enabled=false")
@Import(TestDatabaseConfiguration.class)
class DefaultProfileTests {

	@Autowired
	private ApplicationContext context;

	@Test
	void startsWithoutProfileAndUsesAuthenticatedMember() {
		assertThat(context.getEnvironment().getActiveProfiles()).isEmpty();
		assertThat(context.getBeansOfType(CurrentUserProvider.class))
			.containsOnlyKeys("authenticatedCurrentUserProvider");
	}

}
