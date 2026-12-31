package com.notifyhub.report;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 由資料庫彙總，每天或每個模板只回傳一列。這裡是跨功能只呼叫 Service 的唯讀例外：
 * 可以查詢 messages 與 templates，但不可寫入。
 */
@Repository
class ReportRepository {

	// segments 是 int，須先轉型再加總，否則 SUM 可能溢位
	private static final String STATS = """
			COUNT_BIG(*) AS created,
			COUNT_BIG(CASE WHEN m.status IN ('SENT', 'DELIVERED', 'UNDELIVERED') THEN 1 END) AS accepted,
			COUNT_BIG(CASE WHEN m.status = 'DELIVERED' THEN 1 END) AS delivered,
			COUNT_BIG(CASE WHEN m.status = 'UNDELIVERED' THEN 1 END) AS undelivered,
			COUNT_BIG(CASE WHEN m.status = 'FAILED' THEN 1 END) AS failed,
			COUNT_BIG(CASE WHEN m.status = 'CANCELLED' THEN 1 END) AS cancelled,
			SUM(CASE WHEN m.status IN ('SENT', 'DELIVERED', 'UNDELIVERED')
			         THEN CAST(m.segments AS bigint) ELSE 0 END) AS points
			""";

	private final JdbcTemplate jdbc;

	ReportRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** 只包含有訊息的日期，順序不固定。 */
	List<DailyStats> daily(long organizationId, Instant start, Instant end) {
		return jdbc.query("""
				SELECT CAST(SWITCHOFFSET(m.created_at, '+08:00') AS date) AS report_date, %s
				FROM messages m
				WHERE m.organization_id = ? AND m.created_at >= ? AND m.created_at < ?
				GROUP BY CAST(SWITCHOFFSET(m.created_at, '+08:00') AS date)
				""".formatted(STATS),
				(row, index) -> new DailyStats(row.getObject("report_date", LocalDate.class), stats(row)),
				organizationId, utc(start), utc(end));
	}

	/** 只包含有訊息的模板，建立數多的在前。 */
	List<TemplateStats> byTemplate(long organizationId, Instant start, Instant end) {
		return jdbc.query("""
				SELECT t.id AS template_id, t.name AS template_name, %s
				FROM messages m
				JOIN templates t ON t.id = m.template_id AND t.organization_id = m.organization_id
				WHERE m.organization_id = ? AND m.created_at >= ? AND m.created_at < ?
				GROUP BY t.id, t.name
				ORDER BY created DESC, t.id
				""".formatted(STATS),
				(row, index) -> new TemplateStats(row.getLong("template_id"), row.getString("template_name"),
						stats(row)),
				organizationId, utc(start), utc(end));
	}

	private static MessageStats stats(ResultSet row) throws SQLException {
		return MessageStats.of(row.getLong("created"), row.getLong("accepted"), row.getLong("delivered"),
				row.getLong("undelivered"), row.getLong("failed"), row.getLong("cancelled"), row.getLong("points"));
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

}
