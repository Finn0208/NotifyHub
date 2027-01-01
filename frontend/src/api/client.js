const BASE_URL = '/api/v1'

/**
 * 所有失敗的請求都以此丟出。沒收到後端的 Problem Details 時，
 * code 為前端自訂的 NETWORK_ERROR、SERVICE_UNAVAILABLE 或 UNEXPECTED_RESPONSE。
 */
export class ApiError extends Error {
  constructor({ status = 0, code, errors = [] }) {
    super(code)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.errors = errors
  }
}

const noHandlers = {
  getToken: () => null,
  onUnauthenticated: () => {},
  onForbidden: () => {},
}

let handlers = noHandlers

/** 由 session.js 設定，避免 client 直接依賴登入狀態與路由。 */
export function configureClient(newHandlers) {
  handlers = { ...noHandlers, ...newHandlers }
}

/**
 * @param {object} [options]
 * @param {object} [options.body] 以 JSON 送出
 * @param {string} [options.idempotencyKey] 以相同的 key 重送時，後端不會重複建立
 * @param {boolean} [options.auth] 是否帶 token。登入與註冊不可帶，否則失效的 token 會先被後端拒絕
 * @param {boolean} [options.notifyForbidden] 讀取 /me 時設為 false，避免 FORBIDDEN 又觸發讀取 /me
 */
export async function request(method, path, options = {}) {
  const { body, idempotencyKey, auth = true, notifyForbidden = true } = options
  const token = auth ? handlers.getToken() : null
  const headers = { Accept: 'application/json' }
  if (token) headers.Authorization = `Bearer ${token}`
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  if (idempotencyKey) headers['Idempotency-Key'] = idempotencyKey

  let response
  let text
  try {
    response = await fetch(BASE_URL + path, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    })
    text = await response.text()
  } catch {
    throw new ApiError({ code: 'NETWORK_ERROR' })
  }

  const data = parseJson(text)
  if (response.ok) {
    if (data === undefined && text) {
      throw new ApiError({ status: response.status, code: 'UNEXPECTED_RESPONSE' })
    }
    return data ?? null
  }

  const error = toApiError(response.status, data)
  // 較晚回來的舊請求不可影響剛換上的新 token
  if (token && token === handlers.getToken()) {
    if (error.code === 'UNAUTHENTICATED') handlers.onUnauthenticated()
    if (error.code === 'FORBIDDEN' && notifyForbidden) handlers.onForbidden()
  }
  throw error
}

function parseJson(text) {
  try {
    return JSON.parse(text)
  } catch {
    return undefined
  }
}

function toApiError(status, data) {
  if (typeof data?.code === 'string') {
    return new ApiError({
      status,
      code: data.code,
      errors: Array.isArray(data.errors) ? data.errors : [],
    })
  }
  // 後端沒開時，開發代理會回沒有內容的 5xx
  return new ApiError({
    status,
    code: status >= 500 ? 'SERVICE_UNAVAILABLE' : 'UNEXPECTED_RESPONSE',
  })
}
