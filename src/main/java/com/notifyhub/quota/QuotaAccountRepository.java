package com.notifyhub.quota;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * 餘額只能以單一 UPDATE 修改，回傳 0 代表條件不符，不可再寫明細。
 */
interface QuotaAccountRepository extends Repository<QuotaAccount, Long> {

	Optional<QuotaAccount> findByOrganizationId(long organizationId);

	/** 帳戶不存在時建立，並鎖定到交易結束，讓同一企業的加值依序執行。 */
	@Modifying
	@Query(nativeQuery = true, value = """
			INSERT INTO quota_accounts (organization_id)
			SELECT :organizationId
			WHERE NOT EXISTS (
			    SELECT 1 FROM quota_accounts WITH (UPDLOCK, HOLDLOCK) WHERE organization_id = :organizationId
			)
			""")
	int createIfAbsentAndLock(long organizationId);

	@Modifying
	@Query("""
			UPDATE QuotaAccount a SET a.available = a.available + :points, a.updatedAt = :now
			WHERE a.organizationId = :organizationId
			""")
	int topUp(long organizationId, long points, Instant now);

	@Modifying
	@Query("""
			UPDATE QuotaAccount a
			SET a.available = a.available - :points, a.reserved = a.reserved + :points, a.updatedAt = :now
			WHERE a.organizationId = :organizationId AND a.available >= :points
			""")
	int reserve(long organizationId, long points, Instant now);

	@Modifying
	@Query("""
			UPDATE QuotaAccount a SET a.reserved = a.reserved - :points, a.updatedAt = :now
			WHERE a.organizationId = :organizationId AND a.reserved >= :points
			""")
	int capture(long organizationId, long points, Instant now);

	@Modifying
	@Query("""
			UPDATE QuotaAccount a
			SET a.available = a.available + :points, a.reserved = a.reserved - :points, a.updatedAt = :now
			WHERE a.organizationId = :organizationId AND a.reserved >= :points
			""")
	int release(long organizationId, long points, Instant now);

}
