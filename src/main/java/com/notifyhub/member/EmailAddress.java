package com.notifyhub.member;

import java.util.Locale;

/**
 * email 是登入帳號，儲存與比對前都要以相同方式正規化。
 */
final class EmailAddress {

	private EmailAddress() {
	}

	static String normalize(String email) {
		return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
	}

}
