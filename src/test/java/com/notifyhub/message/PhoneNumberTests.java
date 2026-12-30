package com.notifyhub.message;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PhoneNumberTests {

	@ParameterizedTest
	@ValueSource(strings = { "0900005678", "+886900005678" })
	void normalizesTaiwanMobile(String input) {
		assertThat(PhoneNumber.normalize(input)).contains("+886900005678");
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "0212345678", "090000567", "09000056789", "886900005678", "+8860900005678",
			"0900-005-678", " 0900005678", "０９００００５６７８", "+819000005678" })
	void rejectsOtherFormats(String input) {
		assertThat(PhoneNumber.normalize(input)).isEmpty();
	}

	@Test
	void masksMiddleDigits() {
		assertThat(PhoneNumber.mask("+886900005678")).isEqualTo("+8869****5678");
	}

}
