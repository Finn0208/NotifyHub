package com.notifyhub.member;

import org.springframework.data.repository.Repository;

interface MemberRepository extends Repository<Member, Long> {

	Member saveAndFlush(Member member);

}
