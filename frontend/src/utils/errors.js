const MESSAGES = {
  VALIDATION_FAILED: '輸入的資料有誤，請檢查後再試一次。',
  UNAUTHENTICATED: '登入已失效，請重新登入。',
  INVALID_CREDENTIALS: 'Email 或密碼錯誤，或帳號暫時無法登入。',
  FORBIDDEN: '您沒有執行此操作的權限。',
  NOT_FOUND: '找不到資料。',
  INVALID_STATE: '目前的狀態不允許此操作。',
  VERSION_CONFLICT: '資料已被他人修改，請重新載入。',
  DUPLICATE_NAME: '名稱已被使用。',
  DUPLICATE_EMAIL: '此 Email 已被使用。',
  IDEMPOTENCY_CONFLICT: '相同的請求已送出，但內容不同。',
  INSUFFICIENT_QUOTA: '額度不足。',
  INVALID_RECIPIENTS: '收件人資料有誤。',
  MESSAGE_TOO_LONG: '內容過長，不可超過 5 段。',
  INTERNAL_ERROR: '系統發生錯誤，請稍後再試。',
  NETWORK_ERROR: '無法連線到伺服器，請檢查網路後再試。',
  SERVICE_UNAVAILABLE: '伺服器目前無法使用，請稍後再試。',
}

export function errorMessage(error) {
  return MESSAGES[error?.code] ?? '發生未預期的錯誤，請稍後再試。'
}

/**
 * 將錯誤分成各欄位的訊息與整張表單的訊息。
 * 同一欄位有多個錯誤時只顯示第一個；有任何錯誤無法對應到 fields 時，顯示整張表單的訊息。
 */
export function toFormErrors(error, fields) {
  const byField = {}
  let unmatched = !error?.errors?.length
  for (const { field, message } of error?.errors ?? []) {
    if (fields.includes(field)) byField[field] ??= message
    else unmatched = true
  }
  return { fields: byField, form: unmatched ? errorMessage(error) : null }
}
