package com.notifyhub.message;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 狀態不存欄位，由訊息統計得出。
 */
@Entity
@Table(name = "message_batches")
class MessageBatch {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private long organizationId;

	private long templateId;

	private String name;

	private int totalCount;

	private Instant scheduledAt;

	private Instant cancelledAt;

	private String idempotencyKey;

	private String requestHash;

	private long createdBy;

	private Instant createdAt;

	protected MessageBatch() {
	}

	MessageBatch(long organizationId, CreateBatchRequest request, String idempotencyKey, String requestHash,
			long createdBy, Instant now) {
		this.organizationId = organizationId;
		this.templateId = request.templateId();
		this.name = request.name();
		this.totalCount = request.recipients().size();
		this.scheduledAt = request.scheduledAt();
		this.idempotencyKey = idempotencyKey;
		this.requestHash = requestHash;
		this.createdBy = createdBy;
		this.createdAt = now;
	}

	Long getId() {
		return id;
	}

	long getOrganizationId() {
		return organizationId;
	}

	long getTemplateId() {
		return templateId;
	}

	String getName() {
		return name;
	}

	int getTotalCount() {
		return totalCount;
	}

	Instant getScheduledAt() {
		return scheduledAt;
	}

	Instant getCancelledAt() {
		return cancelledAt;
	}

	String getRequestHash() {
		return requestHash;
	}

	long getCreatedBy() {
		return createdBy;
	}

	Instant getCreatedAt() {
		return createdAt;
	}

}
