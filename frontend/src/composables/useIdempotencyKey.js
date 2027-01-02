/** 沒有收到後端明確的回應，請求可能已經成功。 */
export function isUnknownOutcome(error) {
  return (
    error.code === 'NETWORK_ERROR' || error.code === 'UNEXPECTED_RESPONSE' || error.status >= 500
  )
}

/**
 * 管理 Idempotency-Key：內容與先前未成功的請求相同時沿用，不同才換新的。
 * 只存在記憶體，重新整理或離開畫面就會遺失。
 */
export function useIdempotencyKey() {
  /** 最近一次送出的請求。 */
  let last = null
  /** 結果不明、可能已經成功的請求，以內容為鍵。 */
  const unresolved = new Map()

  /** 有結果不明的請求，且使用者尚未確認。 */
  function hasUnresolved() {
    return [...unresolved.values()].some((request) => !request.acknowledged)
  }

  /**
   * 最近一次失敗後，仍無法證明以這個 key 沒有建立過。
   * 使用者確認過也一樣，那只代表願意繼續，不代表先前沒有成功。
   */
  function mayHaveSucceeded() {
    return last !== null && unresolved.has(last.content)
  }

  /**
   * 送出後會另外建立一筆，而先前的請求可能已經成功。沿用 key 重試不會重複建立，因此不需確認。
   *
   * @param {boolean} [keyLost] 有先前離開畫面、key 已遺失的請求
   */
  function needsConfirmation(body, keyLost = false) {
    if (unresolved.has(JSON.stringify(body))) return false
    return keyLost || hasUnresolved()
  }

  function acknowledge() {
    unresolved.forEach((request) => (request.acknowledged = true))
  }

  function keyFor(body) {
    const content = JSON.stringify(body)
    if (last?.content !== content) {
      last = unresolved.get(content) ?? { content, key: crypto.randomUUID(), acknowledged: false }
    }
    return last.key
  }

  function succeeded() {
    last = null
    unresolved.clear()
  }

  function failed(error) {
    if (isUnknownOutcome(error) || error.code === 'IDEMPOTENCY_CONFLICT') {
      last.acknowledged = false
      unresolved.set(last.content, last)
    } else if (error.status !== 401 && error.status !== 403) {
      // 後端先查 key 才檢查內容，因此被拒絕代表沒有以這個 key 建立過。權限則更早檢查，無法確定
      unresolved.delete(last.content)
    }
  }

  return {
    keyFor,
    succeeded,
    failed,
    hasUnresolved,
    mayHaveSucceeded,
    needsConfirmation,
    acknowledge,
  }
}
