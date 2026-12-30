package com.notifyhub.message;

import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface MessageAttemptRepository extends Repository<MessageAttempt, Long> {

	MessageAttempt save(MessageAttempt attempt);

	/** 呼叫端須先確認訊息屬於目前的企業。 */
	List<MessageAttempt> findByMessageIdOrderByAttemptNo(long messageId);

	@Modifying
	@Query("""
			UPDATE MessageAttempt a
			SET a.result = :result, a.errorCode = :errorCode, a.errorMessage = :errorMessage, a.finishedAt = :now
			WHERE a.messageId = :messageId AND a.attemptNo = :attemptNo AND a.result = STARTED
			""")
	int finish(long messageId, int attemptNo, AttemptResult result, String errorCode, String errorMessage,
			Instant now);

}
