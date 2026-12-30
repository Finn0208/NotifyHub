package com.notifyhub.message;

import java.time.Instant;

/**
 * 背景程序領取、待查詢送達結果的訊息。
 *
 * @param leasedUntil 領取的期限，也用來確認改排時仍持有這次領取。必須是資料庫回傳的值：欄位只到微秒，
 * 以 Clock 算出的值存入後會被四捨五入而比對不到
 */
public record ClaimedReceipt(long id, String providerMessageId, Instant sentAt, Instant leasedUntil) {

	static ClaimedReceipt from(Message message) {
		return new ClaimedReceipt(message.getId(), message.getProviderMessageId(), message.getSentAt(),
				message.getNextReceiptCheckAt());
	}

}
