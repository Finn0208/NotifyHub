package com.notifyhub.message;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * @param scheduledAt 預約時間，null 代表立即排入
 */
record CreateBatchRequest(@NotBlank @Size(max = 100) String name, @NotNull Long templateId,
		@NotEmpty @Size(max = 1000) List<@NotNull Recipient> recipients, Instant scheduledAt) {

	CreateBatchRequest {
		name = name == null ? null : name.strip();
		scheduledAt = RequestValues.scheduledAt(scheduledAt);
	}

	/** 收件人的順序也視為內容的一部分。 */
	String hash() {
		RequestHash hash = new RequestHash().add(name)
			.add(templateId)
			.add(scheduledAt == null ? "" : scheduledAt)
			.add(recipients.size());
		for (Recipient recipient : recipients) {
			hash.addPhone(recipient.phone()).add(recipient.variables().size());
			recipient.variables().forEach((key, value) -> hash.add(key).add(value));
		}
		return hash.toHex();
	}

	/** 避免號碼與變數經由日誌外洩。 */
	@Override
	public String toString() {
		return "CreateBatchRequest[templateId=" + templateId + "]";
	}

	/** 號碼由 {@link BatchService} 檢查，才能一次回傳所有收件人的錯誤。 */
	record Recipient(String phone, Map<String, String> variables) {

		Recipient {
			variables = RequestValues.variables(variables);
		}

		/** 避免號碼與變數經由日誌外洩。 */
		@Override
		public String toString() {
			return "Recipient[]";
		}

	}

}
