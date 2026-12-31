package com.notifyhub.report;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.notifyhub.common.ApiException;
import com.notifyhub.common.ApiFieldError;
import com.notifyhub.common.ErrorCode;

/**
 * 報表的查詢區間，為台北時區的日期，兩端都包含。
 */
record ReportPeriod(LocalDate from, LocalDate to) {

	static final int MAX_DAYS = 92;

	// 與 ReportRepository 的 SWITCHOFFSET 一致；台灣自 1980 年起沒有日光節約時間
	private static final ZoneOffset TAIPEI = ZoneOffset.ofHours(8);

	// 避免換算後的時間超出 datetimeoffset 的上限
	private static final int MIN_YEAR = 1970;

	private static final int MAX_YEAR = 9998;

	/** @throws ApiException 日期不合理、順序顛倒或超過 {@link #MAX_DAYS} 天（{@link ErrorCode#VALIDATION_FAILED}） */
	static ReportPeriod of(LocalDate from, LocalDate to) {
		requireValidYear("from", from);
		requireValidYear("to", to);
		if (from.isAfter(to)) {
			throw invalid("from", "不可晚於 to");
		}
		if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) {
			throw invalid("to", "查詢區間最長 " + MAX_DAYS + " 天");
		}
		return new ReportPeriod(from, to);
	}

	/** 包含。 */
	Instant start() {
		return from.atStartOfDay().toInstant(TAIPEI);
	}

	/** 不包含。 */
	Instant end() {
		return to.plusDays(1).atStartOfDay().toInstant(TAIPEI);
	}

	/** 由舊到新的每一天。 */
	List<LocalDate> days() {
		return from.datesUntil(to.plusDays(1)).toList();
	}

	private static void requireValidYear(String field, LocalDate date) {
		if (date.getYear() < MIN_YEAR || date.getYear() > MAX_YEAR) {
			throw invalid(field, "年份須在 " + MIN_YEAR + " 至 " + MAX_YEAR + " 之間");
		}
	}

	private static ApiException invalid(String field, String message) {
		return new ApiException(ErrorCode.VALIDATION_FAILED, List.of(new ApiFieldError(field, message)));
	}

}
