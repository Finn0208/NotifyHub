import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError, configureClient, request } from '../client'
import { jsonResponse, problem, stubApi, tokenOf } from '@/testing/helpers'

describe('request', () => {
  let token
  const onUnauthenticated = vi.fn(() => {
    token = null
  })
  const onForbidden = vi.fn()

  beforeEach(() => {
    token = 'token-1'
    vi.clearAllMocks()
    configureClient({ getToken: () => token, onUnauthenticated, onForbidden })
  })

  afterEach(() => vi.unstubAllGlobals())

  it('帶上 token 並以 JSON 送出', async () => {
    const fetchMock = stubApi({ 'POST /things': jsonResponse(200, { id: 1 }) })

    await expect(request('POST', '/things', { body: { a: 1 } })).resolves.toEqual({ id: 1 })

    expect(tokenOf(fetchMock.mock.calls[0])).toBe('Bearer token-1')
    expect(fetchMock.mock.calls[0][1].body).toBe('{"a":1}')
  })

  it('auth 為 false 時不帶 token，401 也不影響登入狀態', async () => {
    const fetchMock = stubApi({ 'POST /auth/login': problem(401, 'UNAUTHENTICATED') })

    await expect(request('POST', '/auth/login', { auth: false })).rejects.toThrow(ApiError)

    expect(tokenOf(fetchMock.mock.calls[0])).toBeUndefined()
    expect(onUnauthenticated).not.toHaveBeenCalled()
  })

  it('204 沒有內容時回傳 null', async () => {
    stubApi({ 'PUT /x': jsonResponse(204) })
    await expect(request('PUT', '/x')).resolves.toBeNull()
  })

  it('保留 code 與 errors', async () => {
    const errors = [{ field: 'email', message: '格式錯誤' }]
    stubApi({ 'GET /x': problem(400, 'VALIDATION_FAILED', errors) })

    await expect(request('GET', '/x')).rejects.toMatchObject({
      status: 400,
      code: 'VALIDATION_FAILED',
      errors,
    })
  })

  it.each([
    [500, '', 'SERVICE_UNAVAILABLE'],
    [502, '<html>', 'SERVICE_UNAVAILABLE'],
    [401, '<html>', 'UNEXPECTED_RESPONSE'],
    [200, '<html>', 'UNEXPECTED_RESPONSE'],
  ])('不是 Problem Details 的 %i 回應', async (status, body, code) => {
    stubApi({ 'GET /x': () => new Response(body, { status }) })

    await expect(request('GET', '/x')).rejects.toMatchObject({ status, code, errors: [] })
    expect(onUnauthenticated).not.toHaveBeenCalled()
  })

  it('網路中斷', async () => {
    stubApi({})
    await expect(request('GET', '/x')).rejects.toMatchObject({ status: 0, code: 'NETWORK_ERROR' })
    expect(onUnauthenticated).not.toHaveBeenCalled()
  })

  it('同時多個 UNAUTHENTICATED 只通知一次', async () => {
    stubApi({ 'GET /x': problem(401, 'UNAUTHENTICATED') })

    await Promise.allSettled([request('GET', '/x'), request('GET', '/x'), request('GET', '/x')])

    expect(onUnauthenticated).toHaveBeenCalledTimes(1)
  })

  it('INVALID_CREDENTIALS 不視為 token 失效', async () => {
    stubApi({ 'GET /x': problem(401, 'INVALID_CREDENTIALS') })
    await expect(request('GET', '/x')).rejects.toMatchObject({ code: 'INVALID_CREDENTIALS' })
    expect(onUnauthenticated).not.toHaveBeenCalled()
  })

  it.each(['UNAUTHENTICATED', 'FORBIDDEN'])('忽略舊 token 較晚收到的 %s', async (code) => {
    stubApi({
      'GET /x': () => {
        token = 'token-2'
        return problem(401, code)
      },
    })

    await expect(request('GET', '/x')).rejects.toMatchObject({ code })

    expect(onUnauthenticated).not.toHaveBeenCalled()
    expect(onForbidden).not.toHaveBeenCalled()
    expect(token).toBe('token-2')
  })

  it('FORBIDDEN 會通知，notifyForbidden 為 false 時不通知', async () => {
    stubApi({ 'GET /x': problem(403, 'FORBIDDEN') })

    await expect(request('GET', '/x')).rejects.toMatchObject({ code: 'FORBIDDEN' })
    expect(onForbidden).toHaveBeenCalledTimes(1)

    await expect(request('GET', '/x', { notifyForbidden: false })).rejects.toThrow('FORBIDDEN')
    expect(onForbidden).toHaveBeenCalledTimes(1)
  })
})
