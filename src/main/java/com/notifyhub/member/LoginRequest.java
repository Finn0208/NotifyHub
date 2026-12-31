package com.notifyhub.member;

import jakarta.validation.constraints.NotBlank;

/**
 * 只檢查必填。格式或長度不符的 email 與密碼視為登入失敗，不另外說明原因。
 */
record LoginRequest(@NotBlank String email, @NotBlank String password) {

	LoginRequest {
		email = EmailAddress.normalize(email);
	}

	/** 避免密碼與 email 隨物件寫入日誌。 */
	@Override
	public String toString() {
		return "LoginRequest[***]";
	}

}
