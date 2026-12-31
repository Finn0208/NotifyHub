package com.notifyhub;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

/**
 * 整合測試以 {@code @Import} 引入，連線到共用的 SQL Server 容器，並提供簽發 token 的金鑰。
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestDatabaseConfiguration {

	@Bean
	DynamicPropertyRegistrar dataSourceProperties() {
		SqlServerTestContainer sqlServer = SqlServerTestContainer.SHARED;
		sqlServer.start();
		return registry -> {
			registry.add("spring.datasource.url", () -> sqlServer.jdbcUrl("notifyhub"));
			registry.add("spring.datasource.username", sqlServer::getUsername);
			registry.add("spring.datasource.password", sqlServer::getPassword);
			registry.add("notifyhub.jwt.secret", () -> TestJwtSecret.VALUE);
		};
	}

}
