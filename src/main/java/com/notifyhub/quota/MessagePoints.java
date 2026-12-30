package com.notifyhub.quota;

/**
 * 單則訊息要預扣或退還的點數。
 */
public record MessagePoints(long messageId, long points) {
}
