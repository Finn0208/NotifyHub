package com.notifyhub.message;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.notifyhub.quota.QuotaService;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 供背景程序領取與回寫，企業 ID 使用訊息本身的值。每個方法各自是一個短交易，呼叫供應商須在交易之外。
 * 一律依訊息、嘗試紀錄、額度的順序更新，讓所有流程以相同順序取得鎖。
 */
@Service
public class MessageClaimService {

	/** 領取逾時的錯誤代碼。 */
	private static final String ABANDONED = "ABANDONED";

	private final MessageRepository messages;

	private final MessageAttemptRepository attempts;

	private final QuotaService quota;

	private final Clock clock;

	MessageClaimService(MessageRepository messages, MessageAttemptRepository attempts, QuotaService quota,
			Clock clock) {
		this.messages = messages;
		this.attempts = attempts;
		this.quota = quota;
		this.clock = clock;
	}

	/** 領取到期的訊息，並各新增一筆嘗試紀錄。已被其他 worker 鎖定的會跳過。 */
	@Transactional
	public List<ClaimedMessage> claimDue(int limit, Duration lockDuration) {
		Instant now = clock.instant();
		List<Long> ids = messages.lockDue(limit, now);
		if (ids.isEmpty()) {
			return List.of();
		}
		List<ClaimedMessage> claimed = messages.claim(ids, now.plus(lockDuration))
			.stream()
			.map(ClaimedMessage::from)
			.toList();
		claimed.forEach(message -> attempts.save(new MessageAttempt(message.id(), message.attemptNo(), now)));
		return claimed;
	}

	/**
	 * 供應商已接受，正式扣款並排定送達查詢。
	 * @return false 代表這次領取已失效，結果被放棄
	 */
	@Transactional
	public boolean markSent(ClaimedMessage message, String provider, String providerMessageId) {
		Instant now = clock.instant();
		if (messages.markSent(message.id(), message.claimToken(), provider, providerMessageId, now,
				ReceiptSchedule.firstCheckAt(now)) == 0) {
			return false;
		}
		finishAttempt(message, AttemptResult.ACCEPTED, null, null, now);
		quota.capture(message.organizationId(), message.id(), message.segments());
		return true;
	}

	/**
	 * 發送失敗，等待重試；不再重試時改為 FAILED 並退還額度。
	 * @param nextAttemptAt 下次嘗試的時間，null 代表不再重試
	 * @return false 代表這次領取已失效，結果被放棄
	 */
	@Transactional
	public boolean markUnsuccessful(ClaimedMessage message, AttemptFailure failure, Instant nextAttemptAt) {
		Instant now = clock.instant();
		if (messages.markUnsuccessful(message.id(), message.claimToken(), statusAfterFailure(nextAttemptAt),
				failure.errorCode(), nextAttemptAt, completedAt(nextAttemptAt, now)) == 0) {
			return false;
		}
		finishAttempt(message, failure.retryable() ? AttemptResult.RETRYABLE_ERROR : AttemptResult.PERMANENT_ERROR,
				failure.errorCode(), failure.errorMessage(), now);
		releaseIfFailed(message, nextAttemptAt);
		return true;
	}

	/** 領取已逾時、仍未回寫結果的訊息。只是候選，須再以 {@link #recover} 確認。 */
	@Transactional(readOnly = true)
	public List<ClaimedMessage> findExpired(int limit) {
		return messages.findExpired(clock.instant(), Limit.of(limit)).stream().map(ClaimedMessage::from).toList();
	}

	/**
	 * 回收逾時的領取，之後原本的 worker 就無法回寫。
	 * @param nextAttemptAt 下次嘗試的時間，null 代表次數已用完，改為 FAILED 並退還額度
	 * @return false 代表已被原本的 worker 或其他回收程序處理
	 */
	@Transactional
	public boolean recover(ClaimedMessage message, Instant nextAttemptAt) {
		Instant now = clock.instant();
		if (messages.recover(message.id(), message.claimToken(), statusAfterFailure(nextAttemptAt), ABANDONED,
				nextAttemptAt, completedAt(nextAttemptAt, now), now) == 0) {
			return false;
		}
		// 階段 4 領取的訊息沒有嘗試紀錄，因此不檢查更新筆數
		attempts.finish(message.id(), message.attemptNo(), AttemptResult.ABANDONED, ABANDONED,
				"Claim expired before the result was saved", now);
		releaseIfFailed(message, nextAttemptAt);
		return true;
	}

	/** 領取時一定會新增嘗試紀錄，找不到屬於程式錯誤，拋出例外讓整個交易復原。 */
	private void finishAttempt(ClaimedMessage message, AttemptResult result, String errorCode, String errorMessage,
			Instant now) {
		if (attempts.finish(message.id(), message.attemptNo(), result, errorCode, errorMessage, now) == 0) {
			throw new IllegalStateException(
					"Attempt " + message.attemptNo() + " of message " + message.id() + " is not in progress");
		}
	}

	private void releaseIfFailed(ClaimedMessage message, Instant nextAttemptAt) {
		if (nextAttemptAt == null) {
			quota.release(message.organizationId(), message.id(), message.segments(), null);
		}
	}

	private static MessageStatus statusAfterFailure(Instant nextAttemptAt) {
		return nextAttemptAt == null ? MessageStatus.FAILED : MessageStatus.RETRY_WAIT;
	}

	private static Instant completedAt(Instant nextAttemptAt, Instant now) {
		return nextAttemptAt == null ? now : null;
	}

}
