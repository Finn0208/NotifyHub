package com.notifyhub.member;

import java.util.List;

import com.notifyhub.common.CurrentUser;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

/**
 * 由 {@link SecurityConfig} 建立而不是 bean，否則 Spring MVC 會把它註冊成一般的型別轉換器。
 * 簽章與期限驗證後執行。每個請求都讀取會員目前的狀態、角色與企業，因此停用與角色變更立即生效。
 */
class MemberAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

	private final MemberRepository members;

	MemberAuthenticationConverter(MemberRepository members) {
		this.members = members;
	}

	@Override
	public AbstractAuthenticationToken convert(Jwt jwt) {
		if (!(jwt.getClaim(JwtService.TOKEN_VERSION_CLAIM) instanceof Number tokenVersion)) {
			throw invalidToken();
		}
		Member member = members.findById(memberId(jwt))
			.filter(found -> found.getStatus() == MemberStatus.ACTIVE)
			.filter(found -> found.getTokenVersion() == tokenVersion.longValue())
			.orElseThrow(MemberAuthenticationConverter::invalidToken);
		CurrentUser user = new CurrentUser(member.getId(), member.getOrganizationId(), member.getRole());
		return UsernamePasswordAuthenticationToken.authenticated(user, null,
				List.of(new SimpleGrantedAuthority("ROLE_" + member.getRole())));
	}

	private static long memberId(Jwt jwt) {
		try {
			return Long.parseLong(jwt.getSubject());
		}
		catch (NumberFormatException ex) {
			throw invalidToken();
		}
	}

	private static InvalidBearerTokenException invalidToken() {
		return new InvalidBearerTokenException("Token is no longer valid");
	}

}
