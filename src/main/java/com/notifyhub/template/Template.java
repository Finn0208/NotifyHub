package com.notifyhub.template;

import java.time.Instant;

import com.notifyhub.common.ApiException;
import com.notifyhub.common.ErrorCode;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "templates")
class Template {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private long organizationId;

	private String name;

	private String content;

	@Enumerated(EnumType.STRING)
	private TemplateStatus status;

	@Version
	private long version;

	private long createdBy;

	private Instant createdAt;

	private Instant updatedAt;

	protected Template() {
	}

	Template(long organizationId, String name, String content, long createdBy, Instant now) {
		this.organizationId = organizationId;
		this.name = name;
		this.content = content;
		this.status = TemplateStatus.DRAFT;
		this.createdBy = createdBy;
		this.createdAt = now;
		this.updatedAt = now;
	}

	void update(String name, String content, Instant now) {
		requireState(status != TemplateStatus.ARCHIVED);
		this.name = name;
		this.content = content;
		this.updatedAt = now;
	}

	void activate(Instant now) {
		requireState(status == TemplateStatus.DRAFT);
		this.status = TemplateStatus.ACTIVE;
		this.updatedAt = now;
	}

	void archive(Instant now) {
		requireState(status != TemplateStatus.ARCHIVED);
		this.status = TemplateStatus.ARCHIVED;
		this.updatedAt = now;
	}

	private static void requireState(boolean allowed) {
		if (!allowed) {
			throw new ApiException(ErrorCode.INVALID_STATE);
		}
	}

	Long getId() {
		return id;
	}

	String getName() {
		return name;
	}

	String getContent() {
		return content;
	}

	TemplateStatus getStatus() {
		return status;
	}

	long getVersion() {
		return version;
	}

	Instant getCreatedAt() {
		return createdAt;
	}

	Instant getUpdatedAt() {
		return updatedAt;
	}

}
