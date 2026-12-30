package com.notifyhub.provider;

import org.springframework.stereotype.Component;

/**
 * 依號碼末四碼決定結果，對照表見 docs/plan.md 階段 4。不保存狀態：送達結果寫在
 * provider_message_id 內，因此重送會得到相同 ID，重啟後也能查詢。
 */
@Component
class MockSmsProvider implements SmsProvider {

	private static final String NAME = "mock";

	private static final String DELIVERED_PREFIX = NAME + "-D-";

	private static final String UNDELIVERED_PREFIX = NAME + "-U-";

	@Override
	public SendResult send(SmsRequest request) {
		String phone = request.phone();
		return switch (phone.substring(phone.length() - 4)) {
			case "0001" -> new SendResult.Rejected(SmsErrorCode.INVALID_NUMBER);
			case "0002" -> new SendResult.Rejected(SmsErrorCode.TIMEOUT);
			case "0003" -> request.attemptInRound() < 3 ? new SendResult.Rejected(SmsErrorCode.PROVIDER_UNAVAILABLE)
					: accepted(DELIVERED_PREFIX, request);
			case "0004" -> accepted(UNDELIVERED_PREFIX, request);
			default -> accepted(DELIVERED_PREFIX, request);
		};
	}

	@Override
	public DeliveryStatus queryStatus(String providerMessageId) {
		if (providerMessageId.startsWith(DELIVERED_PREFIX)) {
			return DeliveryStatus.DELIVERED;
		}
		if (providerMessageId.startsWith(UNDELIVERED_PREFIX)) {
			return DeliveryStatus.UNDELIVERED;
		}
		throw new IllegalArgumentException("Unknown provider message id: " + providerMessageId);
	}

	private static SendResult accepted(String prefix, SmsRequest request) {
		return new SendResult.Accepted(NAME, prefix + request.messageId());
	}

}
