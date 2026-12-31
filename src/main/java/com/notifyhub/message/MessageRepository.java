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
	 * 選出並鎖定到期的訊息，須在同一個交易內接著呼叫 {@link #claim}。不可合併成單一 UPDATE：SQL Server 有時會在
	 * TOP 之前排序或暫存，把所有到期的訊息都鎖住，其他 worker 就領不到。
	 * attempt_count >= 0 看似多餘，但不可刪除：這個欄位不在索引內，會讓查詢連同主鍵列一起鎖定；少了它，
	 * 取消與領取同時發生時會死結。鎖定提示不可省略，status 也須維持常值，理由見 docs/database.md 的「發送佇列」。
	 */
	@Query(nativeQuery = true, value = """
			SELECT TOP (:limit) id
			FROM messages WITH (UPDLOCK, READPAST, ROWLOCK, INDEX(idx_messages_due))
			WHERE status IN ('PENDING', 'RETRY_WAIT') AND next_attempt_at <= :now AND attempt_count >= 0
			ORDER BY next_attempt_at, id
			""")
	List<Long> lockDue(int limit, Instant now);

	/**
	 * 領取已由 {@link #lockDue} 鎖定的訊息。FORCESEEK 不可省略，且須放在 CTE 內，理由與 {@link #leaseReceipts} 相同。
	 */
	@Query(nativeQuery = true, value = """
			WITH due AS (
			    SELECT * FROM messages WITH (FORCESEEK) WHERE id IN (:ids)
			)
			UPDATE due
			SET status = 'PROCESSING', attempt_count = attempt_count + 1,
			    claim_token = NEWID(), locked_until = :lockedUntil
			OUTPUT inserted.*
			""")
	List<Message> claim(Collection<Long> ids, Instant lockedUntil);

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
			    m.nextReceiptCheckAt = :nextReceiptCheckAt, m.lastErrorCode = NULL, m.nextAttemptAt = NULL,
			    m.claimToken = NULL, m.lockedUntil = NULL
			WHERE m.id = :id AND m.status = PROCESSING AND m.claimToken = :claimToken
			""")
	int markSent(long id, UUID claimToken, String provider, String providerMessageId, Instant now,
			Instant nextReceiptCheckAt);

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

	/**
	 * 選出並鎖定到了查詢時間的訊息，須在同一個交易內接著呼叫 {@link #leaseReceipts}。不可合併成單一 UPDATE：
	 * 它會修改正在掃描的索引鍵，使 SQL Server 先鎖住所有到期的訊息，其他程序就領不到。
	 * provider_message_id 不在索引內，會連同主鍵列一起以 READPAST 鎖定，因此不會與正在回寫的程序互相等待。
	 */
	@Query(nativeQuery = true, value = """
			SELECT TOP (:limit) id
			FROM messages WITH (UPDLOCK, READPAST, ROWLOCK, INDEX(idx_messages_receipt))
			WHERE status = 'SENT' AND next_receipt_check_at <= :now AND provider_message_id IS NOT NULL
			ORDER BY next_receipt_check_at
			""")
	List<Long> lockDueReceipts(int limit, Instant now);

	/**
	 * 以 next_receipt_check_at 作為領取期限，回傳資料庫實際存入的值。FORCESEEK 不可省略：資料表小時 SQL Server
	 * 可能改為掃描叢集索引，去等待其他交易鎖住的列而造成死結。它須放在 CTE 內，不能直接寫在 UPDATE 的目標資料表。
	 */
	@Query(nativeQuery = true, value = """
			WITH due AS (
			    SELECT * FROM messages WITH (FORCESEEK) WHERE id IN (:ids)
			)
			UPDATE due SET next_receipt_check_at = :leasedUntil
			OUTPUT inserted.*
			""")
	List<Message> leaseReceipts(Collection<Long> ids, Instant leasedUntil);

	/** status 為 DELIVERED 或 UNDELIVERED，寫入後不可再改變。 */
	@Modifying
	@Query("""
			UPDATE Message m
			SET m.status = :status, m.completedAt = :now, m.nextReceiptCheckAt = NULL
			WHERE m.id = :id AND m.status = SENT
			""")
	int completeReceipt(long id, MessageStatus status, Instant now);

	/** leasedUntil 須為 {@link #leaseReceipts} 回傳的值；nextCheckAt 為 null 代表停止查詢。 */
	@Modifying
	@Query("""
			UPDATE Message m
			SET m.nextReceiptCheckAt = :nextCheckAt
			WHERE m.id = :id AND m.status = SENT AND m.nextReceiptCheckAt = :leasedUntil
			""")
	int rescheduleReceipt(long id, Instant leasedUntil, Instant nextCheckAt);

}
