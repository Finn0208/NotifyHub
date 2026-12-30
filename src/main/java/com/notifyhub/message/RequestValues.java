package com.notifyhub.message;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

import com.notifyhub.common.ApiException;
import com.notifyhub.common.ApiFieldError;
import com.notifyhub.common.ErrorCode;

/**
 * 單筆與批次請求共用的欄位處理。
 */
final class RequestValues {

	private static final Duration MAX_SCHEDULE = Duration.ofDays(90);

	private RequestValues() {
	}

	/** 值為 null 的變數等同未提供；排序後才能得到固定的雜湊。 */
	static SortedMap<String, String> variables(Map<String, String> variables) {
		TreeMap<String, String> sorted = new TreeMap<>();
		if (variables != null) {
			variables.forEach((name, value) -> {
				if (value != null) {
					sorted.put(name, value);
				}
			});
		}
		return sorted;
	}

	/** 與資料庫的精確度一致。 */
	static Instant scheduledAt(Instant scheduledAt) {
		return scheduledAt == null ? null : scheduledAt.truncatedTo(ChronoUnit.MICROS);
	}

	/** 須在確認不是重送之後才檢查，預約時間過後重送才能取得原結果。 */
	static void requireValidSchedule(Instant scheduledAt, Instant now) {
		if (scheduledAt != null && (!scheduledAt.isAfter(now) || scheduledAt.isAfter(now.plus(MAX_SCHEDULE)))) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED,
					List.of(new ApiFieldError("scheduledAt", "須在未來，且不超過 90 天")));
		}
	}

}
