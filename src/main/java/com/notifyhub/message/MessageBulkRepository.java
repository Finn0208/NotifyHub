package com.notifyhub.message;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.notifyhub.quota.MessagePoints;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.stereotype.Repository;

/**
 * 整批新增與取消。主鍵為 IDENTITY 時 Hibernate 只能逐筆寫入，因此直接使用 SQL。
 * 回傳的都是實際異動的訊息，順序不固定，不可與輸入的順序對應。
 */
@Repository
class MessageBulkRepository {

	// 每列 4 個參數，遠低於 SQL Server 約 2,100 個的上限
	private static final int CHUNK_SIZE = 200;

	private final JdbcTemplate jdbc;

	MessageBulkRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	List<MessagePoints> insertAll(MessageBatch batch, List<BatchMessage> messages) {
		List<MessagePoints> inserted = new ArrayList<>(messages.size());
		for (int start = 0; start < messages.size(); start += CHUNK_SIZE) {
			inserted.addAll(insert(batch, messages.subList(start, Math.min(start + CHUNK_SIZE, messages.size()))));
		}
		return inserted;
	}

	/** LOOP JOIN 讓外鍵檢查只讀取對應的資料列，不會掃描到其他交易正在新增的批次而互相等待。 */
	private List<MessagePoints> insert(MessageBatch batch, List<BatchMessage> chunk) {
		String sql = """
				INSERT INTO messages (organization_id, template_id, batch_id, phone, content, encoding, segments,
				                      status, scheduled_at, next_attempt_at, max_attempts, created_by, created_at)
				OUTPUT inserted.id, inserted.segments
				SELECT ?, ?, ?, r.phone, r.content, r.encoding, r.segments, 'PENDING', ?, ?, ?, ?, ?
				FROM (VALUES %s) AS r (phone, content, encoding, segments)
				OPTION (LOOP JOIN)
				""".formatted(String.join(", ", Collections.nCopies(chunk.size(), "(?, ?, ?, ?)")));
		Instant firstAttemptAt = batch.getScheduledAt() == null ? batch.getCreatedAt() : batch.getScheduledAt();
		List<Object> args = new ArrayList<>(List.of(batch.getOrganizationId(), batch.getTemplateId(), batch.getId(),
				new SqlParameterValue(Types.TIMESTAMP_WITH_TIMEZONE, utc(batch.getScheduledAt())),
				utc(firstAttemptAt), Message.ATTEMPTS_PER_ROUND, batch.getCreatedBy(), utc(batch.getCreatedAt())));
		chunk.forEach(message -> {
			args.add(message.phone());
			args.add(message.rendered().content());
			args.add(message.rendered().encoding().name());
			args.add(message.rendered().segments());
		});
		return jdbc.query(sql, MessageBulkRepository::points, args.toArray());
	}

	/**
	 * 取消批次中尚未送出的訊息。先取得鎖的一方成功，另一方會看到更新後的狀態。
	 * 鎖定提示讓查詢只碰這個批次的訊息，不會掃描整張表去等待其他訊息的鎖。
	 */
	List<MessagePoints> cancelBatch(long batchId, long organizationId, Instant now) {
		return jdbc.query("""
				UPDATE m
				SET status = 'CANCELLED', completed_at = ?, next_attempt_at = NULL
				OUTPUT inserted.id, inserted.segments
				FROM messages m WITH (ROWLOCK, INDEX(uq_messages_batch_phone))
				WHERE m.batch_id = ? AND m.organization_id = ? AND m.status IN ('PENDING', 'RETRY_WAIT')
				""", MessageBulkRepository::points, utc(now), batchId, organizationId);
	}

	private static MessagePoints points(ResultSet row, int index) throws SQLException {
		return new MessagePoints(row.getLong(1), row.getLong(2));
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
	}

}
