package com.notifyhub.report;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.notifyhub.common.CurrentUserProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ReportService {

	private static final List<String> DAILY_HEADERS = List.of("日期", "建立", "已接受", "已送達", "未送達", "失敗", "取消",
			"送達率", "扣點");

	private final ReportRepository reports;

	private final CurrentUserProvider currentUserProvider;

	ReportService(ReportRepository reports, CurrentUserProvider currentUserProvider) {
		this.reports = reports;
		this.currentUserProvider = currentUserProvider;
	}

	/** 區間內的每一天都有一筆，沒有訊息的日期補 0。 */
	@Transactional(readOnly = true)
	ReportResponse<DailyStats> daily(ReportPeriod period) {
		Map<LocalDate, DailyStats> found = reports.daily(organizationId(), period.start(), period.end())
			.stream()
			.collect(Collectors.toMap(DailyStats::date, Function.identity()));
		return ReportResponse.of(period, period.days()
			.stream()
			.map(day -> found.getOrDefault(day, new DailyStats(day, MessageStats.EMPTY)))
			.toList());
	}

	@Transactional(readOnly = true)
	ReportResponse<TemplateStats> byTemplate(ReportPeriod period) {
		return ReportResponse.of(period, reports.byTemplate(organizationId(), period.start(), period.end()));
	}

	/** 內容與 {@link #daily} 相同。 */
	@Transactional(readOnly = true)
	byte[] dailyCsv(ReportPeriod period) {
		CsvWriter csv = new CsvWriter();
		DAILY_HEADERS.forEach(csv::text);
		csv.endRow();
		for (DailyStats day : daily(period).items()) {
			MessageStats stats = day.stats();
			csv.value(day.date())
				.value(stats.created())
				.value(stats.accepted())
				.value(stats.delivered())
				.value(stats.undelivered())
				.value(stats.failed())
				.value(stats.cancelled())
				.value(stats.deliveryRate())
				.value(stats.points())
				.endRow();
		}
		return csv.toBytes();
	}

	private long organizationId() {
		return currentUserProvider.currentUser().organizationId();
	}

}
