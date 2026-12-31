package com.notifyhub.member;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 註冊與登入，不需要登入即可使用。
 */
@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

	private final RegistrationService registrations;

	private final LoginService logins;

	AuthController(RegistrationService registrations, LoginService logins) {
		this.registrations = registrations;
		this.logins = logins;
	}

	@PostMapping("/register")
	@ResponseStatus(HttpStatus.CREATED)
	MemberResponse register(@Valid @RequestBody RegisterRequest request) {
		return registrations.register(request);
	}

	@PostMapping("/login")
	LoginResponse login(@Valid @RequestBody LoginRequest request) {
		return logins.login(request);
	}

}
