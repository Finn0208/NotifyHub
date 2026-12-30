package com.notifyhub.message;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Null;

/**
 * @param scheduledAt 階段 6 才支援，先拒絕以免被忽略而立即送出
 */
record SendMessageRequest(@NotNull Long templateId, @NotBlank String phone, Map<String, String> variables,
		@Null(message = "尚未支援預約發送") Instant scheduledAt) {

	/** 值為 null 的變數等同未提供；排序後才能得到固定的雜湊。 */
	SendMessageRequest {
		TreeMap<String, String> sorted = new TreeMap<>();
		if (variables != null) {
			variables.forEach((name, value) -> {
				if (value != null) {
					sorted.put(name, value);
				}
			});
		}
		variables = sorted;
	}

	/** 內容的 SHA-256。同一號碼的不同寫法視為相同內容。 */
	String hash() {
		MessageDigest digest = sha256();
		update(digest, templateId.toString());
		update(digest, PhoneNumber.normalize(phone).orElse(phone));
		variables.forEach((name, value) -> {
			update(digest, name);
			update(digest, value);
		});
		return HexFormat.of().formatHex(digest.digest());
	}

	/** 加上長度，避免 "ab"+"c" 與 "a"+"bc" 得到相同結果。 */
	private static void update(MessageDigest digest, String value) {
		byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
		digest.update((bytes.length + ":").getBytes(StandardCharsets.UTF_8));
		digest.update(bytes);
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** 避免號碼與變數經由日誌外洩。 */
	@Override
	public String toString() {
		return "SendMessageRequest[templateId=" + templateId + "]";
	}

}
