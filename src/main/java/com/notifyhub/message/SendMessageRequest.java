package com.notifyhub.message;

import java.time.Instant;
import java.util.Map;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * @param scheduledAt 預約時間，null 代表立即排入
 */
record SendMessageRequest(@NotNull Long templateId, @NotBlank String phone, Map<String, String> variables,
		Instant scheduledAt) {

	SendMessageRequest {
		variables = RequestValues.variables(variables);
		scheduledAt = RequestValues.scheduledAt(scheduledAt);
	}

	/** 沒有預約時間時不納入，讓開放預約之前建立的訊息仍可用相同內容重送。 */
	String hash() {
		RequestHash hash = new RequestHash().add(templateId).addPhone(phone);
		variables.forEach((name, value) -> hash.add(name).add(value));
		if (scheduledAt != null) {
			hash.add(scheduledAt);
		}
		return hash.toHex();
	}

	/** 避免號碼與變數經由日誌外洩。 */
	@Override
	public String toString() {
		return "SendMessageRequest[templateId=" + templateId + "]";
	}

}
