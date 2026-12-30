package com.notifyhub.message;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 供背景程序領取與回寫送達結果。每個方法各自是一個短交易，呼叫供應商須在交易之外。
 * 供應商接受時已扣款，送達與否都不影響額度。
 */
@Service
public class MessageReceiptService {

	private final MessageRepository messages;

	private final Clock clock;

	MessageReceiptService(MessageRepository messages, Clock clock) {
		this.messages = messages;
		this.clock = clock;
	}

	/** 領取到了查詢時間的訊息，期限內其他程序不會領到；逾期未回寫就可再次領取。 */
	@Transactional
	public List<ClaimedReceipt> claimDue(int limit, Duration leaseDuration) {
		Instant now = clock.instant();
		List<Long> ids = messages.lockDueReceipts(limit, now);
		if (ids.isEmpty()) {
			return List.of();
		}
		return messages.leaseReceipts(ids, now.plus(leaseDuration)).stream().map(ClaimedReceipt::from).toList();
	}

	/**
	 * 寫入最終結果。領取逾期後才取得的結果仍然有效，因此只要求狀態還是 SENT。
	 * @return false 代表已有最終結果，這次的結果被放棄
	 */
	@Transactional
	public boolean complete(ClaimedReceipt receipt, boolean delivered) {
		MessageStatus status = delivered ? MessageStatus.DELIVERED : MessageStatus.UNDELIVERED;
		return messages.completeReceipt(receipt.id(), status, clock.instant()) > 0;
	}

	/**
	 * 還沒有結果，維持 SENT 並排定下次查詢；滿 24 小時則停止查詢。
	 * @return false 代表已有最終結果，或已被其他程序重新領取
	 */
	@Transactional
	public boolean reschedule(ClaimedReceipt receipt) {
		Instant nextCheckAt = ReceiptSchedule.nextCheckAt(receipt.sentAt(), clock.instant());
		return messages.rescheduleReceipt(receipt.id(), receipt.leasedUntil(), nextCheckAt) > 0;
	}

}
