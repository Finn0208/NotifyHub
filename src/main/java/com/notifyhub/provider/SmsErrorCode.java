package com.notifyhub.provider;

/**
 * 供應商錯誤，分類與處理方式見 docs/requirements.md 3.3。
 */
public enum SmsErrorCode {

	TIMEOUT(true),
	RATE_LIMITED(true),
	PROVIDER_UNAVAILABLE(true),
	INVALID_NUMBER(false),
	CONTENT_REJECTED(false),
	PROVIDER_AUTH_FAILED(false);

	private final boolean retryable;

	SmsErrorCode(boolean retryable) {
		this.retryable = retryable;
	}

	/** 暫時性錯誤，可以自動重試。 */
	public boolean isRetryable() {
		return retryable;
	}

}
