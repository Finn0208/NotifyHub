package com.notifyhub.member;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import com.notifyhub.common.ApiException;
import com.notifyhub.common.ErrorCode;
import org.springframework.stereotype.Service;

@Service
class LoginService {

	private static final Duration LOCK_DURATION = Duration.ofMinutes(15);

	private final MemberRepository members;

	private final PasswordHasher passwordHasher;

	private final JwtService jwtService;

	private final Clock clock;

	LoginService(MemberRepository members, PasswordHasher passwordHasher, JwtService jwtService, Clock clock) {
		this.members = members;
		this.passwordHasher = passwordHasher;
		this.jwtService = jwtService;
		this.clock = clock;
	}

	/**
	 * 不可加上 {@code @Transactional}：失敗次數由 {@link MemberRepository} 在自己的交易中提交，
	 * 之後拋出的例外才不會讓它一起復原；雜湊比對也不會占用資料庫連線。
	 * @throws ApiException 任何原因的失敗都是 {@link ErrorCode#INVALID_CREDENTIALS}
	 */
	LoginResponse login(LoginRequest request) {
		Member member = members.findByEmail(request.email()).orElse(null);
		// 會員不存在、已停用或鎖定中也要比對，讓回應時間相近
		boolean matched = passwordHasher.matches(request.password(), member == null ? null : member.getPasswordHash());
		if (member == null || member.getStatus() != MemberStatus.ACTIVE) {
			throw invalidCredentials();
		}
		Instant now = clock.instant();
		if (!matched) {
			members.recordLoginFailure(member.getId(), now, now.plus(LOCK_DURATION));
			throw invalidCredentials();
		}
		// 更新 0 筆代表鎖定中，或比對期間會員被停用、密碼被修改
		if (members.recordLoginSuccess(member.getId(), member.getTokenVersion(), now) == 0) {
			throw invalidCredentials();
		}
		return new LoginResponse(jwtService.issue(member.getId(), member.getTokenVersion()), "Bearer",
				JwtService.VALIDITY.toSeconds());
	}

	private static ApiException invalidCredentials() {
		return new ApiException(ErrorCode.INVALID_CREDENTIALS);
	}

}
