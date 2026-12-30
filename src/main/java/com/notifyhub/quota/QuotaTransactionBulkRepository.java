package com.notifyhub.quota;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 整批新增明細。主鍵為 IDENTITY 時 Hibernate 只能逐筆往返資料庫，因此改用 JDBC batch。
 */
@Repository
class QuotaTransactionBulkRepository {

	private static final int CHUNK_SIZE = 200;

	private final JdbcTemplate jdbc;

	QuotaTransactionBulkRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * 每則各一個單列 INSERT，分段送出。不可改成多列 VALUES：SQL Server 檢查外鍵時可能掃描整張 messages，
	 * 等待其他交易鎖定的訊息，而那些交易正在等這裡已鎖定的額度帳戶，造成死結。
	 */
	void insertAll(long organizationId, List<MessagePoints> entries, QuotaTransactionType type, long createdBy,
			Instant now) {
		OffsetDateTime createdAt = now.atOffset(ZoneOffset.UTC);
		jdbc.batchUpdate("""
				INSERT INTO quota_transactions (organization_id, message_id, type, points, created_by, created_at)
				VALUES (?, ?, ?, ?, ?, ?)
				""", entries, CHUNK_SIZE, (statement, entry) -> {
			statement.setLong(1, organizationId);
			statement.setLong(2, entry.messageId());
			statement.setString(3, type.name());
			statement.setLong(4, entry.points());
			statement.setLong(5, createdBy);
			statement.setObject(6, createdAt);
		});
	}

}
