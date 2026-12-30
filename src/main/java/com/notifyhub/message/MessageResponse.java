package com.notifyhub.message;

import java.time.Instant;

import com.notifyhub.template.SmsEncoding;

/**
 * 建立與列表使用，不含簡訊內容。
 */
record MessageResponse(long id, MessageStatus status, String phone, SmsEncoding encoding, int segments,
		Instant scheduledAt, Instant createdAt) {

	static MessageResponse from(Message message) {
		return new MessageResponse(message.getId(), message.getStatus(), message.getPhone(), message.getEncoding(),
				message.getSegments(), message.getScheduledAt(), message.getCreatedAt());
	}

}
