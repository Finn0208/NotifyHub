import { request } from './client'

export function sendMessage(body, idempotencyKey) {
  return request('POST', '/messages', { body, idempotencyKey })
}

export function listMessages({ status, phone, batchId, from, to, page, size }) {
  const query = new URLSearchParams({ page, size })
  for (const [name, value] of Object.entries({ status, phone, batchId, from, to })) {
    if (value) query.set(name, value)
  }
  return request('GET', `/messages?${query}`)
}

export function getMessage(id) {
  return request('GET', `/messages/${id}`)
}

export function cancelMessage(id) {
  return request('POST', `/messages/${id}/cancel`)
}

export function retryMessage(id) {
  return request('POST', `/messages/${id}/retry`)
}
