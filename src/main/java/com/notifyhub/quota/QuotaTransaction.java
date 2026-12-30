package com.notifyhub.quota;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 額度明細，只新增，不修改也不刪除。
 */
@Entity
@Table(name = "quota_transactions")
class QuotaTransaction {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private long organizationId;

	private Long messageId;

	@Enumerated(EnumType.STRING)
	private QuotaTransactionType type;

	private long points;

	private String note;

	private String idempotencyKey;

	private Long createdBy;

	private Instant createdAt;

	protected QuotaTransaction() {
	}

	static QuotaTransaction topUp(long organizationId, long points, String note, String idempotencyKey,
			long createdBy, Instant now) {
		QuotaTransaction transaction = new QuotaTransaction(organizationId, QuotaTransactionType.TOP_UP, points,
				createdBy, now);
		transaction.note = note;
		transaction.idempotencyKey = idempotencyKey;
		return transaction;
	}

	static QuotaTransaction forMessage(long organizationId, long messageId, QuotaTransactionType type, long points,
			Long createdBy, Instant now) {
		QuotaTransaction transaction = new QuotaTransaction(organizationId, type, points, createdBy, now);
		transaction.messageId = messageId;
		return transaction;
	}

	private QuotaTransaction(long organizationId, QuotaTransactionType type, long points, Long createdBy,
			Instant now) {
		this.organizationId = organizationId;
		this.type = type;
		this.points = points;
		this.createdBy = createdBy;
		this.createdAt = now;
	}

	Long getId() {
		return id;
	}

	Long getMessageId() {
		return messageId;
	}

	QuotaTransactionType getType() {
		return type;
	}

	long getPoints() {
		return points;
	}

	String getNote() {
		return note;
	}

	Instant getCreatedAt() {
		return createdAt;
	}

}
