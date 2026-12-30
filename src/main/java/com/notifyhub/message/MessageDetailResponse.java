package com.notifyhub.message;

import java.time.Instant;

import com.notifyhub.template.SmsEncoding;

/**
 * @param lastErrorCode 最近一次失敗的原因，沒有失敗過或已送出為 null
 * @param completedAt 失敗或取消的時間
 */
record MessageDetailResponse(long id, long templateId, MessageStatus status, String phone, String content,
		SmsEncoding encoding, int segments, int attemptCount, String lastErrorCode, Instant scheduledAt,
		Instant createdAt, Instant sentAt, Instant completedAt) {

	static MessageDetailResponse from(Message message) {
		return new MessageDetailResponse(message.getId(), message.getTemplateId(), message.getStatus(),
				message.getPhone(), message.getContent(), message.getEncoding(), message.getSegments(),
				message.getAttemptCount(), message.getLastErrorCode(), message.getScheduledAt(),
				message.getCreatedAt(), message.getSentAt(), message.getCompletedAt());
	}

}
