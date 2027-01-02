import { request } from './client'

export function getQuota() {
  return request('GET', '/quota')
}

export function topUp(body, idempotencyKey) {
  return request('POST', '/quota/top-ups', { body, idempotencyKey })
}

export function listQuotaTransactions({ type, from, to, page, size }) {
  const query = new URLSearchParams({ page, size })
  for (const [name, value] of Object.entries({ type, from, to })) {
    if (value) query.set(name, value)
  }
  return request('GET', `/quota/transactions?${query}`)
}
