package com.notifyhub.member;

import jakarta.validation.constraints.NotBlank;

record ChangePasswordRequest(@NotBlank String currentPassword, @ValidPassword String newPassword) {

	/** 避免密碼隨物件寫入日誌。 */
	@Override
	public String toString() {
		return "ChangePasswordRequest[***]";
	}

}
