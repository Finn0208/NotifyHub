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
  const { response, content } = await send(method, path, options, (response) => response.text())
  const data = parseJson(content)
  if (data === undefined && content) {
    throw new ApiError({ status: response.status, code: 'UNEXPECTED_RESPONSE' })
  }
  return data ?? null
}

/**
 * 取得檔案，錯誤與 request 相同。以 Blob 保留原始內容：text() 會去掉 BOM，Excel 開啟 CSV 就會亂碼。
 *
 * @param {string} type 預期的 Content-Type，不符時視為錯誤，避免把錯誤頁面存成檔案
 */
export async function download(path, type) {
  const { response, content } = await send(
    'GET',
    path,
    { accept: `${type}, application/json` },
    (response) => response.blob(),
  )
  if (!response.headers.get('Content-Type')?.startsWith(type)) {
    throw new ApiError({ status: response.status, code: 'UNEXPECTED_RESPONSE' })
  }
  return content
}

async function send(method, path, options, read) {
  const {
    body,
    idempotencyKey,
    auth = true,
    notifyForbidden = true,
    accept = 'application/json',
  } = options
  const token = auth ? handlers.getToken() : null
  const headers = { Accept: accept }
  if (token) headers.Authorization = `Bearer ${token}`
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  if (idempotencyKey) headers['Idempotency-Key'] = idempotencyKey

  let response
  let content
  try {
    response = await fetch(BASE_URL + path, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    })
    content = await (response.ok ? read(response) : response.text())
  } catch {
    throw new ApiError({ code: 'NETWORK_ERROR' })
  }

  if (response.ok) return { response, content }

  const error = toApiError(response.status, parseJson(content))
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
