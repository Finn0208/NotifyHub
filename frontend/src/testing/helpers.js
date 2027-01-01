import { vi } from 'vitest'

export const jsonResponse = (status, body) =>
  new Response(body === undefined ? null : JSON.stringify(body), { status })

export const problem = (status, code, errors) =>
  jsonResponse(status, { status, title: code, code, ...(errors && { errors }) })

export const me = (role = 'ADMIN') => ({
  id: 1,
  email: 'admin@example.com',
  name: '測試會員',
  role,
  status: 'ACTIVE',
  organizationName: '測試企業',
})

/**
 * 以「方法 路徑」對應回應，值為函式或 Response。沒有定義的請求直接視為網路錯誤。
 * 回傳的 mock 可檢查呼叫次數。
 */
export function stubApi(endpoints) {
  const fetchMock = vi.fn(async (url, options) => {
    const handler = endpoints[`${options.method} ${url.replace('/api/v1', '')}`]
    if (!handler) throw new TypeError('Failed to fetch')
    return typeof handler === 'function' ? handler(options) : handler.clone()
  })
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

export const callsTo = (fetchMock, endpoint) =>
  fetchMock.mock.calls.filter(
    ([url, options]) => `${options.method} ${url.replace('/api/v1', '')}` === endpoint,
  )

export const tokenOf = ([, options]) => options.headers.Authorization
