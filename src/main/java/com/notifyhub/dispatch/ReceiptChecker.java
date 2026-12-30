package com.notifyhub.dispatch;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.notifyhub.common.LogSafeException;
import com.notifyhub.message.ClaimedReceipt;
import com.notifyhub.message.MessageReceiptService;
import com.notifyhub.provider.DeliveryStatus;
import com.notifyhub.provider.SmsProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 查詢已送出訊息的送達結果。領取與回寫各是一個短交易，呼叫供應商時不持有交易。
 */
@Component
class ReceiptChecker {

	private static final Logger log = LoggerFactory.getLogger(ReceiptChecker.class);

	// 供應商單次最久 5 秒，整批最久 50 / 5 × 5 = 50 秒，須小於領取的期限
	private static final int BATCH_SIZE = 50;

	private static final int PARALLELISM = 5;

	private static final Duration LEASE_DURATION = Duration.ofMinutes(2);

	private final MessageReceiptService receipts;

	private final SmsProvider provider;

	ReceiptChecker(MessageReceiptService receipts, SmsProvider provider) {
		this.receipts = receipts;
		this.provider = provider;
	}

	/**
	 * 處理一批訊息，全部完成後才返回。
	 * @return 領取的數量
	 */
	int checkDue() {
		List<ClaimedReceipt> batch = receipts.claimDue(BATCH_SIZE, LEASE_DURATION);
		if (batch.isEmpty()) {
			return 0;
		}
		// close() 會等待所有工作完成
		try (ExecutorService executor = Executors.newFixedThreadPool(PARALLELISM)) {
			batch.forEach(receipt -> executor.execute(() -> process(receipt)));
		}
		return batch.size();
	}

	private void process(ClaimedReceipt receipt) {
		try {
			DeliveryStatus status = query(receipt);
			boolean saved = switch (status) {
				case DELIVERED, UNDELIVERED -> receipts.complete(receipt, status == DeliveryStatus.DELIVERED);
				case PENDING -> receipts.reschedule(receipt);
			};
			if (saved) {
				log.debug("Message {} receipt is {}", receipt.id(), status);
			}
			else {
				log.warn("Message {} receipt discarded, already completed or claimed again", receipt.id());
			}
		}
		catch (RuntimeException ex) {
			// 訊息維持 SENT，領取逾期後會再次查詢
			log.error("Message {} receipt could not be saved", receipt.id(), LogSafeException.of(ex));
		}
	}

	/** 查詢出錯視為還沒有結果。例外訊息可能含有號碼或內容，只記錄類別。 */
	private DeliveryStatus query(ClaimedReceipt receipt) {
		try {
			return provider.queryStatus(receipt.providerMessageId());
		}
		catch (RuntimeException ex) {
			log.warn("Message {} receipt query threw {}", receipt.id(), ex.getClass().getName());
			return DeliveryStatus.PENDING;
		}
	}

}
