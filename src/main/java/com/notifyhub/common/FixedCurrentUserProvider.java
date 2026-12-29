package com.notifyhub.common;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 會員模組完成前使用的固定使用者，不可在 dev、test 以外的 profile 載入。
 */
@Component
@Profile({ "dev", "test" })
class FixedCurrentUserProvider implements CurrentUserProvider {

	// organizationId 對應 db/dev/R__demo_organization.sql
	private static final CurrentUser USER = new CurrentUser(1L, 1L, Role.ADMIN);

	@Override
	public CurrentUser currentUser() {
		return USER;
	}

}
