package com.notifyhub.common;

/**
 * 錯誤回應中 errors 的單一項目。
 */
public record ApiFieldError(String field, String message) {
}
