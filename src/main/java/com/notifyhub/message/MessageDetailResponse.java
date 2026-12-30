package com.notifyhub.message;

import java.time.Instant;
import java.util.List;

import com.notifyhub.template.SmsEncoding;

/**
 * @param lastErrorCode 最近一次失敗的原因，沒有失敗過、已送出或手動重試後為 null
 * @param completedAt 送達、未送達、失敗或取消的時間，SENT 時為 null
 * @param attempts 所有嘗試紀錄，舊的在前
 */
record MessageDetailResponse(long id, long templateId, MessageStatus status, String phone, String content,
		SmsEncoding encoding, int segments, int attemptCount, String lastErrorCode, Instant scheduledAt,
		Instant createdAt, Instant sentAt, Instant completedAt, List<MessageAttemptResponse> attempts) {

	static MessageDetailResponse from(Message message, List<MessageAttempt> attempts) {
		return new MessageDetailResponse(message.getId(), message.getTemplateId(), message.getStatus(),
				message.getPhone(), message.getContent(), message.getEncoding(), message.getSegments(),
				message.getAttemptCount(), message.getLastErrorCode(), message.getScheduledAt(),
				message.getCreatedAt(), message.getSentAt(), message.getCompletedAt(),
				attempts.stream().map(MessageAttemptResponse::from).toList());
	}

}
