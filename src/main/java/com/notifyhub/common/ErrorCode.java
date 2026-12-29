package com.notifyhub.common;

import org.springframework.http.HttpStatus;

/**
 * API 錯誤代碼，清單見 docs/api.md。各功能的代碼在實作該功能時加入。
 */
public enum ErrorCode {

	VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "請求資料有誤"),
	NOT_FOUND(HttpStatus.NOT_FOUND, "找不到資源"),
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
