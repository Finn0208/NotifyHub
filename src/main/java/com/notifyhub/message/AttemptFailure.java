package com.notifyhub.message;

/**
 * 一次失敗的嘗試。
 *
 * @param errorMessage 補充說明，沒有則為 null。會存入資料庫，不可含有完整號碼、簡訊內容或例外的原始訊息
 */
public record AttemptFailure(boolean retryable, String errorCode, String errorMessage) {
}
