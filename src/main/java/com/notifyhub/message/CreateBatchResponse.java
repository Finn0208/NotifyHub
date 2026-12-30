package com.notifyhub.message;

/**
 * @param reservedPoints 建立時預扣的點數，重送時也回傳相同的值
 */
record CreateBatchResponse(long id, int totalCount, long reservedPoints) {
}
