package com.notifyhub.member;

/** @param expiresIn token 的有效秒數 */
record LoginResponse(String accessToken, String tokenType, long expiresIn) {

	/** 避免 token 隨物件寫入日誌。 */
	@Override
	public String toString() {
		return "LoginResponse[***]";
	}

}
