package com.notifyhub.member;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record RegisterRequest(@NotBlank @Size(max = 100) String organizationName,
		@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 100) String name,
		@ValidPassword String password) {

	RegisterRequest {
		organizationName = organizationName == null ? null : organizationName.strip();
		email = EmailAddress.normalize(email);
		name = name == null ? null : name.strip();
	}

	/** 避免密碼與 email 隨物件寫入日誌。 */
	@Override
	public String toString() {
		return "RegisterRequest[***]";
	}

}
