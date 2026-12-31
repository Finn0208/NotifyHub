package com.notifyhub.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import com.notifyhub.MessagingFixture;
import com.notifyhub.TestDatabaseConfiguration;
import com.notifyhub.message.AttemptFailure;
import com.notifyhub.message.ClaimedMessage;
import com.notifyhub.message.MessageClaimService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * worker 當機以「領取後不回寫」模擬。時間由 Clock 控制。
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
class MessageRecoveryTests {

	private static final Instant NOW = Instant.parse("2020-01-01T00:00:00Z");

	private static final Duration LOCK = Duration.ofMinutes(2);

	private static final Instant EXPIRED = NOW.plus(LOCK);

	private static final int QUOTA = 1000;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private MessageRecovery recovery;

	@Autowired
	private MessageDispatcher dispatcher;

	@Autowired
	private MessageClaimService claims;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@MockitoBean
	private Clock clock;

	private final AtomicReference<Instant> now = new AtomicReference<>(NOW);

	private MessagingFixture fixture;

	private long organizationId;

	private long templateId;

	@BeforeEach
	void useNewOrganization() {
		given(clock.instant()).willAnswer(invocation -> now.get());
		fixture = new MessagingFixture(jdbc);
		fixture.excludeExistingMessagesFromDispatch();
		organizationId = fixture.createOrganization(QUOTA);
		templateId = fixture.createTemplate(organizationId, "測試內容", "ACTIVE");
	}

	@Test
	void onlyExpiredClaimsAreRecoveredAndThenSentOnce() {
		long id = createMessage(0);
		claimOne();
		now.set(EXPIRED.minusMillis(1));
		assertThat(recovery.recoverExpired()).isZero();

		now.set(EXPIRED);
		assertThat(recovery.recoverExpired()).isEqualTo(1);
		assertThat(fixture.status(id)).isEqualTo("RETRY_WAIT");
		assertThat(lastErrorCode(id)).isEqualTo("ABANDONED");
		assertThat(nextAttemptAt(id)).isBetween(EXPIRED.plusSeconds(24), EXPIRED.plusSeconds(36));
		assertThat(fixture.attempts(id)).containsExactly("1 ABANDONED ABANDONED");
		assertThat(fixture.ledger(id)).containsExactly("RESERVE");
		fixture.assertBalance(organizationId, QUOTA - 1, 1);

		now.set(EXPIRED.plusSeconds(36));
		dispatcher.dispatchDue();
		assertThat(fixture.status(id)).isEqualTo("SENT");
		assertThat(fixture.attempts(id)).containsExactly("1 ABANDONED ABANDONED", "2 ACCEPTED null");
		assertThat(fixture.ledger(id)).containsExactly("RESERVE", "CAPTURE");
		fixture.assertBalance(organizationId, QUOTA - 1, 0);
	}

	@Test
	void lastAttemptIsFailedAndReleased() {
		long id = createMessage(3);
		claimOne();
		now.set(EXPIRED);
		assertThat(recovery.recoverExpired()).isEqualTo(1);

		assertThat(fixture.status(id)).isEqualTo("FAILED");
		assertThat(fixture.attempts(id)).containsExactly("4 ABANDONED ABANDONED");
		assertThat(fixture.ledger(id)).containsExactly("RESERVE", "RELEASE");
		fixture.assertBalance(organizationId, QUOTA, 0);
		assertThat(recovery.recoverExpired()).isZero();
	}

	/** 階段 4 領取的訊息沒有嘗試紀錄。 */
	@ParameterizedTest
	@ValueSource(ints = { 0, 3 })
	void processingMessageWithoutAttemptIsRecovered(int previousAttempts) {
		long id = createMessage(previousAttempts);
		claimOne();
		jdbc.update("DELETE FROM message_attempts WHERE message_id = ?", id);
		now.set(EXPIRED);
		assertThat(recovery.recoverExpired()).isEqualTo(1);
		assertThat(fixture.attempts(id)).isEmpty();

		if (previousAttempts == 3) {
			assertThat(fixture.status(id)).isEqualTo("FAILED");
			fixture.assertBalance(organizationId, QUOTA, 0);
			return;
		}
		assertThat(fixture.status(id)).isEqualTo("RETRY_WAIT");
		now.set(EXPIRED.plusSeconds(36));
		dispatcher.dispatchDue();
		assertThat(fixture.status(id)).isEqualTo("SENT");
		assertThat(fixture.attempts(id)).containsExactly("2 ACCEPTED null");
		fixture.assertBalance(organizationId, QUOTA - 1, 0);
	}

	/** 回收先更新但尚未提交時，worker 的回寫必須等待，之後被放棄。 */
	@ParameterizedTest
	@ValueSource(ints = { 0, 3 })
	void workerWritingDuringRecoveryIsDiscarded(int previousAttempts) {
		long id = createMessage(previousAttempts);
		ClaimedMessage claim = claimOne();
		now.set(EXPIRED);
		boolean saved = whileFirstIsUncommitted(() -> recovery.recoverExpired() == 1,
				() -> claims.markSent(claim, "mock", "late"));

		assertThat(saved).isFalse();
		assertRecovered(id, previousAttempts == 3);
		// 提交後才到的失敗結果同樣被放棄
		assertThat(claims.markUnsuccessful(claim, new AttemptFailure(false, "INVALID_NUMBER", null), null)).isFalse();
		assertRecovered(id, previousAttempts == 3);
	}

	/** worker 先更新但尚未提交時，回收必須等待，之後放棄。 */
	@ParameterizedTest
	@ValueSource(ints = { 0, 3 })
	void recoveryDuringWorkerWriteIsDiscarded(int previousAttempts) {
		long id = createMessage(previousAttempts);
		ClaimedMessage claim = claimOne();
		now.set(EXPIRED);
		boolean recovered = whileFirstIsUncommitted(() -> claims.markSent(claim, "mock", "in-time"),
				() -> recovery.recoverExpired() == 1);

		assertThat(recovered).isFalse();
		assertSent(id);
	}

	@Test
	void concurrentWorkersAndRecoveriesChangeEachMessageOnce() throws Exception {
		List<Long> ids = new ArrayList<>();
		for (int i = 0; i < 60; i++) {
			ids.add(createMessage(i % 2 == 0 ? 0 : 3));
		}
		List<ClaimedMessage> claimed = new ArrayList<>(claims.claimDue(50, LOCK));
		claimed.addAll(claims.claimDue(50, LOCK));
		assertThat(claimed).hasSize(60);
		now.set(EXPIRED);

		Map<Long, Boolean> saved = new ConcurrentHashMap<>();
		AtomicReference<Integer> recovered = new AtomicReference<>(0);
		List<Callable<Integer>> tasks = new ArrayList<>();
		for (int i = 0; i < claimed.size(); i++) {
			// 回收由舊到新處理，worker 反向回寫，讓兩者在中間相遇
			ClaimedMessage claim = claimed.get(claimed.size() - 1 - i);
			tasks.add(() -> {
				saved.put(claim.id(), claims.markSent(claim, "mock", "mock-D-" + claim.id()));
				return 0;
			});
			if (i % 15 == 0) {
				tasks.add(() -> recovered.accumulateAndGet(recovery.recoverExpired(), Integer::sum));
			}
		}
		MessagingFixture.runConcurrently(tasks);

		long sent = saved.values().stream().filter(Boolean::booleanValue).count();
		assertThat(sent + recovered.get()).isEqualTo(60);
		long failed = 0;
		for (int i = 0; i < ids.size(); i++) {
			long id = ids.get(i);
			if (saved.get(id)) {
				assertThat(fixture.status(id)).isEqualTo("SENT");
				assertThat(fixture.ledger(id)).containsExactly("RESERVE", "CAPTURE");
			}
			else if (i % 2 == 0) {
				assertThat(fixture.status(id)).isEqualTo("RETRY_WAIT");
				assertThat(fixture.ledger(id)).containsExactly("RESERVE");
			}
			else {
				failed++;
				assertThat(fixture.status(id)).isEqualTo("FAILED");
				assertThat(fixture.ledger(id)).containsExactly("RESERVE", "RELEASE");
			}
		}
		fixture.assertBalance(organizationId, QUOTA - 60 + failed, 60 - sent - failed);
	}

	@Test
	void concurrentRecoveriesHandleEachMessageOnce() throws Exception {
		List<Long> ids = new ArrayList<>();
		for (int i = 0; i < 40; i++) {
			ids.add(createMessage(3));
		}
		claims.claimDue(50, LOCK);
		now.set(EXPIRED);
		List<Integer> counts = MessagingFixture.runConcurrently(Collections.nCopies(4, recovery::recoverExpired));

		assertThat(counts.stream().mapToInt(Integer::intValue).sum()).isEqualTo(40);
		assertThat(ids).allSatisfy(id -> assertThat(fixture.ledger(id)).containsExactly("RESERVE", "RELEASE"));
		fixture.assertBalance(organizationId, QUOTA, 0);
	}

	private void assertRecovered(long id, boolean failed) {
		assertThat(fixture.status(id)).isEqualTo(failed ? "FAILED" : "RETRY_WAIT");
		assertThat(fixture.attempts(id)).containsExactly((failed ? 4 : 1) + " ABANDONED ABANDONED");
		if (failed) {
			assertThat(fixture.ledger(id)).containsExactly("RESERVE", "RELEASE");
			fixture.assertBalance(organizationId, QUOTA, 0);
		}
		else {
			assertThat(fixture.ledger(id)).containsExactly("RESERVE");
			fixture.assertBalance(organizationId, QUOTA - 1, 1);
		}
	}

	private void assertSent(long id) {
		assertThat(fixture.status(id)).isEqualTo("SENT");
		assertThat(fixture.attempts(id)).singleElement().asString().endsWith("ACCEPTED null");
		assertThat(fixture.ledger(id)).containsExactly("RESERVE", "CAPTURE");
		fixture.assertBalance(organizationId, QUOTA - 1, 0);
	}

	/** first 執行後不提交，確認 second 已被資料庫鎖擋住才提交，回傳 second 的結果。 */
	private boolean whileFirstIsUncommitted(BooleanSupplier first, BooleanSupplier second) {
		CompletableFuture<Boolean> result = new TransactionTemplate(transactionManager).execute(status -> {
			assertThat(first.getAsBoolean()).isTrue();
			CompletableFuture<Boolean> waiting = CompletableFuture.supplyAsync(second::getAsBoolean);
			awaitBlockedSession(waiting);
			return waiting;
		});
		return result.orTimeout(10, TimeUnit.SECONDS).join();
	}

	private void awaitBlockedSession(CompletableFuture<Boolean> waiting) {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (jdbc.queryForObject("SELECT COUNT(*) FROM sys.dm_exec_requests WHERE blocking_session_id = @@SPID",
				Integer.class) == 0) {
			assertThat(waiting).as("second must wait for first").isNotDone();
			assertThat(System.nanoTime()).as("timed out waiting for the lock").isLessThan(deadline);
		}
	}

	private ClaimedMessage claimOne() {
		List<ClaimedMessage> claimed = claims.claimDue(50, LOCK);
		assertThat(claimed).hasSize(1);
		return claimed.getFirst();
	}

	private long createMessage(int previousAttempts) {
		long id = jdbc.queryForObject("""
				INSERT INTO messages (organization_id, template_id, phone, content, encoding, segments,
				                      next_attempt_at, attempt_count, idempotency_key, request_hash, created_by, created_at)
				OUTPUT inserted.id
				VALUES (?, ?, '+886900005678', N'測試內容', 'UCS2', 1, '2020-01-01T00:00:00Z', ?, ?, 'hash', ?,
				        '2020-01-01T00:00:00Z')""", Long.class, organizationId, templateId, previousAttempts,
				UUID.randomUUID().toString(), fixture.memberId(organizationId));
		jdbc.update("""
				INSERT INTO quota_transactions (organization_id, message_id, type, points)
				VALUES (?, ?, 'RESERVE', 1)""", organizationId, id);
		jdbc.update("UPDATE quota_accounts SET available = available - 1, reserved = reserved + 1 WHERE organization_id = ?",
				organizationId);
		return id;
	}

	private String lastErrorCode(long id) {
		return jdbc.queryForObject("SELECT last_error_code FROM messages WHERE id = ?", String.class, id);
	}

	private Instant nextAttemptAt(long id) {
		return jdbc.queryForObject("SELECT next_attempt_at FROM messages WHERE id = ?", OffsetDateTime.class, id)
			.toInstant();
	}

}
