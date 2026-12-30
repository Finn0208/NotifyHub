package com.notifyhub.message;

import java.time.Instant;

/**
 * @param finishedAt 尚未完成為 null
 */
record MessageAttemptResponse(int attemptNo, AttemptResult result, String errorCode, Instant startedAt,
		Instant finishedAt) {

	static MessageAttemptResponse from(MessageAttempt attempt) {
		return new MessageAttemptResponse(attempt.getAttemptNo(), attempt.getResult(), attempt.getErrorCode(),
				attempt.getStartedAt(), attempt.getFinishedAt());
	}

}
