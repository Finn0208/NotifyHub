package com.notifyhub.quota;

import java.time.Instant;

record QuotaTransactionResponse(long id, QuotaTransactionType type, long points, Long messageId, String note,
		Instant createdAt) {

	static QuotaTransactionResponse from(QuotaTransaction transaction) {
		return new QuotaTransactionResponse(transaction.getId(), transaction.getType(), transaction.getPoints(),
				transaction.getMessageId(), transaction.getNote(), transaction.getCreatedAt());
	}

}
