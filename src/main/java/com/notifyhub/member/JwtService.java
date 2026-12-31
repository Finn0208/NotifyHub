package com.notifyhub.member;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/**
 * 簽發 token。內容只有會員 ID 與 token 版本，角色與企業在每個請求由 {@link MemberAuthenticationConverter} 讀取。
 */
@Service
class JwtService {

	static final Duration VALIDITY = Duration.ofHours(2);

	static final String TOKEN_VERSION_CLAIM = "ver";

	private final JwtEncoder encoder;

	private final Clock clock;

	JwtService(JwtEncoder encoder, Clock clock) {
		this.encoder = encoder;
		this.clock = clock;
	}

	String issue(long memberId, int tokenVersion) {
		Instant now = clock.instant();
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.subject(String.valueOf(memberId))
			.claim(TOKEN_VERSION_CLAIM, tokenVersion)
			.issuedAt(now)
			.expiresAt(now.plus(VALIDITY))
			.build();
		return encoder.encode(JwtEncoderParameters.from(claims)).getTokenValue();
	}

}
