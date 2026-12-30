package com.notifyhub.provider;

/**
 * 供應商錯誤，分類與處理方式見 docs/requirements.md 3.3。
 */
public enum SmsErrorCode {
	TIMEOUT, RATE_LIMITED, PROVIDER_UNAVAILABLE, INVALID_NUMBER, CONTENT_REJECTED, PROVIDER_AUTH_FAILED
}
