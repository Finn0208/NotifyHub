package com.notifyhub.common;

import java.util.List;

/**
 * 可預期的業務錯誤，由 {@link GlobalExceptionHandler} 轉成 Problem Details。
 */
public class ApiException extends RuntimeException {

	private final ErrorCode code;

	private final transient List<ApiFieldError> errors;

	public ApiException(ErrorCode code) {
		this(code, List.of());
	}

	public ApiException(ErrorCode code, List<ApiFieldError> errors) {
		super(code.name());
		this.code = code;
		this.errors = List.copyOf(errors);
	}

	public ErrorCode code() {
		return code;
	}

	public List<ApiFieldError> errors() {
		return errors;
	}

}
