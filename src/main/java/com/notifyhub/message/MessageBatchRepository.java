package com.notifyhub.message;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface MessageBatchRepository extends Repository<MessageBatch, Long> {

	MessageBatch saveAndFlush(MessageBatch batch);

	Optional<MessageBatch> findByIdAndOrganizationId(long id, long organizationId);

	Optional<MessageBatch> findByOrganizationIdAndIdempotencyKey(long organizationId, String idempotencyKey);

	Page<MessageBatch> findByOrganizationId(long organizationId, Pageable pageable);

	/** 保留第一次取消的時間。每次都會鎖定批次到交易結束，讓同時取消的請求依序執行。 */
	@Modifying
	@Query("""
			UPDATE MessageBatch b SET b.cancelledAt = COALESCE(b.cancelledAt, :now)
			WHERE b.id = :id AND b.organizationId = :organizationId
			""")
	int markCancelledAndLock(long id, long organizationId, Instant now);

}
