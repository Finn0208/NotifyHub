package com.notifyhub.member;

import com.notifyhub.common.Role;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record UpdateMemberRequest(@NotBlank @Size(max = 100) String name, @NotNull Role role) {

	UpdateMemberRequest {
		name = name == null ? null : name.strip();
	}

}
