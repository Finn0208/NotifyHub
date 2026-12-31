package com.notifyhub.common;

import org.springframework.http.HttpStatus;

/**
 * API 錯誤代碼，清單見 docs/api.md。各功能的代碼在實作該功能時加入。
 */
public enum ErrorCode {

	VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "請求資料有誤"),
	UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "未登入或登入已失效"),
	INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "email 或密碼錯誤"),
	FORBIDDEN(HttpStatus.FORBIDDEN, "權限不足"),
	NOT_FOUND(HttpStatus.NOT_FOUND, "找不到資源"),
	INVALID_STATE(HttpStatus.CONFLICT, "目前狀態不允許此操作"),
	VERSION_CONFLICT(HttpStatus.CONFLICT, "資料已被他人修改"),
	DUPLICATE_NAME(HttpStatus.CONFLICT, "名稱重複"),
	DUPLICATE_EMAIL(HttpStatus.CONFLICT, "email 已被使用"),
	IDEMPOTENCY_CONFLICT(HttpStatus.CONFLICT, "相同的 Idempotency-Key 已用於不同內容"),
	INSUFFICIENT_QUOTA(HttpStatus.UNPROCESSABLE_CONTENT, "額度不足"),
	INVALID_RECIPIENTS(HttpStatus.UNPROCESSABLE_CONTENT, "收件人資料有誤"),
	MESSAGE_TOO_LONG(HttpStatus.UNPROCESSABLE_CONTENT, "簡訊內容過長"),
	INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "系統發生錯誤");

	private final HttpStatus status;

	private final String title;

	ErrorCode(HttpStatus status, String title) {
		this.status = status;
		this.title = title;
	}

	public HttpStatus status() {
		return status;
	}

	public String title() {
		return title;
	}

}
