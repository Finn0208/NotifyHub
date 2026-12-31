package com.notifyhub.member;

import java.time.Instant;

import com.notifyhub.common.Role;

record MemberResponse(long id, String email, String name, Role role, MemberStatus status, Instant createdAt) {

	static MemberResponse from(Member member) {
		return new MemberResponse(member.getId(), member.getEmail(), member.getName(), member.getRole(),
				member.getStatus(), member.getCreatedAt());
	}

}
