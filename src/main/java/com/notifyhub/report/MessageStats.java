package com.notifyhub.report;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 訊息統計，定義見 docs/requirements.md 的「報表」。
 *
 * @param created 所有狀態的訊息，包含尚未處理完的
 * @param accepted 供應商已接受：SENT、DELIVERED 與 UNDELIVERED
 * @param deliveryRate delivered ÷ accepted，四捨五入到 4 位小數；accepted 為 0 時為 null
 * @param points 已接受訊息的點數，等於這些訊息的 CAPTURE 總和
 */
record MessageStats(long created, long accepted, long delivered, long undelivered, long failed, long cancelled,
		BigDecimal deliveryRate, long points) {

	static final MessageStats EMPTY = of(0, 0, 0, 0, 0, 0, 0);

	private static final int RATE_SCALE = 4;

	static MessageStats of(long created, long accepted, long delivered, long undelivered, long failed, long cancelled,
			long points) {
		BigDecimal deliveryRate = accepted == 0 ? null
				: BigDecimal.valueOf(delivered).divide(BigDecimal.valueOf(accepted), RATE_SCALE, RoundingMode.HALF_UP);
		return new MessageStats(created, accepted, delivered, undelivered, failed, cancelled, deliveryRate, points);
	}

}
