package com.notifyhub.dispatch;

import java.time.Clock;
import java.time.Instant;

import com.notifyhub.common.LogSafeException;
import com.notifyhub.message.ClaimedMessage;
import com.notifyhub.message.MessageClaimService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 回收領取逾時的訊息，例如 worker 當機或回寫失敗。逐則使用獨立的交易，單則出錯不影響其他則。
 */
@Component
class MessageRecovery {

	private static final Logger log = LoggerFactory.getLogger(MessageRecovery.class);

	private static final int BATCH_SIZE = 50;

	private final MessageClaimService claims;

	private final RetryPolicy retryPolicy;

	private final Clock clock;

	MessageRecovery(MessageClaimService claims, RetryPolicy retryPolicy, Clock clock) {
		this.claims = claims;
		this.retryPolicy = retryPolicy;
		this.clock = clock;
	}

	/**
	 * 處理一批逾時的訊息。
	 * @return 實際回收的數量，不含已被原本的 worker 或其他回收程序搶先處理的
	 */
	int recoverExpired() {
		int recovered = 0;
		for (ClaimedMessage message : claims.findExpired(BATCH_SIZE)) {
			if (recover(message)) {
				recovered++;
			}
		}
		return recovered;
	}

	private boolean recover(ClaimedMessage message) {
		try {
			Instant nextAttemptAt = message.lastInRound() ? null
					: clock.instant().plus(retryPolicy.delayAfter(message.attemptInRound()));
			boolean recovered = claims.recover(message, nextAttemptAt);
			if (recovered) {
				log.warn("Message {} attempt {} abandoned, claim expired", message.id(), message.attemptNo());
			}
			return recovered;
		}
		catch (RuntimeException ex) {
			log.error("Message {} could not be recovered", message.id(), LogSafeException.of(ex));
			return false;
		}
	}

}
