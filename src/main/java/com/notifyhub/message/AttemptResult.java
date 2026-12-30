package com.notifyhub.message;

/**
 * 單次嘗試的結果。ABANDONED 代表領取逾時被回收，供應商是否收到不明。
 */
enum AttemptResult {
	STARTED, ACCEPTED, RETRYABLE_ERROR, PERMANENT_ERROR, ABANDONED
}
