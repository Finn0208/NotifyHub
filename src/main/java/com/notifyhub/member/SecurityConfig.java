package com.notifyhub.member;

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

	/** 只用 Authorization header 而不用 cookie，因此不需要 CSRF 防護與 session。 */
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
				.requestMatchers("/api/v1/**")
				.authenticated()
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
