package com.notifyhub.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.sql.SQLException;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class LogSafeExceptionTests {

	private static final String SECRET = "+886900005678";

	private static final SQLException DUPLICATE = new SQLException(
			"Cannot insert duplicate key row in object 'dbo.messages' with unique index 'uq_messages_batch_phone'. "
					+ "The duplicate key value is (1, " + SECRET + ").",
			"23000", 2601);

	@Test
	void everyMessageInTheCauseChainIsDropped() {
		Exception original = new IllegalStateException("outer " + SECRET,
				new DataIntegrityViolationException("could not execute " + SECRET, DUPLICATE));
		String trace = stackTrace(LogSafeException.of(original));

		assertThat(trace).doesNotContain("900005678")
			.contains("java.lang.IllegalStateException", "Caused by: ",
					"org.springframework.dao.DataIntegrityViolationException",
					"java.sql.SQLException [SQLState=23000, errorCode=2601, constraint=uq_messages_batch_phone]",
					"at com.notifyhub.common.LogSafeExceptionTests.everyMessageInTheCauseChainIsDropped");
	}

	@Test
	void databaseExceptionInSuppressedIsDropped() {
		Exception original = new IllegalStateException("outer");
		original.addSuppressed(DUPLICATE);
		assertThat(stackTrace(LogSafeException.of(original))).doesNotContain("900005678");
	}

	@Test
	void constraintNameIsNotTakenFromOtherErrors() {
		SQLException truncated = new SQLException("String or binary data would be truncated. Truncated value: 'uq_text'",
				"S0001", 2628);
		assertThat(stackTrace(LogSafeException.of(truncated))).doesNotContain("uq_text").contains("errorCode=2628");
	}

	@Test
	void cyclicCauseIsHandled() {
		Exception first = new IllegalStateException("first");
		first.initCause(new RuntimeException("second", first));
		assertThat(LogSafeException.of(first)).isSameAs(first);
	}

	@Test
	void otherExceptionsAreUnchanged() {
		Exception original = new IllegalStateException("not from the database");
		assertThat(LogSafeException.of(original)).isSameAs(original);
	}

	private static String stackTrace(Throwable ex) {
		StringWriter writer = new StringWriter();
		ex.printStackTrace(new PrintWriter(writer, true));
		return writer.toString();
	}

}
