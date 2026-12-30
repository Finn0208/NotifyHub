package com.notifyhub.common;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * 將所有錯誤統一成 RFC 9457 Problem Details，並加上 code。
 */
@RestControllerAdvice
class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	@ExceptionHandler
	ProblemDetail handleApiException(ApiException ex) {
		ProblemDetail problem = problem(ex.code());
		if (!ex.errors().isEmpty()) {
			problem.setProperty("errors", ex.errors());
		}
		return problem;
	}

	@ExceptionHandler
	ProblemDetail handleUnexpected(Exception ex) {
		log.error("Unhandled exception", LogSafeException.of(ex));
		return problem(ErrorCode.INTERNAL_ERROR);
	}

	@Override
	protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		List<ApiFieldError> errors = ex.getBindingResult().getAllErrors().stream()
			.map(error -> new ApiFieldError(
					error instanceof FieldError fieldError ? fieldError.getField() : error.getObjectName(),
					error.getDefaultMessage()))
			.toList();
		return handleExceptionInternal(ex, validationProblem(errors), headers, status, request);
	}

	@Override
	protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		if (status.is5xxServerError()) {
			// 回傳值驗證失敗屬於程式錯誤，不是使用者輸入有誤
			return super.handleHandlerMethodValidationException(ex, headers, status, request);
		}
		List<ApiFieldError> errors = ex.getParameterValidationResults().stream()
			.flatMap(result -> result.getResolvableErrors().stream()
				.map(error -> new ApiFieldError(
						error instanceof FieldError fieldError ? fieldError.getField()
								: result.getMethodParameter().getParameterName(),
						error.getDefaultMessage())))
			.toList();
		return handleExceptionInternal(ex, validationProblem(errors), headers, status, request);
	}

	/** Spring MVC 內建例外都會經過這裡，補上 code。 */
	@Override
	protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
			HttpStatusCode status, WebRequest request) {
		if (status.is5xxServerError()) {
			log.error("Request handling failed", LogSafeException.of(ex));
		}
		ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, status, request);
		if (response != null && response.getBody() instanceof ProblemDetail problem) {
			addCode(problem, status);
		}
		return response;
	}

	private static void addCode(ProblemDetail problem, HttpStatusCode status) {
		ErrorCode code = switch (status.value()) {
			case 400 -> ErrorCode.VALIDATION_FAILED;
			case 404 -> ErrorCode.NOT_FOUND;
			case 500 -> ErrorCode.INTERNAL_ERROR;
			default -> null;
		};
		if (code != null) {
			problem.setTitle(code.title());
			problem.setProperty("code", code.name());
			return;
		}
		// 405、415 等由框架產生的錯誤，直接使用 HTTP 狀態名稱
		HttpStatus known = HttpStatus.resolve(status.value());
		problem.setProperty("code", known != null ? known.name() : "HTTP_" + status.value());
	}

	private static ProblemDetail validationProblem(List<ApiFieldError> errors) {
		ProblemDetail problem = problem(ErrorCode.VALIDATION_FAILED);
		problem.setProperty("errors", errors);
		return problem;
	}

	private static ProblemDetail problem(ErrorCode code) {
		ProblemDetail problem = ProblemDetail.forStatus(code.status());
		problem.setTitle(code.title());
		problem.setProperty("code", code.name());
		return problem;
	}

}
