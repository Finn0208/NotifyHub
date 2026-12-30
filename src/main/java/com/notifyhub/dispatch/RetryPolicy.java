package com.notifyhub.dispatch;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;

import org.springframework.stereotype.Component;

/**
 * 重試間隔為 30 秒、2 分鐘、10 分鐘，各加減 20% 隨機值，避免同時湧入。
 */
@Component
class RetryPolicy {

	private static final double JITTER = 0.2;

	private final DoubleSupplier random;

	RetryPolicy() {
		this(() -> ThreadLocalRandom.current().nextDouble());
	}

	/** @param random 產生 0（含）到 1（不含）的值 */
	RetryPolicy(DoubleSupplier random) {
		this.random = random;
	}

	/** @param attemptInRound 剛失敗的是本輪第幾次，從 1 開始；最後一次不會再重試，不可傳入 */
	Duration delayAfter(int attemptInRound) {
		Duration base = switch (attemptInRound) {
			case 1 -> Duration.ofSeconds(30);
			case 2 -> Duration.ofMinutes(2);
			case 3 -> Duration.ofMinutes(10);
			default -> throw new IllegalArgumentException("No retry after attempt " + attemptInRound);
		};
		double factor = 1 - JITTER + 2 * JITTER * random.getAsDouble();
		return Duration.ofMillis(Math.round(base.toMillis() * factor));
	}

}
