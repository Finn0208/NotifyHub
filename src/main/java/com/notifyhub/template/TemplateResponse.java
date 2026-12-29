package com.notifyhub.template;

import java.time.Instant;
import java.util.List;

record TemplateResponse(long id, String name, String content, List<String> variables, TemplateStatus status,
		long version, Instant createdAt, Instant updatedAt) {

	static TemplateResponse from(Template template) {
		return new TemplateResponse(template.getId(), template.getName(), template.getContent(),
				new TemplateContent(template.getContent()).variables(), template.getStatus(), template.getVersion(),
				template.getCreatedAt(), template.getUpdatedAt());
	}

}
