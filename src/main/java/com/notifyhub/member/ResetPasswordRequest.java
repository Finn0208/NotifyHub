package com.notifyhub.member;

record ResetPasswordRequest(@ValidPassword String newPassword) {

	/** 避免密碼隨物件寫入日誌。 */
	@Override
	public String toString() {
		return "ResetPasswordRequest[***]";
	}

}
