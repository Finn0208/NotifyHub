package com.notifyhub.member;

import com.notifyhub.common.CurrentUser;
import com.notifyhub.common.CurrentUserProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * 目前使用者來自 {@link MemberAuthenticationConverter} 驗證過的 token。
 */
@Component
class AuthenticatedCurrentUserProvider implements CurrentUserProvider {

	@Override
	public CurrentUser currentUser() {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication != null && authentication.getPrincipal() instanceof CurrentUser user) {
			return user;
		}
		// 未登入的請求已被 SecurityConfig 擋下，走到這裡屬於程式錯誤
		throw new IllegalStateException("No authenticated member");
	}

}
