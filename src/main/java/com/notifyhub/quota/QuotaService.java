package com.notifyhub.quota;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.notifyhub.common.ApiException;
import com.notifyhub.common.ApiFieldError;
import com.notifyhub.common.CurrentUser;
import com.notifyhub.common.CurrentUserProvider;
import com.notifyhub.common.ErrorCode;
import com.notifyhub.common.PageResponse;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link #reserve}、{@link #capture}、{@link #release} 供其他模組使用，必須在呼叫端的交易內執行，
 * 讓訊息狀態與額度一起成功或復原。這三個方法不檢查同一則訊息是否重複扣款或退還，
 * 呼叫端須先以條件式更新改變訊息狀態，更新 0 筆就不可呼叫。
 */
@Service
public class QuotaService {

	// 未指定區間時的範圍，也避免查詢值超出 datetimeoffset 的上限
	private static final Instant MIN_TIME = Instant.EPOCH;

	private static final Instant MAX_TIME = Instant.parse("9999-01-01T00:00:00Z");

	private final QuotaAccountRepository accounts;

	private final QuotaTransactionRepository transactions;

	private final CurrentUserProvider currentUserProvider;

	private final Clock clock;

	QuotaService(QuotaAccountRepository accounts, QuotaTransactionRepository transactions,
			CurrentUserProvider currentUserProvider, Clock clock) {
		this.accounts = accounts;
		this.transactions = transactions;
		this.currentUserProvider = currentUserProvider;
		this.clock = clock;
	}

	/**
	 * 建立訊息或手動重試時預扣。
	 * @param createdBy 操作的會員 ID
	 * @throws ApiException 額度不足（{@link ErrorCode#INSUFFICIENT_QUOTA}）
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void reserve(long organizationId, long messageId, long points, long createdBy) {
		Instant now = clock.instant();
		if (accounts.reserve(organizationId, points, now) == 0) {
			throw new ApiException(ErrorCode.INSUFFICIENT_QUOTA);
		}
		record(organizationId, messageId, QuotaTransactionType.RESERVE, points, createdBy, now);
	}

	/** 供應商接受後正式扣款，由背景程序呼叫。 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void capture(long organizationId, long messageId, long points) {
		Instant now = clock.instant();
		requireReserved(accounts.capture(organizationId, points, now), messageId);
		record(organizationId, messageId, QuotaTransactionType.CAPTURE, points, null, now);
	}

	/**
	 * 失敗或取消時退還預扣。
	 * @param createdBy 取消的會員 ID，背景程序為 null
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void release(long organizationId, long messageId, long points, Long createdBy) {
		Instant now = clock.instant();
		requireReserved(accounts.release(organizationId, points, now), messageId);
		record(organizationId, messageId, QuotaTransactionType.RELEASE, points, createdBy, now);
	}

	@Transactional(readOnly = true)
	QuotaResponse get() {
		return accounts.findByOrganizationId(currentUserProvider.currentUser().organizationId())
			.map(account -> new QuotaResponse(account.getAvailable(), account.getReserved()))
			.orElseGet(() -> new QuotaResponse(0, 0));
	}

	@Transactional
	QuotaTransactionResponse topUp(String idempotencyKey, TopUpRequest request) {
		CurrentUser user = currentUserProvider.currentUser();
		// 先鎖定帳戶再檢查 key，同時重送時後到的請求才看得到已入帳的明細
		accounts.createIfAbsentAndLock(user.organizationId());
		return transactions.findByOrganizationIdAndIdempotencyKey(user.organizationId(), idempotencyKey)
			.map(existing -> replay(existing, request))
			.orElseGet(() -> addTopUp(user, idempotencyKey, request));
	}

	@Transactional(readOnly = true)
	PageResponse<QuotaTransactionResponse> transactions(QuotaTransactionType type, Instant from, Instant to, int page,
			int size) {
		if (from != null && to != null && from.isAfter(to)) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, List.of(new ApiFieldError("from", "不可晚於 to")));
		}
		Set<QuotaTransactionType> types = type == null ? EnumSet.allOf(QuotaTransactionType.class) : EnumSet.of(type);
		Sort newestFirst = Sort.by(Sort.Direction.DESC, "createdAt", "id");
		return PageResponse.of(
				transactions.search(currentUserProvider.currentUser().organizationId(), types,
						from == null ? MIN_TIME : clamp(from), to == null ? MAX_TIME : clamp(to),
						PageRequest.of(page, size, newestFirst)),
				QuotaTransactionResponse::from);
	}

	private static QuotaTransactionResponse replay(QuotaTransaction existing, TopUpRequest request) {
		if (existing.getPoints() != request.points() || !Objects.equals(existing.getNote(), request.note())) {
			throw new ApiException(ErrorCode.IDEMPOTENCY_CONFLICT);
		}
		return QuotaTransactionResponse.from(existing);
	}

	private QuotaTransactionResponse addTopUp(CurrentUser user, String idempotencyKey, TopUpRequest request) {
		Instant now = clock.instant();
		accounts.topUp(user.organizationId(), request.points(), now);
		return QuotaTransactionResponse.from(transactions.save(QuotaTransaction.topUp(user.organizationId(),
				request.points(), request.note(), idempotencyKey, user.memberId(), now)));
	}

	private void record(long organizationId, long messageId, QuotaTransactionType type, long points, Long createdBy,
			Instant now) {
		transactions.save(QuotaTransaction.forMessage(organizationId, messageId, type, points, createdBy, now));
	}

	/** 預扣不足代表呼叫端重複扣款或退還，屬於程式錯誤，拋出例外讓整個交易復原。 */
	private static void requireReserved(int updated, long messageId) {
		if (updated == 0) {
			throw new IllegalStateException("Reserved quota is insufficient for message " + messageId);
		}
	}

	private static Instant clamp(Instant time) {
		if (time.isBefore(MIN_TIME)) {
			return MIN_TIME;
		}
		return time.isAfter(MAX_TIME) ? MAX_TIME : time;
	}

}
