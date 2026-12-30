package com.notifyhub.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MockSmsProviderTests {

	private final MockSmsProvider provider = new MockSmsProvider();

	@ParameterizedTest
	@CsvSource({ "0001, 1, INVALID_NUMBER", "0002, 1, TIMEOUT", "0002, 4, TIMEOUT", "0003, 1, PROVIDER_UNAVAILABLE",
			"0003, 2, PROVIDER_UNAVAILABLE" })
	void rejectsByLastFourDigits(String suffix, int attempt, SmsErrorCode expected) {
		assertThat(send(suffix, attempt)).isEqualTo(new SendResult.Rejected(expected));
	}

	@ParameterizedTest
	@CsvSource({ "5678, 1, mock-D-9001, DELIVERED", "0003, 3, mock-D-9001, DELIVERED",
			"0004, 1, mock-U-9001, UNDELIVERED" })
	void acceptsAndReportsDelivery(String suffix, int attempt, String providerMessageId, DeliveryStatus delivery) {
		assertThat(send(suffix, attempt)).isEqualTo(new SendResult.Accepted("mock", providerMessageId));
		assertThat(provider.queryStatus(providerMessageId)).isEqualTo(delivery);
	}

	@Test
	void rejectsUnknownProviderMessageId() {
		assertThatIllegalArgumentException().isThrownBy(() -> provider.queryStatus("other-1"));
	}

	private SendResult send(String suffix, int attempt) {
		return provider.send(new SmsRequest(9001, "+88690000" + suffix, "內容", attempt));
	}

}
