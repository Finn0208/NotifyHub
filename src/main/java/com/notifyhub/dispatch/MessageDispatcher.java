package com.notifyhub.dispatch;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.notifyhub.common.LogSafeException;
import com.notifyhub.message.AttemptFailure;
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

	private final RetryPolicy retryPolicy;

	private final Clock clock;

	MessageDispatcher(MessageClaimService claims, SmsProvider provider, RetryPolicy retryPolicy, Clock clock) {
		this.claims = claims;
		this.provider = provider;
		this.retryPolicy = retryPolicy;
		this.clock = clock;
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
			if (!sendAndSave(message)) {
				log.warn("Message {} result discarded, claim is no longer valid", message.id());
			}
		}
		catch (RuntimeException ex) {
			// 結果不明，不可動額度；訊息留在 PROCESSING，逾時後由 MessageRecovery 處理
			log.error("Message {} result could not be saved", message.id(), LogSafeException.of(ex));
		}
	}

	private boolean sendAndSave(ClaimedMessage message) {
		SendResult result;
		try {
			result = provider
				.send(new SmsRequest(message.id(), message.phone(), message.content(), message.attemptInRound()));
		}
		catch (RuntimeException ex) {
			// 例外訊息可能含有號碼或內容，日誌與資料庫都只記錄類別
			String exceptionType = ex.getClass().getName();
			log.warn("Message {} provider threw {}", message.id(), exceptionType);
			return saveFailure(message, SmsErrorCode.PROVIDER_UNAVAILABLE, "Provider threw " + exceptionType);
		}
		return switch (result) {
			case SendResult.Accepted accepted -> {
				log.debug("Message {} to {} accepted", message.id(), message.maskedPhone());
				yield claims.markSent(message, accepted.provider(), accepted.providerMessageId());
			}
			case SendResult.Rejected rejected -> saveFailure(message, rejected.errorCode(), null);
		};
	}

	private boolean saveFailure(ClaimedMessage message, SmsErrorCode errorCode, String errorMessage) {
		boolean retry = errorCode.isRetryable() && !message.lastInRound();
		Instant nextAttemptAt = retry ? clock.instant().plus(retryPolicy.delayAfter(message.attemptInRound())) : null;
		log.info("Message {} to {} rejected: {}, next attempt at {}", message.id(), message.maskedPhone(), errorCode,
				nextAttemptAt);
		return claims.markUnsuccessful(message,
				new AttemptFailure(errorCode.isRetryable(), errorCode.name(), errorMessage), nextAttemptAt);
	}

}
