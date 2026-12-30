package com.notifyhub.message;

/**
 * 狀態流程見 docs/requirements.md 3.3。
 */
enum MessageStatus {
	PENDING, PROCESSING, RETRY_WAIT, SENT, DELIVERED, UNDELIVERED, FAILED, CANCELLED
}
