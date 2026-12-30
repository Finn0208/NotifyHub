package com.notifyhub.message;

import java.time.Instant;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 每次領取新增一筆，結果以 {@link MessageAttemptRepository#finish} 寫入一次。
 */
@Entity
@Table(name = "message_attempts")
class MessageAttempt {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private long messageId;

	private int attemptNo;

	@Enumerated(EnumType.STRING)
	private AttemptResult result;

	private String errorCode;

	private String errorMessage;

	private Instant startedAt;

	private Instant finishedAt;

	protected MessageAttempt() {
	}

	MessageAttempt(long messageId, int attemptNo, Instant now) {
		this.messageId = messageId;
		this.attemptNo = attemptNo;
		this.result = AttemptResult.STARTED;
		this.startedAt = now;
	}

	int getAttemptNo() {
		return attemptNo;
	}

	AttemptResult getResult() {
		return result;
	}

	String getErrorCode() {
		return errorCode;
	}

	Instant getStartedAt() {
		return startedAt;
	}

	Instant getFinishedAt() {
		return finishedAt;
	}

}
