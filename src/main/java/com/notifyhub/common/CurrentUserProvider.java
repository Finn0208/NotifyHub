package com.notifyhub.common;

/**
 * 取得目前使用者。企業 ID 只能由此取得，不可接受請求傳入的值。
 */
public interface CurrentUserProvider {

	CurrentUser currentUser();

}
