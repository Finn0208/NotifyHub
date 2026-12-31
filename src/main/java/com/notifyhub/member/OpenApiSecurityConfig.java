package com.notifyhub.member;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Configuration;

/**
 * 讓 Swagger UI 顯示 Authorize 按鈕，並在請求帶上 token。
 */
@Configuration(proxyBeanMethods = false)
@OpenAPIDefinition(security = @SecurityRequirement(name = OpenApiSecurityConfig.SCHEME))
@SecurityScheme(name = OpenApiSecurityConfig.SCHEME, type = SecuritySchemeType.HTTP, scheme = "bearer",
		bearerFormat = "JWT")
class OpenApiSecurityConfig {

	static final String SCHEME = "bearerAuth";

}
