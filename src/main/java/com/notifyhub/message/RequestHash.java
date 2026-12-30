package com.notifyhub.message;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * 計算請求內容的 SHA-256，用來判斷相同 Idempotency-Key 的內容是否相同。
 */
final class RequestHash {

	private final MessageDigest digest;

	RequestHash() {
		try {
			digest = MessageDigest.getInstance("SHA-256");
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** 加上長度，避免 "ab"+"c" 與 "a"+"bc" 得到相同結果。 */
	RequestHash add(Object value) {
		byte[] bytes = value.toString().getBytes(StandardCharsets.UTF_8);
		digest.update((bytes.length + ":").getBytes(StandardCharsets.UTF_8));
		digest.update(bytes);
		return this;
	}

	/** 同一號碼的不同寫法視為相同內容。 */
	RequestHash addPhone(String phone) {
		return add(phone == null ? "" : PhoneNumber.normalize(phone).orElse(phone));
	}

	String toHex() {
		return HexFormat.of().formatHex(digest.digest());
	}

}
