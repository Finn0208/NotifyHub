package com.notifyhub.member;

import java.time.Instant;
import java.util.Collection;
import java.util.Optional;

import com.notifyhub.common.Role;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * 會員只能以條件式更新修改，回傳 0 代表條件不符。
 */
interface MemberRepository extends Repository<Member, Long> {

	Member saveAndFlush(Member member);

	/** 不分企業，只供驗證 token 與讀取自己的資料使用。 */
	Optional<Member> findById(long id);

	/** 不分企業，只供登入使用。email 須已正規化。 */
	Optional<Member> findByEmail(String email);

	/**
	 * 累計密碼錯誤的次數，第 5 次起鎖定到 lockUntil；鎖定期滿後從 1 重新計算。不可先讀再寫，否則同時嘗試時會少算。
	 * 自己開啟交易並提交，因此呼叫端之後拋出例外也不會復原。
	 * @return 0 代表仍在鎖定中
	 */
	@Transactional
	@Modifying
	@Query(nativeQuery = true, value = """
			UPDATE members
			SET failed_login_count = CASE WHEN locked_until IS NULL THEN failed_login_count + 1 ELSE 1 END,
			    locked_until = CASE WHEN locked_until IS NULL AND failed_login_count + 1 >= 5
			                        THEN :lockUntil END
			WHERE id = :id AND (locked_until IS NULL OR locked_until <= :now)
			""")
	int recordLoginFailure(long id, Instant now, Instant lockUntil);

	/** 密碼正確後呼叫，回傳 0 就不可簽發 token。 */
	@Transactional
	@Modifying
	@Query("""
			UPDATE Member m SET m.failedLoginCount = 0, m.lockedUntil = NULL
			WHERE m.id = :id AND m.status = ACTIVE AND m.tokenVersion = :tokenVersion
			AND (m.lockedUntil IS NULL OR m.lockedUntil <= :now)
			""")
	int recordLoginSuccess(long id, int tokenVersion, Instant now);

	Optional<Member> findByIdAndOrganizationId(long id, long organizationId);

	Page<Member> findByOrganizationIdAndStatusIn(long organizationId, Collection<MemberStatus> statuses,
			Pageable pageable);

	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE Member m SET m.name = :name, m.role = :role, m.updatedAt = :now
			WHERE m.id = :id AND m.organizationId = :organizationId
			""")
	int update(long id, long organizationId, String name, Role role, Instant now);

	/** 停用並使先前的 token 全部失效。 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE Member m SET m.status = DISABLED, m.tokenVersion = m.tokenVersion + 1, m.updatedAt = :now
			WHERE m.id = :id AND m.organizationId = :organizationId AND m.status = ACTIVE
			""")
	int disable(long id, long organizationId, Instant now);

	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE Member m SET m.status = ACTIVE, m.updatedAt = :now
			WHERE m.id = :id AND m.organizationId = :organizationId AND m.status = DISABLED
			""")
	int enable(long id, long organizationId, Instant now);

	/** 由 ADMIN 重設密碼，同時解除登入鎖定，並使先前的 token 全部失效。 */
	@Modifying(clearAutomatically = true)
	@Query("""
			UPDATE Member m
			SET m.passwordHash = :passwordHash, m.tokenVersion = m.tokenVersion + 1, m.failedLoginCount = 0,
			    m.lockedUntil = NULL, m.updatedAt = :now
			WHERE m.id = :id AND m.organizationId = :organizationId
			""")
	int resetPassword(long id, long organizationId, String passwordHash, Instant now);

	/**
	 * 修改自己的密碼，並使先前的 token 全部失效。tokenVersion 為比對目前密碼時讀到的值；
	 * 回傳 0 代表 ADMIN 已同時重設密碼或停用，不可覆蓋。
	 */
	@Transactional
	@Modifying
	@Query("""
			UPDATE Member m
			SET m.passwordHash = :passwordHash, m.tokenVersion = m.tokenVersion + 1, m.updatedAt = :now
			WHERE m.id = :id AND m.tokenVersion = :tokenVersion AND m.status = ACTIVE
			""")
	int changePassword(long id, int tokenVersion, String passwordHash, Instant now);

}
