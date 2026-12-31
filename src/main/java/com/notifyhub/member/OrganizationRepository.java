package com.notifyhub.member;

import java.util.Optional;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface OrganizationRepository extends Repository<Organization, Long> {

	Organization save(Organization organization);

	Optional<Organization> findById(long id);

	/**
	 * 鎖定到交易結束，讓同一企業的會員管理依序執行。UPDLOCK 不會擋住其他交易檢查企業的外鍵。
	 */
	@Query(nativeQuery = true, value = "SELECT id FROM organizations WITH (UPDLOCK, ROWLOCK) WHERE id = :id")
	Long lock(long id);

}
