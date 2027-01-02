export const MESSAGE_STATUSES = {
  PENDING: { label: '待發送', severity: 'secondary' },
  PROCESSING: { label: '處理中', severity: 'info' },
  RETRY_WAIT: { label: '等待重試', severity: 'warn' },
  SENT: { label: '已送出', severity: 'info' },
  DELIVERED: { label: '已送達', severity: 'success' },
  UNDELIVERED: { label: '未送達', severity: 'danger' },
  FAILED: { label: '失敗', severity: 'danger' },
  CANCELLED: { label: '已取消', severity: 'secondary' },
}

export const ATTEMPT_RESULTS = {
  STARTED: { label: '處理中', severity: 'info' },
  ACCEPTED: { label: '供應商已接受', severity: 'success' },
  RETRYABLE_ERROR: { label: '暫時性錯誤', severity: 'warn' },
  PERMANENT_ERROR: { label: '永久性錯誤', severity: 'danger' },
  ABANDONED: { label: '逾時未完成', severity: 'warn' },
}

const FAILURE_REASONS = {
  TIMEOUT: '供應商逾時未回應',
  RATE_LIMITED: '超過供應商的發送速率',
  PROVIDER_UNAVAILABLE: '供應商暫時無法使用',
  INVALID_NUMBER: '號碼無效',
  CONTENT_REJECTED: '內容被供應商拒絕',
  PROVIDER_AUTH_FAILED: '供應商驗證失敗',
  ABANDONED: '背景程序逾時未完成',
}

const FINAL_STATUSES = ['DELIVERED', 'UNDELIVERED', 'FAILED', 'CANCELLED']
export const RECEIPT_WAIT_MS = 10 * 60 * 1000

export function failureReason(code) {
  return FAILURE_REASONS[code] ?? code
}

export function canCancel({ status }) {
  return status === 'PENDING' || status === 'RETRY_WAIT'
}

export function canRetry({ status }) {
  return status === 'FAILED'
}

/** SENT 還會等送達結果，但送出超過 10 分鐘後改由使用者重新整理。 */
export function isWaitingTooLong({ status, sentAt }) {
  return status === 'SENT' && Date.now() - Date.parse(sentAt) > RECEIPT_WAIT_MS
}

export function shouldAutoRefresh(message) {
  return !FINAL_STATUSES.includes(message.status) && !isWaitingTooLong(message)
}
