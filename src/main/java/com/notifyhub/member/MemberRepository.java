package com.notifyhub.member;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * 會員只能以條件式更新修改，回傳 0 代表條件不符。
 */
interface MemberRepository extends Repository<Member, Long> {

	Member saveAndFlush(Member member);

	/** 不分企業，只供驗證 token 使用。 */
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

}
