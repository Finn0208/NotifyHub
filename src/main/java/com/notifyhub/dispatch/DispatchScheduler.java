package com.notifyhub.dispatch;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 測試以 {@code notifyhub.dispatch.enabled=false} 關閉，改為直接呼叫 {@link MessageDispatcher}。
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "notifyhub.dispatch.enabled", matchIfMissing = true)
class DispatchScheduler {

	private final MessageDispatcher dispatcher;

	DispatchScheduler(MessageDispatcher dispatcher) {
		this.dispatcher = dispatcher;
	}

	@Scheduled(fixedDelayString = "${notifyhub.dispatch.interval:1s}")
	void dispatch() {
		dispatcher.dispatchDue();
	}

}
