package com.notifyhub.provider;

/**
 * @param messageId 供應商用來去重的識別碼，重試時不變
 * @param attemptInRound 本輪第幾次嘗試，從 1 開始
 */
public record SmsRequest(long messageId, String phone, String content, int attemptInRound) {

	/** 避免號碼與內容經由日誌外洩。 */
	@Override
	public String toString() {
		return "SmsRequest[messageId=" + messageId + ", attemptInRound=" + attemptInRound + "]";
	}

}
