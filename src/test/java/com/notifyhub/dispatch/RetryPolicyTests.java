package com.notifyhub.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RetryPolicyTests {

	@ParameterizedTest
	@CsvSource({ "1, 24, 30, 36", "2, 96, 120, 144", "3, 480, 600, 720" })
	void delayIsWithinTwentyPercent(int attempt, long lowest, long middle, long highest) {
		assertThat(new RetryPolicy(() -> 0).delayAfter(attempt)).isEqualTo(Duration.ofSeconds(lowest));
		assertThat(new RetryPolicy(() -> 0.5).delayAfter(attempt)).isEqualTo(Duration.ofSeconds(middle));
		assertThat(new RetryPolicy(() -> Math.nextDown(1.0)).delayAfter(attempt))
			.isEqualTo(Duration.ofSeconds(highest));
	}

	@Test
	void lastAttemptHasNoDelay() {
		assertThatIllegalArgumentException().isThrownBy(() -> new RetryPolicy().delayAfter(4));
	}

}
