import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { openApp, settle } from '@/testing/app'
import { accept, button, click, confirmDialog, pageText } from '@/testing/dom'
import { callsTo, jsonResponse, me, problem, stubApi } from '@/testing/helpers'

const GET = 'GET /messages/9001'
const CANCEL = 'POST /messages/9001/cancel'
const RETRY = 'POST /messages/9001/retry'
const NOW = '2027-01-02T00:00:00Z'

const message = (status, overrides) => ({
  id: 9001,
  templateId: 7,
  status,
  phone: '+886900000003',
  content: '您的驗證碼為 1234',
  encoding: 'UCS2',
  segments: 1,
  attemptCount: 0,
  lastErrorCode: null,
  scheduledAt: null,
  createdAt: '2027-01-01T23:59:00Z',
  sentAt: null,
  completedAt: null,
  attempts: [],
  ...overrides,
})
const ok = (...args) => jsonResponse(200, message(...args))

describe('訊息詳情', () => {
  let wrapper
  let router
  let auth
  let endpoints
  let fetchMock

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'Date'], now: new Date(NOW) })
    sessionStorage.clear()
    vi.stubGlobal('matchMedia', () => ({ addEventListener() {}, removeEventListener() {} }))
    endpoints = {
      'GET /me': jsonResponse(200, me('OPERATOR')),
      'GET /templates/7': jsonResponse(200, { id: 7, name: '驗證碼' }),
    }
    fetchMock = stubApi(endpoints)
  })

  afterEach(() => {
    wrapper?.unmount()
    vi.unstubAllGlobals()
    vi.useRealTimers()
  })

  async function open(response) {
    endpoints[GET] = response
    ;({ wrapper, router, auth } = await openApp('/messages/9001', 'token-1'))
  }

  const reads = () => callsTo(fetchMock, GET).length
  const count = (endpoint) => callsTo(fetchMock, endpoint).length

  async function wait(ms) {
    await vi.advanceTimersByTimeAsync(ms)
    await settle()
  }

  it('顯示內容與嘗試紀錄，左側選單標示訊息紀錄', async () => {
    const attempt = (attemptNo, result, errorCode, second) => ({
      attemptNo,
      result,
      errorCode,
      startedAt: `2027-01-01T16:00:0${second}Z`,
      finishedAt: `2027-01-01T16:00:0${second + 1}Z`,
    })
    await open(
      ok('DELIVERED', {
        attemptCount: 3,
        attempts: [
          attempt(1, 'RETRYABLE_ERROR', 'PROVIDER_UNAVAILABLE', 1),
          attempt(2, 'RETRYABLE_ERROR', 'PROVIDER_UNAVAILABLE', 3),
          attempt(3, 'ACCEPTED', null, 5),
        ],
      }),
    )
    for (const text of ['您的驗證碼為 1234', '+886900000003', '驗證碼', '已送達']) {
      expect(pageText()).toContain(text)
    }
    const timeline = wrapper.find('[aria-label="嘗試紀錄"]').text()
    expect(timeline.match(/暫時性錯誤/g)).toHaveLength(2)
    expect(timeline).toContain('供應商已接受')
    expect(timeline).toContain('2027-01-02 00:00:03')
    expect(wrapper.findAll('.link.active').map((link) => link.text())).toEqual(['訊息紀錄'])
  })

  it.each([
    ['ADMIN', 'PENDING', '取消發送'],
    ['OPERATOR', 'RETRY_WAIT', '取消發送'],
    ['OPERATOR', 'FAILED', '重試'],
    ['ADMIN', 'PROCESSING', null],
    ['OPERATOR', 'SENT', null],
    ['OPERATOR', 'CANCELLED', null],
    ['VIEWER', 'PENDING', null],
    ['VIEWER', 'FAILED', null],
  ])('%s 對 %s 的按鈕：%s', async (role, status, expected) => {
    endpoints['GET /me'] = jsonResponse(200, me(role))
    await open(ok(status, { sentAt: NOW }))
    expect(['取消發送', '重試'].filter((label) => button(label))).toEqual(
      expected ? [expected] : [],
    )
  })

  describe('自動更新', () => {
    it('每 5 秒更新，到最終狀態停止', async () => {
      await open(ok('PROCESSING'))
      endpoints[GET] = ok('DELIVERED')
      await wait(5000)
      expect(pageText()).toContain('已送達')
      await wait(60_000)
      expect(reads()).toBe(2)
    })

    it('離開畫面後停止', async () => {
      await open(ok('PENDING'))
      await router.push('/quota')
      await wait(60_000)
      expect(reads()).toBe(1)
    })

    it('登出後停止', async () => {
      await open(ok('PENDING'))
      auth.logout()
      await wait(60_000)
      expect(reads()).toBe(1)
    })

    it('SENT 送出超過 10 分鐘後停止，可以手動重新整理', async () => {
      await open(ok('SENT', { sentAt: '2027-01-01T23:50:04Z' }))
      expect(pageText()).toContain('自動更新')
      await wait(5000)
      expect(pageText()).toContain('送出已超過 10 分鐘')
      await wait(60_000)
      expect(reads()).toBe(2)
      await click('重新整理')
      expect(reads()).toBe(3)
    })

    it('暫時讀取失敗時保留資料並繼續，找不到資料時停止', async () => {
      await open(ok('PENDING'))
      delete endpoints[GET]
      await wait(5000)
      expect(pageText()).toContain('無法連線')
      expect(pageText()).toContain('您的驗證碼為 1234')
      endpoints[GET] = problem(404, 'NOT_FOUND')
      await wait(5000)
      expect(pageText()).toContain('找不到資料')
      await wait(60_000)
      expect(reads()).toBe(3)
    })
  })

  it('找不到資料後重新整理成功，恢復顯示內容', async () => {
    await open(ok('DELIVERED'))
    endpoints[GET] = problem(404, 'NOT_FOUND')
    await click('重新整理')
    expect(pageText()).not.toContain('您的驗證碼為 1234')
    endpoints[GET] = ok('DELIVERED')
    await click('重新整理')
    expect(pageText()).toContain('您的驗證碼為 1234')
    expect(pageText()).not.toContain('找不到資料')
  })

  it('取消前先確認，較早送出的讀取不覆蓋結果', async () => {
    await open(ok('PENDING'))
    let respondOld
    endpoints[GET] = () => new Promise((resolve) => (respondOld = resolve))
    await wait(5000)
    endpoints[CANCEL] = ok('CANCELLED')
    await click('取消發送')
    await click('返回')
    expect(count(CANCEL)).toBe(0)
    await click('取消發送')
    await accept()
    respondOld(ok('PENDING'))
    await settle()
    expect(pageText()).toContain('已取消')
    expect(button('取消發送')).toBeUndefined()
    expect(count(CANCEL)).toBe(1)
  })

  it('換頁時關閉取消的確認視窗', async () => {
    await open(ok('PENDING'))
    await click('取消發送')
    await router.push('/quota')
    await settle()
    expect(confirmDialog()).toBeNull()
  })

  it('重試成功後重新開始自動更新，連按只送一次', async () => {
    await open(ok('FAILED'))
    await wait(60_000)
    expect(reads()).toBe(1)
    let respond
    endpoints[RETRY] = () => new Promise((resolve) => (respond = resolve))
    await click('重試')
    wrapper.findAll('.status button').forEach((b) => b.element.click())
    respond(ok('PENDING'))
    await settle()
    expect(count(RETRY)).toBe(1)
    endpoints[GET] = ok('DELIVERED')
    await wait(5000)
    expect(pageText()).toContain('已送達')
  })

  const cancel = async () => {
    await click('取消發送')
    await accept()
  }
  const retry = () => click('重試')

  it.each([
    ['取消', 'PENDING', CANCEL, cancel, '無法取消', 'PROCESSING', '處理中'],
    ['重試', 'FAILED', RETRY, retry, '無法重試', 'PENDING', '待發送'],
  ])(
    '%s收到 INVALID_STATE 時顯示原因並重新讀取',
    async (name, status, endpoint, operate, reason, latest, label) => {
      await open(ok(status))
      endpoints[endpoint] = problem(409, 'INVALID_STATE')
      endpoints[GET] = ok(latest)
      await operate()
      expect(pageText()).toContain(reason)
      expect(wrapper.find('.status').text()).toContain(label)
      expect(reads()).toBe(2)
    },
  )

  it.each([
    ['取消', 'PENDING', CANCEL, cancel, '取消發送', 'CANCELLED'],
    ['重試', 'FAILED', RETRY, retry, '重試', 'PENDING'],
  ])(
    '%s沒有收到回應時不重送，讀取成功前停用按鈕',
    async (name, status, endpoint, operate, label, latest) => {
      await open(ok(status))
      delete endpoints[GET]
      await operate()
      expect(pageText()).toContain('沒有收到回應')
      expect(button(label).disabled).toBe(true)
      button(label).click()
      await settle()
      expect(confirmDialog()).toBeNull()

      // FAILED 原本不會自動更新，此時也要繼續讀取
      endpoints[GET] = ok(latest)
      await wait(5000)
      expect(button(label)?.disabled ?? false).toBe(false)
      expect(wrapper.find('.status').text()).toContain(latest === 'CANCELLED' ? '已取消' : '待發送')
      expect(count(endpoint)).toBe(1)
    },
  )

  it('沒有收到回應但狀態沒變時，讀取成功後可以再操作', async () => {
    await open(ok('FAILED'))
    await retry()
    expect(reads()).toBe(2)
    expect(button('重試').disabled).toBe(false)
    expect(count(RETRY)).toBe(1)
  })

  it('重試時額度不足，維持失敗', async () => {
    await open(ok('FAILED'))
    endpoints[RETRY] = problem(422, 'INSUFFICIENT_QUOTA')
    await retry()
    expect(pageText()).toContain('額度不足')
    expect(button('重試').disabled).toBe(false)
  })

  it('操作時被降為 VIEWER，按鈕消失', async () => {
    await open(ok('FAILED'))
    endpoints[RETRY] = problem(403, 'FORBIDDEN')
    endpoints['GET /me'] = jsonResponse(200, me('VIEWER'))
    await retry()
    expect(pageText()).toContain('沒有執行此操作的權限')
    expect(button('重試')).toBeUndefined()
  })
})
