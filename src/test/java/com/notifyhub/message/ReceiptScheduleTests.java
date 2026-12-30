package com.notifyhub.message;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class ReceiptScheduleTests {

	private static final Instant SENT_AT = Instant.parse("2020-01-01T00:00:00Z");

	private static final Instant DEADLINE = SENT_AT.plus(Duration.ofHours(24));

	@Test
	void intervalsGrowUntilTheLastCheckAtTwentyFourHours() {
		List<Long> minutes = new ArrayList<>();
		for (Instant check = ReceiptSchedule.firstCheckAt(SENT_AT); check != null; check = ReceiptSchedule
			.nextCheckAt(SENT_AT, check)) {
			minutes.add(Duration.between(SENT_AT, check).toMinutes());
		}
		assertThat(minutes).containsExactly(1L, 2L, 4L, 8L, 16L, 32L, 64L, 128L, 256L, 496L, 736L, 976L, 1216L, 1440L);
	}

	@Test
	void checkingStopsExactlyAtTwentyFourHours() {
		assertThat(ReceiptSchedule.nextCheckAt(SENT_AT, DEADLINE.minusNanos(1))).isEqualTo(DEADLINE);
		assertThat(ReceiptSchedule.nextCheckAt(SENT_AT, DEADLINE)).isNull();
		assertThat(ReceiptSchedule.nextCheckAt(SENT_AT, DEADLINE.plusNanos(1))).isNull();
	}

	/** 多個程式實例的時鐘有誤差時，目前時間可能早於送出時間。 */
	@Test
	void clockBehindSentAtStillWaitsOneMinute() {
		Instant now = SENT_AT.minusSeconds(5);
		assertThat(ReceiptSchedule.nextCheckAt(SENT_AT, now)).isEqualTo(now.plusSeconds(60));
	}

}
