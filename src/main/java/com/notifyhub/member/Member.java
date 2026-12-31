package com.notifyhub.member;

import java.time.Instant;

import com.notifyhub.common.Role;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 建立後只能以 {@link MemberRepository} 的條件式更新修改，因此沒有 setter。
 */
@Entity
@Table(name = "members")
class Member {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private long organizationId;

	private String email;

	private String name;

	private String passwordHash;

	@Enumerated(EnumType.STRING)
	private Role role;

	@Enumerated(EnumType.STRING)
	private MemberStatus status;

	private int tokenVersion;

	private int failedLoginCount;

	private Instant lockedUntil;

	private Instant createdAt;

	private Instant updatedAt;

	protected Member() {
	}

	/** @param email 須已正規化，見 {@link EmailAddress} */
	Member(long organizationId, String email, String name, String passwordHash, Role role, Instant now) {
		this.organizationId = organizationId;
		this.email = email;
		this.name = name;
		this.passwordHash = passwordHash;
		this.role = role;
		this.status = MemberStatus.ACTIVE;
		this.createdAt = now;
		this.updatedAt = now;
	}

	Long getId() {
		return id;
	}

	long getOrganizationId() {
		return organizationId;
	}

	String getEmail() {
		return email;
	}

	String getName() {
		return name;
	}

	String getPasswordHash() {
		return passwordHash;
	}

	Role getRole() {
		return role;
	}

	MemberStatus getStatus() {
		return status;
	}

	int getTokenVersion() {
		return tokenVersion;
	}

	Instant getCreatedAt() {
		return createdAt;
	}

}
