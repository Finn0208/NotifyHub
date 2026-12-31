package com.notifyhub.member;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 計算與比對都很慢，不可在交易中呼叫，避免占用資料庫連線。
 */
@Component
class PasswordHasher {

	private final PasswordEncoder encoder;

	/** 沒有會員可比對時使用，與真正的雜湊值演算法、強度都相同。 */
	private final String placeholderHash;

	PasswordHasher(PasswordEncoder encoder) {
		this.encoder = encoder;
		this.placeholderHash = encoder.encode(UUID.randomUUID().toString());
	}

	String hash(String password) {
		return encoder.encode(password);
	}

	/**
	 * 不論結果為何都執行一次比對，避免由回應時間推測帳號狀態。
	 * @param hash 會員不存在時為 null，結果一定是 false
	 */
	boolean matches(String password, String hash) {
		// bcrypt 只看前 72 bytes，超過的密碼不可能是正確的，改以固定值比對。不可用空字串，encoder 會略過雜湊
		boolean tooLong = password.getBytes(StandardCharsets.UTF_8).length > ValidPassword.MAX_BYTES;
		boolean matched = encoder.matches(tooLong ? "too-long" : password, hash == null ? placeholderHash : hash);
		return matched && !tooLong && hash != null;
	}

}
