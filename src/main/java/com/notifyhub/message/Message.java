package com.notifyhub.message;

import java.time.Instant;
import java.util.UUID;

import com.notifyhub.template.RenderedContent;
import com.notifyhub.template.SmsEncoding;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 建立後的狀態只能以 {@link MessageRepository} 的條件式更新改變，因此沒有修改用的方法。
 */
@Entity
@Table(name = "messages")
class Message {

	/** 每輪的嘗試次數上限。 */
	static final int ATTEMPTS_PER_ROUND = 4;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private long organizationId;

	private long templateId;

	/** 單筆發送的訊息為 null；批次的訊息由 {@link MessageBulkRepository} 新增。 */
	private Long batchId;

	private String phone;

	private String content;

	@Enumerated(EnumType.STRING)
	private SmsEncoding encoding;

	private int segments;

	@Enumerated(EnumType.STRING)
	private MessageStatus status;

	private Instant scheduledAt;

	private Instant nextAttemptAt;

	private int attemptCount;

	private int maxAttempts;

	private UUID claimToken;

	private Instant lockedUntil;

	private String provider;

	private String providerMessageId;

	private String lastErrorCode;

	/** 下次查詢送達結果的時間，查詢中則為領取期限；SENT 時為 null 代表已停止查詢。 */
	private Instant nextReceiptCheckAt;

	private Instant sentAt;

	private Instant completedAt;

	private String idempotencyKey;

	private String requestHash;

	private long createdBy;

	private Instant createdAt;

	protected Message() {
	}

	Message(long organizationId, long templateId, String phone, RenderedContent rendered, Instant scheduledAt,
			String idempotencyKey, String requestHash, long createdBy, Instant now) {
		this.organizationId = organizationId;
		this.templateId = templateId;
		this.phone = phone;
		this.content = rendered.content();
		this.encoding = rendered.encoding();
		this.segments = rendered.segments();
		this.status = MessageStatus.PENDING;
		this.scheduledAt = scheduledAt;
		this.nextAttemptAt = scheduledAt == null ? now : scheduledAt;
		this.maxAttempts = ATTEMPTS_PER_ROUND;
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

	String getPhone() {
		return phone;
	}

	String getContent() {
		return content;
	}

	SmsEncoding getEncoding() {
		return encoding;
	}

	int getSegments() {
		return segments;
	}

	MessageStatus getStatus() {
		return status;
	}

	Instant getScheduledAt() {
		return scheduledAt;
	}

	int getAttemptCount() {
		return attemptCount;
	}

	/** 本輪第幾次嘗試，從 1 開始；手動重試會提高 maxAttempts 開始新的一輪。 */
	int getAttemptInRound() {
		return attemptCount - (maxAttempts - ATTEMPTS_PER_ROUND);
	}

	boolean isLastAttemptInRound() {
		return attemptCount >= maxAttempts;
	}

	UUID getClaimToken() {
		return claimToken;
	}

	String getProviderMessageId() {
		return providerMessageId;
	}

	String getLastErrorCode() {
		return lastErrorCode;
	}

	Instant getNextReceiptCheckAt() {
		return nextReceiptCheckAt;
	}

	Instant getSentAt() {
		return sentAt;
	}

	Instant getCompletedAt() {
		return completedAt;
	}

	String getRequestHash() {
		return requestHash;
	}

	Instant getCreatedAt() {
		return createdAt;
	}

}
