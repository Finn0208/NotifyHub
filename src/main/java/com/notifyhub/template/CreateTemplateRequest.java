package com.notifyhub.template;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record CreateTemplateRequest(@NotBlank @Size(max = 100) String name, @NotBlank @Size(max = 1000) String content) {

	CreateTemplateRequest {
		name = name == null ? null : name.strip();
	}

}
