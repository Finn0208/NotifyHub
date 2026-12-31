package com.notifyhub.member;

import java.time.Instant;

import com.notifyhub.common.Role;

record MeResponse(long id, String email, String name, Role role, MemberStatus status, Instant createdAt,
		String organizationName) {

	static MeResponse from(Member member, Organization organization) {
		return new MeResponse(member.getId(), member.getEmail(), member.getName(), member.getRole(),
				member.getStatus(), member.getCreatedAt(), organization.getName());
	}

}
