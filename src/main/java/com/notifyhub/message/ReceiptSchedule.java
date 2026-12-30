package com.notifyhub.message;

import java.time.Duration;
import java.time.Instant;

/**
 * 送達結果的查詢時間。間隔等於距離送出的時間，因此逐次加倍，不需記錄查詢次數；最短 1 分鐘、最長 4 小時。
 */
final class ReceiptSchedule {

	private static final Duration MIN_DELAY = Duration.ofMinutes(1);

	private static final Duration MAX_DELAY = Duration.ofHours(4);

	private static final Duration PERIOD = Duration.ofHours(24);

	private ReceiptSchedule() {
	}

	static Instant firstCheckAt(Instant sentAt) {
		return sentAt.plus(MIN_DELAY);
	}

	/**
	 * 查詢後仍無結果時的下次查詢時間。最後一次排在剛好滿 24 小時，滿 24 小時後不再查詢。
	 * @return null 代表停止查詢
	 */
	static Instant nextCheckAt(Instant sentAt, Instant now) {
		Instant deadline = sentAt.plus(PERIOD);
		if (!now.isBefore(deadline)) {
			return null;
		}
		Duration delay = Duration.between(sentAt, now);
		if (delay.compareTo(MIN_DELAY) < 0) {
			delay = MIN_DELAY;
		}
		else if (delay.compareTo(MAX_DELAY) > 0) {
			delay = MAX_DELAY;
		}
		Instant next = now.plus(delay);
		return next.isBefore(deadline) ? next : deadline;
	}

}
