package com.notifyhub;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.concurrent.DelegatingSecurityContextExecutorService;
import org.springframework.security.test.context.TestSecurityContextHolder;

/**
 * 發送相關測試共用的資料準備與檢查，直接使用 SQL，不經過被測試的程式。
 */
public record MessagingFixture(JdbcTemplate jdbc) {

	public long createOrganization(long points) {
		long id = jdbc.queryForObject("INSERT INTO organizations (name) OUTPUT inserted.id VALUES (N'測試企業')",
				Long.class);
		createMember(id);
		jdbc.update("INSERT INTO quota_accounts (organization_id, available) VALUES (?, ?)", id, points);
		jdbc.update("""
				INSERT INTO quota_transactions (organization_id, type, points, idempotency_key)
				VALUES (?, 'TOP_UP', ?, 'initial')""", id, points);
		return id;
	}

	/** created_by 的外鍵需要會員存在。這個會員沒有可用的密碼，不能登入。 */
	public long createMember(long organizationId) {
		return jdbc.queryForObject("""
				INSERT INTO members (organization_id, email, name, password_hash, role, created_at, updated_at)
				OUTPUT inserted.id
				VALUES (?, CONCAT(LOWER(CONVERT(nvarchar(36), NEWID())), '@example.com'), N'測試會員', '{noop}', 'ADMIN',
				        SYSUTCDATETIME(), SYSUTCDATETIME())""", Long.class, organizationId);
	}

	/** 企業的第一位會員。 */
	public long memberId(long organizationId) {
		return jdbc.queryForObject("SELECT MIN(id) FROM members WHERE organization_id = ?", Long.class, organizationId);
	}

	public long createTemplate(long organizationId, String content, String status) {
		return jdbc.queryForObject("""
				INSERT INTO templates (organization_id, name, content, status, created_by)
				OUTPUT inserted.id VALUES (?, CONVERT(nvarchar(36), NEWID()), ?, ?, ?)""", Long.class,
				organizationId, content, status, memberId(organizationId));
	}

	/** 領取、回收與送達查詢不分企業，先排除其他測試留下的訊息。 */
	public void excludeExistingMessagesFromDispatch() {
		jdbc.update("UPDATE messages SET next_attempt_at = NULL WHERE status IN ('PENDING', 'RETRY_WAIT')");
		jdbc.update("UPDATE messages SET locked_until = NULL WHERE status = 'PROCESSING'");
		jdbc.update("UPDATE messages SET next_receipt_check_at = NULL WHERE status = 'SENT'");
	}

	public String status(long messageId) {
		return jdbc.queryForObject("SELECT status FROM messages WHERE id = ?", String.class, messageId);
	}

	/** 依編號順序，格式為「編號 結果 錯誤代碼」。 */
	public List<String> attempts(long messageId) {
		return jdbc.query("""
				SELECT attempt_no, result, error_code FROM message_attempts
				WHERE message_id = ? ORDER BY attempt_no""",
				(row, index) -> row.getInt(1) + " " + row.getString(2) + " " + row.getString(3), messageId);
	}

	/** 依新增順序。 */
	public List<String> ledger(long messageId) {
		return jdbc.queryForList("SELECT type FROM quota_transactions WHERE message_id = ? ORDER BY id", String.class,
				messageId);
	}

	/** 確認餘額，並以 docs/database.md 的恆等式由明細重算。 */
	public void assertBalance(long organizationId, long available, long reserved) {
		assertThat(balance("SELECT available, reserved FROM quota_accounts WHERE organization_id = ?",
				organizationId))
			.containsExactly(available, reserved);
		assertLedgerMatchesAccount(organizationId);
	}

	public void assertLedgerMatchesAccount(long organizationId) {
		assertThat(balance("""
				SELECT SUM(CASE type WHEN 'TOP_UP' THEN points WHEN 'RELEASE' THEN points
				                     WHEN 'RESERVE' THEN -points ELSE 0 END),
				       SUM(CASE type WHEN 'RESERVE' THEN points WHEN 'CAPTURE' THEN -points
				                     WHEN 'RELEASE' THEN -points ELSE 0 END)
				FROM quota_transactions WHERE organization_id = ?""", organizationId))
			.isEqualTo(balance("SELECT available, reserved FROM quota_accounts WHERE organization_id = ?",
					organizationId));
	}

	private List<Long> balance(String sql, long organizationId) {
		return jdbc.queryForObject(sql, (row, index) -> List.of(row.getLong(1), row.getLong(2)), organizationId);
	}

	/** 不重複的號碼，末四碼都會由 mock 供應商接受。index 須小於 1000。 */
	public static String phone(int index) {
		return "0900" + (101000 + index);
	}

	public static <T> List<T> runConcurrently(List<Callable<T>> tasks) throws Exception {
		try (ExecutorService executor = Executors.newFixedThreadPool(10)) {
			// 讓其他執行緒的請求沿用 @WithMockUser 的登入身分
			ExecutorService authenticated = new DelegatingSecurityContextExecutorService(executor,
					TestSecurityContextHolder.getContext());
			List<T> results = new ArrayList<>();
			for (Future<T> future : authenticated.invokeAll(tasks)) {
				results.add(future.get());
			}
			return results;
		}
	}

}
