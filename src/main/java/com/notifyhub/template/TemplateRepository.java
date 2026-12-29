package com.notifyhub.template;

import java.util.Collection;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/**
 * 只提供帶企業 ID 的查詢，避免誤用 findById 讀到其他企業的模板。
 */
interface TemplateRepository extends Repository<Template, Long> {

	Template saveAndFlush(Template template);

	Optional<Template> findByIdAndOrganizationId(long id, long organizationId);

	/** namePattern 是以 ! 跳脫的 LIKE 樣式。 */
	@Query("""
			SELECT t FROM Template t
			WHERE t.organizationId = :organizationId AND t.status IN :statuses
			AND t.name LIKE :namePattern ESCAPE '!'
			""")
	Page<Template> search(long organizationId, Collection<TemplateStatus> statuses, String namePattern,
			Pageable pageable);

}
