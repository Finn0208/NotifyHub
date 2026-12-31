package com.notifyhub.member;

import java.time.Clock;
import java.util.Base64;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * 以 HS256 簽發與驗證 token。金鑰缺少或過短時，應用程式無法啟動。
 */
@Configuration(proxyBeanMethods = false)
class JwtConfig {

	private static final int MIN_KEY_BYTES = 32;

	private final SecretKey key;

	JwtConfig(@Value("${notifyhub.jwt.secret}") String secret) {
		this.key = parse(secret);
	}

	@Bean
	JwtEncoder jwtEncoder() {
		return NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
	}

	@Bean
	JwtDecoder jwtDecoder(Clock clock) {
		// 預設允許 60 秒的時鐘誤差
		JwtTimestampValidator timestamps = new JwtTimestampValidator();
		timestamps.setClock(clock);
		timestamps.setAllowEmptyExpiryClaim(false);
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
		decoder.setJwtValidator(timestamps);
		return decoder;
	}

	/** 錯誤訊息會寫入日誌，因此不可帶出金鑰或原始例外。 */
	private static SecretKey parse(String secret) {
		byte[] bytes;
		try {
			bytes = Base64.getDecoder().decode(secret.strip());
		}
		catch (IllegalArgumentException ex) {
			throw new IllegalStateException("NOTIFYHUB_JWT_SECRET 不是有效的 Base64");
		}
		if (bytes.length < MIN_KEY_BYTES) {
			throw new IllegalStateException("NOTIFYHUB_JWT_SECRET 未設定或過短，解碼後至少需要 " + MIN_KEY_BYTES + " bytes");
		}
		return new SecretKeySpec(bytes, "HmacSHA256");
	}

}
