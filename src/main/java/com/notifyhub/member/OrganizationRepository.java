package com.notifyhub.member;

import org.springframework.data.repository.Repository;

interface OrganizationRepository extends Repository<Organization, Long> {

	Organization save(Organization organization);

}
