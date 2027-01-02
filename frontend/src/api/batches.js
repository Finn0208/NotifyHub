import { request } from './client'

export function createBatch(body, idempotencyKey) {
  return request('POST', '/batches', { body, idempotencyKey })
}

export function listBatches({ page, size }) {
  return request('GET', `/batches?${new URLSearchParams({ page, size })}`)
}

export function getBatch(id) {
  return request('GET', `/batches/${id}`)
}

export function cancelBatch(id) {
  return request('POST', `/batches/${id}/cancel`)
}
