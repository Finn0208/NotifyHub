package com.notifyhub.dispatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.BDDMockito.willThrow;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

import com.notifyhub.MessagingFixture;
import com.notifyhub.TestDatabaseConfiguration;
import com.notifyhub.message.ClaimedReceipt;
import com.notifyhub.message.MessageReceiptService;
import com.notifyhub.provider.DeliveryStatus;
import com.notifyhub.provider.SmsProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 時間由 Clock 控制，並固定在遠早於資料庫的時間。
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestDatabaseConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class ReceiptCheckerTests {

	private static final Instant SENT_AT = Instant.parse("2020-01-01T00:00:00Z");

	private static final Instant FIRST_CHECK = SENT_AT.plusSeconds(60);

	private static final Instant DEADLINE = SENT_AT.plus(Duration.ofHours(24));

	private static final Duration LEASE = Duration.ofMinutes(2);

	private static final int QUOTA = 1000;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private MessageDispatcher dispatcher;

	@Autowired
	private ReceiptChecker checker;

	@Autowired
	private MessageReceiptService receipts;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@MockitoSpyBean
	private SmsProvider provider;

	@MockitoBean
	private Clock clock;

	private final AtomicReference<Instant> now = new AtomicReference<>(SENT_AT);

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

	@ParameterizedTest
	@CsvSource({ "0004, UNDELIVERED", "5678, DELIVERED" })
	void resultIsFinalAndDoesNotChangeQuota(String lastFourDigits, String expected) {
		long id = send(lastFourDigits);
		assertThat(time(id, "next_receipt_check_at")).isEqualTo(FIRST_CHECK);
		now.set(FIRST_CHECK.minusMillis(1));
		assertThat(checker.checkDue()).isZero();

		now.set(FIRST_CHECK);
		assertThat(checker.checkDue()).isEqualTo(1);
		assertCompleted(id, expected, FIRST_CHECK);

		now.set(DEADLINE);
		assertThat(checker.checkDue()).isZero();
		assertCompleted(id, expected, FIRST_CHECK);
	}

	/** 兩個程序都查到結果時，先寫入的為準，後到的不論結果為何都被放棄。 */
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void lateResultCannotChangeFinalStatus(boolean firstDelivered) {
		long id = send("5678");
		now.set(FIRST_CHECK);
		ClaimedReceipt slow = claimOne();
		now.set(FIRST_CHECK.plus(LEASE));
		ClaimedReceipt fast = claimOne();
		assertThat(receipts.complete(fast, firstDelivered)).isTrue();

		now.set(FIRST_CHECK.plus(LEASE).plusSeconds(1));
		assertThat(receipts.complete(slow, !firstDelivered)).isFalse();
		assertThat(receipts.complete(slow, firstDelivered)).isFalse();
		assertThat(receipts.reschedule(slow)).isFalse();
		assertThat(receipts.reschedule(fast)).isFalse();
		assertCompleted(id, firstDelivered ? "DELIVERED" : "UNDELIVERED", FIRST_CHECK.plus(LEASE));
	}

	@Test
	void claimedMessageIsHiddenUntilTheLeaseExpires() {
		long id = send("5678");
		now.set(FIRST_CHECK);
		ClaimedReceipt crashed = claimOne();
		now.set(FIRST_CHECK.plus(LEASE).minusMillis(1));
		assertThat(receipts.claimDue(50, LEASE)).isEmpty();

		now.set(FIRST_CHECK.plus(LEASE));
		ClaimedReceipt current = claimOne();
		assertThat(receipts.reschedule(crashed)).as("expired claim must not move the new one").isFalse();
		assertThat(time(id, "next_receipt_check_at")).isEqualTo(FIRST_CHECK.plus(LEASE).plus(LEASE));
		assertThat(receipts.reschedule(current)).isTrue();
	}

	/** 第一個程序的領取交易尚未結束時，另一個不必等待，也不會領到相同訊息。 */
	@Test
	void secondCheckerSkipsRowsLockedByFirst() {
		List<Long> ids = sendMany(20);
		now.set(FIRST_CHECK);
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			List<ClaimedReceipt> first = receipts.claimDue(10, LEASE);
			List<ClaimedReceipt> second = CompletableFuture.supplyAsync(() -> receipts.claimDue(50, LEASE))
				.orTimeout(10, TimeUnit.SECONDS)
				.join();
			List<Long> claimed = new ArrayList<>();
			first.forEach(receipt -> claimed.add(receipt.id()));
			second.forEach(receipt -> claimed.add(receipt.id()));
			assertThat(first).hasSize(10);
			assertThat(claimed).containsExactlyInAnyOrderElementsOf(ids);
		});
	}

	/** 依主鍵更新若改用叢集索引掃描，會等待第一個交易鎖住的列；兩邊互等就會死結。 */
	@Test
	void secondCheckerDoesNotWaitForRowsLeasedByFirst() {
		List<Long> ids = sendMany(120);
		now.set(FIRST_CHECK);
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			List<ClaimedReceipt> first = receipts.claimDue(50, LEASE);
			List<ClaimedReceipt> second = CompletableFuture.supplyAsync(() -> receipts.claimDue(50, LEASE))
				.orTimeout(5, TimeUnit.SECONDS)
				.join();
			assertThat(first).hasSize(50);
			assertThat(second).hasSize(50);
			List<Long> claimed = new ArrayList<>();
			first.forEach(receipt -> claimed.add(receipt.id()));
			second.forEach(receipt -> claimed.add(receipt.id()));
			assertThat(claimed).doesNotHaveDuplicates().isSubsetOf(ids);
		});
	}

	/** 回傳尚無結果，讓訊息都維持 SENT，重複領取就不會被狀態條件掩蓋。 */
	@Test
	void concurrentCheckersQueryEachMessageOnce() throws Exception {
		List<Long> ids = sendMany(120);
		List<String> queried = Collections.synchronizedList(new ArrayList<>());
		willAnswer(invocation -> {
			queried.add(invocation.getArgument(0));
			return DeliveryStatus.PENDING;
		}).given(provider).queryStatus(any());
		now.set(FIRST_CHECK);
		List<Integer> counts = MessagingFixture.runConcurrently(Collections.nCopies(3, () -> {
			int total = 0;
			for (int i = 0; i < 10; i++) {
				total += checker.checkDue();
			}
			return total;
		}));

		assertThat(counts.stream().mapToInt(Integer::intValue).sum()).isEqualTo(120);
		assertThat(queried).containsExactlyInAnyOrderElementsOf(ids.stream().map(id -> "mock-D-" + id).toList());
		assertThat(ids).allSatisfy(id -> {
			assertThat(fixture.status(id)).isEqualTo("SENT");
			assertThat(time(id, "next_receipt_check_at")).isEqualTo(FIRST_CHECK.plusSeconds(60));
		});
	}

	@Test
	void providerIsQueriedWithoutHoldingLocks() {
		long id = send("5678");
		AtomicReference<String> statusDuringQuery = new AtomicReference<>();
		willAnswer(invocation -> {
			// NOWAIT：若領取的交易還沒提交，這裡會直接失敗
			statusDuringQuery.set(jdbc.queryForObject(
					"SELECT status FROM messages WITH (READCOMMITTEDLOCK, NOWAIT) WHERE id = ?", String.class, id));
			return invocation.callRealMethod();
		}).given(provider).queryStatus(any());
		now.set(FIRST_CHECK);
		checker.checkDue();

		assertThat(statusDuringQuery).hasValue("SENT");
		assertThat(fixture.status(id)).isEqualTo("DELIVERED");
	}

	@Test
	void failedQueryIsRetriedLaterWithoutAffectingOthers(CapturedOutput output) {
		List<Long> ids = sendMany(5);
		long failing = ids.get(2);
		willThrow(new IllegalStateException("failed for +886900005678: 測試內容")).given(provider)
			.queryStatus("mock-D-" + failing);
		now.set(FIRST_CHECK);
		assertThat(checker.checkDue()).isEqualTo(5);

		assertThat(ids).allSatisfy(
				id -> assertThat(fixture.status(id)).isEqualTo(id == failing ? "SENT" : "DELIVERED"));
		assertWaiting(failing, FIRST_CHECK.plusSeconds(60));
		assertThat(output).contains("receipt query threw java.lang.IllegalStateException")
			.doesNotContain("900005678")
			.doesNotContain("測試內容");

		willReturn(DeliveryStatus.DELIVERED).given(provider).queryStatus("mock-D-" + failing);
		now.set(FIRST_CHECK.plusSeconds(60));
		assertThat(checker.checkDue()).isEqualTo(1);
		assertThat(fixture.status(failing)).isEqualTo("DELIVERED");
	}

	/** 欄位只到微秒，存入奈秒會四捨五入；領取期限須使用資料庫的值才比對得到。 */
	@ParameterizedTest
	@ValueSource(ints = { 123_456_789, 123_456_123, 999_999_999 })
	void leaseMatchesWhenClockHasNanoseconds(int nanos) {
		now.set(SENT_AT.plusNanos(nanos));
		long id = send("5678");
		willReturn(DeliveryStatus.PENDING).given(provider).queryStatus(any());
		Instant checkedAt = FIRST_CHECK.plusSeconds(1).plusNanos(nanos);
		now.set(checkedAt);
		assertThat(checker.checkDue()).isEqualTo(1);

		// 間隔為 61 秒；若比對不到，會停在 2 分鐘的領取期限
		assertThat(time(id, "next_receipt_check_at")).isBetween(checkedAt.plusSeconds(61).minusNanos(2000),
				checkedAt.plusSeconds(61).plusNanos(2000));
		assertThat(time(id, "next_receipt_check_at").getNano() % 1000).isZero();
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void checkingStopsAfterTheLastCheckAtTwentyFourHours(boolean queryFails) {
		long id = send("5678");
		if (queryFails) {
			willThrow(new IllegalStateException()).given(provider).queryStatus(any());
		}
		else {
			willReturn(DeliveryStatus.PENDING).given(provider).queryStatus(any());
		}
		now.set(DEADLINE.minusMillis(1));
		assertThat(checker.checkDue()).isEqualTo(1);
		assertWaiting(id, DEADLINE);
		assertThat(checker.checkDue()).isZero();

		now.set(DEADLINE);
		assertThat(checker.checkDue()).isEqualTo(1);
		assertWaiting(id, null);

		now.set(DEADLINE.plus(Duration.ofDays(30)));
		assertThat(checker.checkDue()).isZero();
		assertWaiting(id, null);
	}

	/** 程式停機超過 24 小時，重新啟動後仍查詢最後一次。 */
	@Test
	void resultFoundByTheLastCheckIsSaved() {
		long id = send("0004");
		Instant late = DEADLINE.plus(Duration.ofDays(3));
		now.set(late);
		assertThat(checker.checkDue()).isEqualTo(1);
		assertCompleted(id, "UNDELIVERED", late);
	}

	@Test
	void migrationSchedulesMessagesSentBeforeThisStage() {
		long old = send("5678");
		long recent = send("5678");
		long pending = createMessage("5678");
		Instant migratedAt = DEADLINE.plusSeconds(1);
		Instant recentSentAt = migratedAt.minusSeconds(600);
		jdbc.update("UPDATE messages SET sent_at = ? WHERE id = ?", recentSentAt.atOffset(ZoneOffset.UTC),
				recent);
		jdbc.update("UPDATE messages SET next_receipt_check_at = NULL WHERE organization_id = ?", organizationId);

		new ResourceDatabasePopulator(false, false, "UTF-8",
				new ClassPathResource("db/migration/V7__schedule_receipt_checks.sql"))
			.execute(dataSource);
		// migration 也會排入其他測試留下的訊息
		jdbc.update("UPDATE messages SET next_receipt_check_at = NULL WHERE organization_id <> ?", organizationId);
		assertThat(time(old, "next_receipt_check_at")).isEqualTo(SENT_AT);
		assertThat(time(recent, "next_receipt_check_at")).isEqualTo(recentSentAt);
		assertThat(time(pending, "next_receipt_check_at")).isNull();

		willReturn(DeliveryStatus.PENDING).given(provider).queryStatus(any());
		now.set(migratedAt);
		assertThat(checker.checkDue()).isEqualTo(2);
		assertWaiting(old, null);
		assertWaiting(recent, migratedAt.plusSeconds(600));
	}

	private void assertCompleted(long id, String status, Instant completedAt) {
		assertThat(fixture.status(id)).isEqualTo(status);
		assertThat(time(id, "completed_at")).isEqualTo(completedAt);
		assertThat(time(id, "next_receipt_check_at")).isNull();
		assertThat(fixture.ledger(id)).containsExactly("RESERVE", "CAPTURE");
		fixture.assertBalance(organizationId, QUOTA - 1, 0);
	}

	private void assertWaiting(long id, Instant nextCheckAt) {
		assertThat(fixture.status(id)).isEqualTo("SENT");
		assertThat(time(id, "completed_at")).isNull();
		assertThat(time(id, "next_receipt_check_at")).isEqualTo(nextCheckAt);
	}

	private ClaimedReceipt claimOne() {
		List<ClaimedReceipt> claimed = receipts.claimDue(50, LEASE);
		assertThat(claimed).hasSize(1);
		return claimed.getFirst();
	}

	private long send(String lastFourDigits) {
		long id = createMessage(lastFourDigits);
		assertThat(dispatcher.dispatchDue()).isEqualTo(1);
		assertThat(fixture.status(id)).isEqualTo("SENT");
		return id;
	}

	private List<Long> sendMany(int count) {
		List<Long> ids = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			ids.add(createMessage("5678"));
		}
		while (dispatcher.dispatchDue() > 0) {
			// 每次最多領取 50 則
		}
		return ids;
	}

	private long createMessage(String lastFourDigits) {
		long id = jdbc.queryForObject("""
				INSERT INTO messages (organization_id, template_id, phone, content, encoding, segments,
				                      next_attempt_at, idempotency_key, request_hash, created_by, created_at)
				OUTPUT inserted.id
				VALUES (?, ?, ?, N'測試內容', 'UCS2', 1, '2020-01-01T00:00:00Z', ?, 'hash', ?,
				        '2020-01-01T00:00:00Z')""", Long.class, organizationId, templateId,
				"+88690000" + lastFourDigits, UUID.randomUUID().toString(), fixture.memberId(organizationId));
		jdbc.update("""
				INSERT INTO quota_transactions (organization_id, message_id, type, points)
				VALUES (?, ?, 'RESERVE', 1)""", organizationId, id);
		jdbc.update("UPDATE quota_accounts SET available = available - 1, reserved = reserved + 1 WHERE organization_id = ?",
				organizationId);
		return id;
	}

	private Instant time(long id, String column) {
		OffsetDateTime value = jdbc.queryForObject("SELECT " + column + " FROM messages WHERE id = ?",
				OffsetDateTime.class, id);
		return value == null ? null : value.toInstant();
	}

}
