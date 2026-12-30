package com.notifyhub.provider;

public sealed interface SendResult {

	record Accepted(String provider, String providerMessageId) implements SendResult {
	}

	record Rejected(SmsErrorCode errorCode) implements SendResult {
	}

}
