package com.notifyhub.quota;

import java.time.Instant;
import java.util.Collection;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * 明細只增不改，因此不提供修改與刪除。
 */
interface QuotaTransactionRepository extends Repository<QuotaTransaction, Long> {

	QuotaTransaction save(QuotaTransaction transaction);

	Optional<QuotaTransaction> findByOrganizationIdAndIdempotencyKey(long organizationId, String idempotencyKey);

	@Query("""
			SELECT t FROM QuotaTransaction t
			WHERE t.organizationId = :organizationId AND t.type IN :types
			AND t.createdAt >= :from AND t.createdAt < :to
			""")
	Page<QuotaTransaction> search(long organizationId, Collection<QuotaTransactionType> types, Instant from,
			Instant to, Pageable pageable);

}
