package com.notifyhub.provider;

/**
 * 簡訊供應商。只有 mock 實作，不可串接真實電信商。
 */
public interface SmsProvider {

	/**
	 * 送出一則簡訊，呼叫端不可持有資料庫交易。實作須在 5 秒內回傳，逾時回
	 * {@link SmsErrorCode#TIMEOUT}，否則整批可能超過領取的鎖定時間。
	 */
	SendResult send(SmsRequest request);

	/**
	 * 查詢已接受簡訊的送達結果，呼叫端不可持有資料庫交易。實作須在 5 秒內回傳或拋出例外，否則整批可能超過領取的期限。
	 */
	DeliveryStatus queryStatus(String providerMessageId);

}
