import { beforeEach, describe, expect, it } from 'vitest'
import { ApiError } from '@/api/client'
import { useIdempotencyKey } from '../useIdempotencyKey'

const A = { phone: '0900000001' }
const B = { phone: '0900000002' }
const error = (status, code) => new ApiError({ status, code })

describe('useIdempotencyKey', () => {
  let keys
  beforeEach(() => (keys = useIdempotencyKey()))

  it.each([
    [0, 'NETWORK_ERROR'],
    [500, 'INTERNAL_ERROR'],
    [502, 'SERVICE_UNAVAILABLE'],
    [202, 'UNEXPECTED_RESPONSE'],
    [409, 'IDEMPOTENCY_CONFLICT'],
    [422, 'INSUFFICIENT_QUOTA'],
  ])('%s %s 後以相同內容重試時沿用', (status, code) => {
    const key = keys.keyFor(A)
    keys.failed(error(status, code))
    expect(keys.needsConfirmation({ ...A })).toBe(false)
    expect(keys.keyFor({ ...A })).toBe(key)
  })

  it('內容改變或成功後換新的', () => {
    const first = keys.keyFor(A)
    const second = keys.keyFor(B)
    expect(second).not.toBe(first)
    keys.succeeded()
    expect(keys.keyFor(B)).not.toBe(second)
  })

  it('結果不明時改變內容要確認，確認後不再詢問', () => {
    keys.keyFor(A)
    keys.failed(error(0, 'NETWORK_ERROR'))
    expect(keys.needsConfirmation(B)).toBe(true)
    keys.acknowledge()
    expect(keys.needsConfirmation(B)).toBe(false)
  })

  it('改送其他內容被拒絕後改回原內容，仍沿用原本的 key', () => {
    const key = keys.keyFor(A)
    keys.failed(error(0, 'NETWORK_ERROR'))
    keys.acknowledge()
    keys.keyFor(B)
    keys.failed(error(422, 'INVALID_RECIPIENTS'))
    expect(keys.needsConfirmation(A)).toBe(false)
    expect(keys.keyFor(A)).toBe(key)
  })

  it.each([
    [422, 'INSUFFICIENT_QUOTA', false],
    [401, 'UNAUTHENTICATED', true],
    [403, 'FORBIDDEN', true],
    [409, 'IDEMPOTENCY_CONFLICT', true],
  ])('結果不明後重試得到 %s %s，改變內容是否要確認：%s', (status, code, expected) => {
    keys.keyFor(A)
    keys.failed(error(0, 'NETWORK_ERROR'))
    keys.keyFor(A)
    keys.failed(error(status, code))
    expect(keys.needsConfirmation(B)).toBe(expected)
    expect(keys.hasUnresolved()).toBe(expected)
  })

  it.each([
    [401, 'UNAUTHENTICATED'],
    [403, 'FORBIDDEN'],
  ])('第一次送出就收到 %s %s，代表沒有建立', (status, code) => {
    keys.keyFor(A)
    keys.failed(error(status, code))
    expect(keys.hasUnresolved()).toBe(false)
  })

  it.each([
    [422, 'INSUFFICIENT_QUOTA', false],
    [403, 'FORBIDDEN', true],
    [409, 'IDEMPOTENCY_CONFLICT', true],
  ])('結果不明並確認過，重試得到 %s %s，仍可能已成功：%s', (status, code, expected) => {
    keys.keyFor(A)
    keys.failed(error(0, 'NETWORK_ERROR'))
    keys.acknowledge()
    keys.keyFor(A)
    keys.failed(error(status, code))
    expect(keys.mayHaveSucceeded()).toBe(expected)
  })

  it('改送其他內容被拒絕時，只看這次的 key', () => {
    keys.keyFor(A)
    keys.failed(error(0, 'NETWORK_ERROR'))
    keys.acknowledge()
    keys.keyFor(B)
    keys.failed(error(403, 'FORBIDDEN'))
    expect(keys.mayHaveSucceeded()).toBe(false)
  })

  it('key 已遺失時要確認，沿用 key 重試則不用', () => {
    expect(keys.needsConfirmation(A, true)).toBe(true)
    keys.keyFor(A)
    keys.failed(error(0, 'NETWORK_ERROR'))
    expect(keys.needsConfirmation(A, true)).toBe(false)
  })
})
