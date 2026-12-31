package com.notifyhub.member;

import com.notifyhub.common.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record CreateMemberRequest(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 100) String name,
		@NotNull Role role, @ValidPassword String password) {

	CreateMemberRequest {
		email = EmailAddress.normalize(email);
		name = name == null ? null : name.strip();
	}

	/** 避免密碼與 email 隨物件寫入日誌。 */
	@Override
	public String toString() {
		return "CreateMemberRequest[***]";
	}

}
