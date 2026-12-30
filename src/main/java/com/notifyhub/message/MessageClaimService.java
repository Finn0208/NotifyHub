package com.notifyhub.message;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.notifyhub.quota.QuotaService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 供背景程序領取與回寫，企業 ID 使用訊息本身的值。每個方法各自是一個短交易，呼叫供應商須在交易之外。
 * 一律先更新訊息、再更新額度，讓所有流程以相同順序取得鎖。
 */
@Service
public class MessageClaimService {

	private final MessageRepository messages;

	private final QuotaService quota;

	private final Clock clock;

	MessageClaimService(MessageRepository messages, QuotaService quota, Clock clock) {
		this.messages = messages;
		this.quota = quota;
		this.clock = clock;
	}

	/** 領取到期的訊息，已被其他 worker 鎖定的會跳過。 */
	@Transactional
	public List<ClaimedMessage> claimDue(int limit, Duration lockDuration) {
		Instant now = clock.instant();
		return messages.claimDue(limit, now, now.plus(lockDuration)).stream().map(ClaimedMessage::from).toList();
	}

	/**
	 * 供應商已接受，正式扣款。
	 * @return false 代表這次領取已失效，結果被放棄
	 */
	@Transactional
	public boolean markSent(ClaimedMessage message, String provider, String providerMessageId) {
		if (messages.markSent(message.id(), message.claimToken(), provider, providerMessageId,
				clock.instant()) == 0) {
			return false;
		}
		quota.capture(message.organizationId(), message.id(), message.segments());
		return true;
	}

	/**
	 * 發送失敗，退還額度。
	 * @return false 代表這次領取已失效，結果被放棄
	 */
	@Transactional
	public boolean markFailed(ClaimedMessage message, String errorCode) {
		if (messages.markFailed(message.id(), message.claimToken(), errorCode, clock.instant()) == 0) {
			return false;
		}
		quota.release(message.organizationId(), message.id(), message.segments(), null);
		return true;
	}

}
