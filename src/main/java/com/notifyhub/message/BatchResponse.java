package com.notifyhub.message;

import java.time.Instant;

/**
 * 列表使用，不含各狀態數量。
 */
record BatchResponse(long id, String name, long templateId, int totalCount, Instant scheduledAt, Instant createdAt,
		Instant cancelledAt) {

	static BatchResponse from(MessageBatch batch) {
		return new BatchResponse(batch.getId(), batch.getName(), batch.getTemplateId(), batch.getTotalCount(),
				batch.getScheduledAt(), batch.getCreatedAt(), batch.getCancelledAt());
	}

}
