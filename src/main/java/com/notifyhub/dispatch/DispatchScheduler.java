package com.notifyhub.dispatch;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 測試以 {@code notifyhub.dispatch.enabled=false} 關閉，改為直接呼叫 {@link MessageDispatcher}、
 * {@link MessageRecovery} 與 {@link ReceiptChecker}。
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "notifyhub.dispatch.enabled", matchIfMissing = true)
class DispatchScheduler {

	private final MessageDispatcher dispatcher;

	private final MessageRecovery recovery;

	private final ReceiptChecker receiptChecker;

	DispatchScheduler(MessageDispatcher dispatcher, MessageRecovery recovery, ReceiptChecker receiptChecker) {
		this.dispatcher = dispatcher;
		this.recovery = recovery;
		this.receiptChecker = receiptChecker;
	}

	@Scheduled(fixedDelayString = "${notifyhub.dispatch.interval:1s}")
	void dispatch() {
		dispatcher.dispatchDue();
	}

	@Scheduled(fixedDelayString = "${notifyhub.recovery.interval:30s}")
	void recover() {
		recovery.recoverExpired();
	}

	@Scheduled(fixedDelayString = "${notifyhub.receipt.interval:1s}")
	void checkReceipts() {
		receiptChecker.checkDue();
	}

}
