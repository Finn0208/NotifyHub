package com.notifyhub;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * 每次執行測試時隨機產生，repo 中沒有任何可用的金鑰。
 */
public final class TestJwtSecret {

	public static final String VALUE = random(32);

	private TestJwtSecret() {
	}

	public static String random(int bytes) {
		byte[] key = new byte[bytes];
		new SecureRandom().nextBytes(key);
		return Base64.getEncoder().encodeToString(key);
	}

}
