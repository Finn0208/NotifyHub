package com.notifyhub.member;

import com.notifyhub.common.Role;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {

	private static final String ADMIN = Role.ADMIN.name();

	private static final String OPERATOR = Role.OPERATOR.name();

	/**
	 * 所有端點的權限都集中在這裡，由上而下比對，第一個符合的規則生效。
	 * 只用 Authorization header 而不用 cookie，因此不需要 CSRF 防護與 session。
	 */
	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, MemberRepository members,
			SecurityErrorHandler errorHandler) throws Exception {
		return http.csrf(AbstractHttpConfigurer::disable)
			.logout(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(requests -> requests
				// 否則 Controller 之外的錯誤會被蓋成 401
				.dispatcherTypeMatchers(DispatcherType.ERROR)
				.permitAll()
				.requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login")
				.permitAll()
				.requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**")
				.permitAll()
				.requestMatchers("/api/v1/me/**")
				.authenticated()
				.requestMatchers("/api/v1/members/**")
				.hasRole(ADMIN)
				.requestMatchers(HttpMethod.POST, "/api/v1/quota/top-ups")
				.hasRole(ADMIN)
				.requestMatchers(HttpMethod.GET, "/api/v1/**")
				.authenticated()
				// 預覽不會改變資料，視為查詢
				.requestMatchers(HttpMethod.POST, "/api/v1/templates/{id}/preview")
				.authenticated()
				.requestMatchers("/api/v1/**")
				.hasAnyRole(ADMIN, OPERATOR)
				.anyRequest()
				.denyAll())
			.oauth2ResourceServer(server -> server.authenticationEntryPoint(errorHandler)
				.accessDeniedHandler(errorHandler)
				.jwt(jwt -> jwt.jwtAuthenticationConverter(new MemberAuthenticationConverter(members))))
			.exceptionHandling(
					handling -> handling.authenticationEntryPoint(errorHandler).accessDeniedHandler(errorHandler))
			.build();
	}

}
