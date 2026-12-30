package com.notifyhub.message;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * 狀態只能以條件式更新改變，回傳 0 代表已被其他程序改變，不可再動額度。
 */
interface MessageRepository extends Repository<Message, Long> {

	Message saveAndFlush(Message message);

	Optional<Message> findByIdAndOrganizationId(long id, long organizationId);

	Optional<Message> findByOrganizationIdAndIdempotencyKey(long organizationId, String idempotencyKey);

	/** phonePattern 是 LIKE 樣式，正規化後的號碼不含萬用字元；batchId 為 null 代表不篩選。 */
	@Query("""
			SELECT m FROM Message m
			WHERE m.organizationId = :organizationId AND m.status IN :statuses AND m.phone LIKE :phonePattern
			AND (:batchId IS NULL OR m.batchId = :batchId)
			AND m.createdAt >= :from AND m.createdAt < :to
			""")
	Page<Message> search(long organizationId, Collection<MessageStatus> statuses, String phonePattern, Long batchId,
			Instant from, Instant to, Pageable pageable);

	@Query("""
			SELECT new com.notifyhub.message.StatusCount(m.status, COUNT(m)) FROM Message m
			WHERE m.batchId = :batchId AND m.organizationId = :organizationId
			GROUP BY m.status
			""")
	List<StatusCount> countByStatus(long batchId, long organizationId);

	@Query("SELECT SUM(m.segments) FROM Message m WHERE m.batchId = :batchId AND m.organizationId = :organizationId")
	long sumSegmentsByBatch(long batchId, long organizationId);

	/**
	 * 領取到期的訊息。鎖定提示不可省略，status 也須維持常值，理由見 docs/database.md 的「發送佇列」。
	 */
	@Query(nativeQuery = true, value = """
			WITH due AS (
			    SELECT TOP (:limit) *
			    FROM messages WITH (UPDLOCK, READPAST, ROWLOCK, INDEX(idx_messages_due))
			    WHERE status IN ('PENDING', 'RETRY_WAIT') AND next_attempt_at <= :now
			    ORDER BY next_attempt_at, id
			)
			UPDATE due
			SET status = 'PROCESSING', attempt_count = attempt_count + 1,
			    claim_token = NEWID(), locked_until = :lockedUntil
			OUTPUT inserted.*
			""")
	List<Message> claimDue(int limit, Instant now, Instant lockedUntil);

	@Modifying
	@Query("""
			UPDATE Message m
			SET m.status = CANCELLED, m.completedAt = :now, m.nextAttemptAt = NULL
			WHERE m.id = :id AND m.organizationId = :organizationId AND m.status IN (PENDING, RETRY_WAIT)
			""")
	int cancel(long id, long organizationId, Instant now);

	@Modifying
	@Query("""
			UPDATE Message m
			SET m.status = SENT, m.provider = :provider, m.providerMessageId = :providerMessageId, m.sentAt = :now,
			    m.lastErrorCode = NULL, m.nextAttemptAt = NULL, m.claimToken = NULL, m.lockedUntil = NULL
			WHERE m.id = :id AND m.status = PROCESSING AND m.claimToken = :claimToken
			""")
	int markSent(long id, UUID claimToken, String provider, String providerMessageId, Instant now);

	/** 發送失敗。status 為 RETRY_WAIT 時帶 nextAttemptAt，為 FAILED 時帶 completedAt，另一個為 null。 */
	@Modifying
	@Query("""
			UPDATE Message m
			SET m.status = :status, m.lastErrorCode = :errorCode, m.nextAttemptAt = :nextAttemptAt,
			    m.completedAt = :completedAt, m.claimToken = NULL, m.lockedUntil = NULL
			WHERE m.id = :id AND m.status = PROCESSING AND m.claimToken = :claimToken
			""")
	int markUnsuccessful(long id, UUID claimToken, MessageStatus status, String errorCode, Instant nextAttemptAt,
			Instant completedAt);

	@Query("""
			SELECT m FROM Message m WHERE m.status = PROCESSING AND m.lockedUntil <= :now
			ORDER BY m.lockedUntil, m.id
			""")
	List<Message> findExpired(Instant now, Limit limit);

	/** 與 {@link #markUnsuccessful} 相同，但只處理領取已逾時的訊息。 */
	@Modifying
	@Query("""
			UPDATE Message m
			SET m.status = :status, m.lastErrorCode = :errorCode, m.nextAttemptAt = :nextAttemptAt,
			    m.completedAt = :completedAt, m.claimToken = NULL, m.lockedUntil = NULL
			WHERE m.id = :id AND m.status = PROCESSING AND m.claimToken = :claimToken AND m.lockedUntil <= :now
			""")
	int recover(long id, UUID claimToken, MessageStatus status, String errorCode, Instant nextAttemptAt,
			Instant completedAt, Instant now);

	/** 手動重試，開始新的一輪並清除上一輪的結果；舊的失敗原因保留在嘗試紀錄。 */
	@Modifying
	@Query("""
			UPDATE Message m
			SET m.status = PENDING, m.maxAttempts = m.attemptCount + :attemptsPerRound, m.nextAttemptAt = :now,
			    m.completedAt = NULL, m.lastErrorCode = NULL, m.provider = NULL, m.providerMessageId = NULL,
			    m.sentAt = NULL
			WHERE m.id = :id AND m.organizationId = :organizationId AND m.status = FAILED
			""")
	int retry(long id, long organizationId, int attemptsPerRound, Instant now);

}
