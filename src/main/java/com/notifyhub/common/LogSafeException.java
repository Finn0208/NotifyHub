package com.notifyhub.common;

import java.sql.SQLException;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.dao.DataAccessException;

/**
 * 資料庫例外的日誌用替身。SQL Server 的錯誤訊息會帶出重複或過長的欄位值，其中可能有完整號碼或簡訊內容，
 * 而每一層例外都會重複這段訊息，因此整串都換成只有類別、錯誤碼、限制名稱與堆疊位置的替身。
 */
public final class LogSafeException extends Exception {

	// 重複鍵值（2601、2627）與違反限制（547）的訊息中，限制名稱都在欄位值之前
	private static final Set<Integer> CONSTRAINT_ERRORS = Set.of(547, 2601, 2627);

	private static final Pattern CONSTRAINT_NAME = Pattern.compile("\\b(?:uq|fk|ck|pk)_\\w+",
			Pattern.CASE_INSENSITIVE);

	private LogSafeException(Throwable original, Throwable cause) {
		super(describe(original), cause, false, true);
		setStackTrace(original.getStackTrace());
	}

	/** 寫入日誌前使用。與資料庫無關的例外原樣返回。 */
	public static Throwable of(Throwable ex) {
		return involvesDatabase(ex, newIdentitySet()) ? copy(ex, newIdentitySet()) : ex;
	}

	private static boolean involvesDatabase(Throwable ex, Set<Throwable> visited) {
		if (ex == null || !visited.add(ex)) {
			return false;
		}
		return ex instanceof SQLException || ex instanceof DataAccessException
				|| involvesDatabase(ex.getCause(), visited)
				|| Arrays.stream(ex.getSuppressed()).anyMatch(suppressed -> involvesDatabase(suppressed, visited));
	}

	private static LogSafeException copy(Throwable ex, Set<Throwable> visited) {
		if (ex == null || !visited.add(ex)) {
			return null;
		}
		return new LogSafeException(ex, copy(ex.getCause(), visited));
	}

	private static String describe(Throwable ex) {
		String type = ex.getClass().getName();
		if (!(ex instanceof SQLException sql)) {
			return type;
		}
		return type + " [SQLState=" + sql.getSQLState() + ", errorCode=" + sql.getErrorCode() + ", constraint="
				+ constraintName(sql) + "]";
	}

	private static String constraintName(SQLException ex) {
		if (ex.getMessage() == null || !CONSTRAINT_ERRORS.contains(ex.getErrorCode())) {
			return null;
		}
		Matcher matcher = CONSTRAINT_NAME.matcher(ex.getMessage());
		return matcher.find() ? matcher.group() : null;
	}

	private static Set<Throwable> newIdentitySet() {
		return Collections.newSetFromMap(new IdentityHashMap<>());
	}

}
