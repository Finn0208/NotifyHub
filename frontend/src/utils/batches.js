import { RECEIPT_WAIT_MS, canCancel } from './messages'

/** PROCESSING 也還沒送出，但不能取消。 */
const UNSENT_STATUSES = ['PENDING', 'PROCESSING', 'RETRY_WAIT']

export function totalOf({ statusCounts }) {
  return Object.values(statusCounts).reduce((sum, count) => sum + count, 0)
}

export function cancellableCount({ statusCounts }) {
  return Object.entries(statusCounts).reduce(
    (sum, [status, count]) => (canCancel({ status }) ? sum + count : sum),
    0,
  )
}

function hasUnsent({ statusCounts }) {
  return UNSENT_STATUSES.some((status) => statusCounts[status] > 0)
}

/**
 * 批次的回應沒有送出時間，因此從第一次看到全部都已送出時開始計時。
 * 又出現未送出的訊息時（例如手動重試）清除，之後重新起算。
 *
 * @param {number | null} since 先前的開始時間
 */
export function receiptWaitSince(batch, since) {
  return hasUnsent(batch) ? null : (since ?? Date.now())
}

/** 只剩 SENT 在等送達結果，且已超過 10 分鐘。 */
export function isBatchWaitingTooLong(batch, since) {
  return !hasUnsent(batch) && batch.statusCounts.SENT > 0 && Date.now() - since > RECEIPT_WAIT_MS
}

export function shouldAutoRefreshBatch(batch, since) {
  return hasUnsent(batch) || (batch.statusCounts.SENT > 0 && !isBatchWaitingTooLong(batch, since))
}
