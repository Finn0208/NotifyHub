package com.notifyhub.message;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * @param cancelledAt 第一次取消的時間
 * @param statusCounts 各狀態的訊息數量，沒有訊息的狀態為 0
 */
record BatchDetailResponse(long id, String name, long templateId, int totalCount, Instant scheduledAt,
		Instant createdAt, Instant cancelledAt, Map<MessageStatus, Long> statusCounts) {

	static BatchDetailResponse from(MessageBatch batch, List<StatusCount> counts) {
		Map<MessageStatus, Long> statusCounts = new EnumMap<>(MessageStatus.class);
		for (MessageStatus status : MessageStatus.values()) {
			statusCounts.put(status, 0L);
		}
		counts.forEach(count -> statusCounts.put(count.status(), count.count()));
		return new BatchDetailResponse(batch.getId(), batch.getName(), batch.getTemplateId(), batch.getTotalCount(),
				batch.getScheduledAt(), batch.getCreatedAt(), batch.getCancelledAt(), statusCounts);
	}

}
