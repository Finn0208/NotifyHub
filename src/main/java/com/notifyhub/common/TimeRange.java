package com.notifyhub.common;

import java.time.Instant;
import java.util.List;

/**
 * 列表端點的時間篩選，包含 from、不包含 to。
 */
public record TimeRange(Instant from, Instant to) {

	// 未指定時的範圍，也避免查詢值超出 datetimeoffset 的上限
	private static final Instant MIN_TIME = Instant.EPOCH;

	private static final Instant MAX_TIME = Instant.parse("9999-01-01T00:00:00Z");

	/**
	 * @param from 未指定為 null
	 * @param to 未指定為 null
	 * @throws ApiException from 晚於 to（{@link ErrorCode#VALIDATION_FAILED}）
	 */
	public static TimeRange of(Instant from, Instant to) {
		if (from != null && to != null && from.isAfter(to)) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, List.of(new ApiFieldError("from", "不可晚於 to")));
		}
		return new TimeRange(from == null ? MIN_TIME : clamp(from), to == null ? MAX_TIME : clamp(to));
	}

	private static Instant clamp(Instant time) {
		if (time.isBefore(MIN_TIME)) {
			return MIN_TIME;
		}
		return time.isAfter(MAX_TIME) ? MAX_TIME : time;
	}

}
