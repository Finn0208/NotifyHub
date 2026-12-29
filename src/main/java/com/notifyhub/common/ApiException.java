package com.notifyhub.common;

/**
 * 可預期的業務錯誤，由 {@link GlobalExceptionHandler} 轉成 Problem Details。
 */
public class ApiException extends RuntimeException {

	private final ErrorCode code;

	public ApiException(ErrorCode code) {
		super(code.name());
		this.code = code;
	}

	public ErrorCode code() {
		return code;
	}

}
