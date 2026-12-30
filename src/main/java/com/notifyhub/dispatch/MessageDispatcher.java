package com.notifyhub.dispatch;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.notifyhub.message.ClaimedMessage;
import com.notifyhub.message.MessageClaimService;
import com.notifyhub.provider.SendResult;
import com.notifyhub.provider.SmsErrorCode;
import com.notifyhub.provider.SmsProvider;
import com.notifyhub.provider.SmsRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 領取到期的訊息並送出。領取與回寫各是一個短交易，呼叫供應商時不持有交易。
 */
@Component
class MessageDispatcher {

	private static final Logger log = LoggerFactory.getLogger(MessageDispatcher.class);

	// 供應商單次最久 5 秒，整批最久 50 / 5 × 5 = 50 秒，須小於鎖定時間
	private static final int BATCH_SIZE = 50;

	private static final int PARALLELISM = 5;

	private static final Duration LOCK_DURATION = Duration.ofMinutes(2);

	private final MessageClaimService claims;

	private final SmsProvider provider;

	MessageDispatcher(MessageClaimService claims, SmsProvider provider) {
		this.claims = claims;
		this.provider = provider;
	}

	/**
	 * 處理一批訊息，全部完成後才返回。
	 * @return 領取的數量
	 */
	int dispatchDue() {
		List<ClaimedMessage> batch = claims.claimDue(BATCH_SIZE, LOCK_DURATION);
		if (batch.isEmpty()) {
			return 0;
		}
		// close() 會等待所有工作完成
		try (ExecutorService executor = Executors.newFixedThreadPool(PARALLELISM)) {
			batch.forEach(message -> executor.execute(() -> process(message)));
		}
		return batch.size();
	}

	private void process(ClaimedMessage message) {
		try {
			SendResult result = send(message);
			if (!complete(message, result)) {
				log.warn("Message {} result discarded, claim is no longer valid", message.id());
			}
		}
		catch (RuntimeException ex) {
			// 結果不明，不可動額度；訊息留在 PROCESSING，等階段 5 的回收處理
			log.error("Message {} result could not be saved", message.id(), ex);
		}
	}

	private SendResult send(ClaimedMessage message) {
		try {
			return provider
				.send(new SmsRequest(message.id(), message.phone(), message.content(), message.attemptInRound()));
		}
		catch (RuntimeException ex) {
			// 例外訊息可能含有號碼或內容，只記錄類別
			log.warn("Message {} provider threw {}", message.id(), ex.getClass().getName());
			return new SendResult.Rejected(SmsErrorCode.PROVIDER_UNAVAILABLE);
		}
	}

	private boolean complete(ClaimedMessage message, SendResult result) {
		return switch (result) {
			case SendResult.Accepted accepted -> {
				log.debug("Message {} to {} accepted", message.id(), message.maskedPhone());
				yield claims.markSent(message, accepted.provider(), accepted.providerMessageId());
			}
			case SendResult.Rejected rejected -> {
				log.info("Message {} to {} rejected: {}", message.id(), message.maskedPhone(), rejected.errorCode());
				yield claims.markFailed(message, rejected.errorCode().name());
			}
		};
	}

}
