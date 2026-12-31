package com.notifyhub.report;

import java.time.LocalDate;
import java.util.List;

record ReportResponse<T>(LocalDate from, LocalDate to, List<T> items) {

	static <T> ReportResponse<T> of(ReportPeriod period, List<T> items) {
		return new ReportResponse<>(period.from(), period.to(), items);
	}

}
