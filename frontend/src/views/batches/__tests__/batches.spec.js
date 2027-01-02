import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { useMessageFilterStore } from '@/stores/messageFilter'
import { openApp, settle } from '@/testing/app'
import { accept, button, click, confirmDialog, pageText } from '@/testing/dom'
import { callsTo, jsonResponse, me, problem, stubApi } from '@/testing/helpers'

const GET = 'GET /batches/301'
const CANCEL = 'POST /batches/301/cancel'
const LIST = 'GET /batches?page=0&size=20'
const STATUSES = [
  'PENDING',
  'PROCESSING',
  'RETRY_WAIT',
  'SENT',
  'DELIVERED',
  'UNDELIVERED',
  'FAILED',
  'CANCELLED',
]

const summary = {
  id: 301,
  name: '一月通知',
  templateId: 7,
  totalCount: 10,
  scheduledAt: null,
  createdAt: '2027-01-01T16:30:00Z',
  cancelledAt: null,
}
/** 其餘的數量都算在 DELIVERED，總和等於 totalCount。 */
function detail(counts, overrides) {
  const statusCounts = Object.fromEntries(STATUSES.map((status) => [status, counts[status] ?? 0]))
  const rest = Object.values(statusCounts).reduce((sum, count) => sum - count, 10)
  statusCounts.DELIVERED += rest
  return jsonResponse(200, { ...summary, statusCounts, ...overrides })
}

let wrapper
let router
let endpoints
let fetchMock

beforeEach(() => {
  vi.useFakeTimers({
    toFake: ['setTimeout', 'clearTimeout', 'Date'],
    now: new Date('2027-01-02T00:00:00Z'),
  })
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

const count = (endpoint) => callsTo(fetchMock, endpoint).length

describe('批次詳情', () => {
  let auth

  async function open(response) {
    endpoints[GET] = response
    ;({ wrapper, router, auth } = await openApp('/batches/301', 'token-1'))
  }

  async function wait(ms) {
    await vi.advanceTimersByTimeAsync(ms)
    await settle()
  }

  /** 讓時鐘前進，再觸發一次自動更新。 */
  async function readAfter(seconds) {
    vi.setSystemTime(Date.now() + (seconds - 5) * 1000)
    await wait(5000)
  }

  async function cancel() {
    await click('取消批次')
    await accept()
  }

  it('顯示各狀態數量，合計等於總數，左側選單標示批次紀錄', async () => {
    await open(detail({ PENDING: 1, SENT: 2, FAILED: 3 }))
    for (const text of ['一月通知', '驗證碼', '2027-01-02 00:30:00']) {
      expect(pageText()).toContain(text)
    }
    const items = wrapper.findAll('[aria-label="各狀態數量"] li').map((li) => li.text())
    expect(items).toEqual([
      '待發送1',
      '處理中0',
      '等待重試0',
      '已送出2',
      '已送達4',
      '未送達0',
      '失敗3',
      '已取消0',
      '合計10',
    ])
    expect(wrapper.findAll('.link.active').map((link) => link.text())).toEqual(['批次紀錄'])
  })

  it('查看該批訊息時帶 batchId，並清除先前的號碼篩選', async () => {
    await open(detail({ FAILED: 3 }))
    useMessageFilterStore().phone = '0900000001'
    endpoints['GET /messages?page=0&size=20&status=FAILED&batchId=301'] = jsonResponse(200, {
      items: [],
      totalItems: 0,
    })
    await wrapper.find('a[aria-label="查看失敗的訊息"]').trigger('click')
    await settle()
    expect(router.currentRoute.value.fullPath).toBe('/messages?status=FAILED&batchId=301')
    expect(pageText()).toContain('沒有訊息')
  })

  it.each([
    ['ADMIN', { PENDING: 1 }, true],
    ['OPERATOR', { RETRY_WAIT: 1 }, true],
    ['OPERATOR', { PROCESSING: 10 }, false],
    ['OPERATOR', { SENT: 1, FAILED: 1 }, false],
    ['VIEWER', { PENDING: 1 }, false],
  ])('%s 對 %o 能否取消：%s', async (role, counts, expected) => {
    endpoints['GET /me'] = jsonResponse(200, me(role))
    await open(detail(counts))
    expect(!!button('取消批次')).toBe(expected)
  })

  describe('自動更新', () => {
    it.each(['PENDING', 'PROCESSING', 'RETRY_WAIT'])(
      '有 %s 時繼續，全部到最終狀態時停止',
      async (status) => {
        await open(detail({ [status]: 1 }))
        await readAfter(900)
        expect(count(GET)).toBe(2)
        endpoints[GET] = detail({ FAILED: 1 })
        await wait(5000)
        await wait(60_000)
        expect(count(GET)).toBe(3)
      },
    )

    it('只剩 SENT 超過 10 分鐘後停止，可以手動重新整理', async () => {
      await open(detail({ SENT: 1 }))
      await readAfter(600)
      expect(count(GET)).toBe(2)
      expect(pageText()).toContain('自動更新')
      await wait(5000)
      expect(pageText()).toContain('已超過 10 分鐘')
      await wait(60_000)
      expect(count(GET)).toBe(3)
      await click('重新整理')
      expect(count(GET)).toBe(4)
      await wait(60_000)
      expect(count(GET)).toBe(4)
    })

    it.each(['PENDING', 'PROCESSING', 'RETRY_WAIT'])(
      '計時後又出現 %s 時清除，之後重新起算',
      async (status) => {
        await open(detail({ SENT: 1 }))
        await readAfter(500)
        endpoints[GET] = detail({ [status]: 1, SENT: 1 })
        await wait(5000)
        // 第 510 秒重新起算，到第 1110 秒仍要繼續
        endpoints[GET] = detail({ SENT: 2 })
        await wait(5000)
        await readAfter(600)
        expect(pageText()).toContain('每 5 秒自動更新')
        await wait(5000)
        expect(pageText()).toContain('已超過 10 分鐘')
      },
    )

    it('停止後手動重新整理，發現重試中的訊息時恢復更新', async () => {
      await open(detail({ FAILED: 1 }))
      await wait(60_000)
      expect(count(GET)).toBe(1)
      endpoints[GET] = detail({ PENDING: 1 })
      await click('重新整理')
      await wait(5000)
      expect(count(GET)).toBe(3)
    })

    it.each([
      ['離開畫面', () => router.push('/quota')],
      ['登出', () => auth.logout()],
    ])('%s後停止', async (title, leave) => {
      await open(detail({ PENDING: 1 }))
      await leave()
      await wait(60_000)
      expect(count(GET)).toBe(1)
    })

    it('找不到資料時停止，重新整理成功後恢復顯示', async () => {
      await open(problem(404, 'NOT_FOUND'))
      await wait(60_000)
      expect(count(GET)).toBe(1)
      endpoints[GET] = detail({})
      await click('重新整理')
      expect(pageText()).toContain('一月通知')
      expect(pageText()).not.toContain('找不到資料')
    })
  })

  it('取消前先確認，仍有處理中的訊息時繼續更新', async () => {
    await open(detail({ PENDING: 5, PROCESSING: 1 }))
    await click('取消批次')
    await click('返回')
    expect(count(CANCEL)).toBe(0)
    endpoints[CANCEL] = detail(
      { CANCELLED: 5, PROCESSING: 1 },
      { cancelledAt: '2027-01-02T00:00:00Z' },
    )
    await cancel()
    expect(count(CANCEL)).toBe(1)
    expect(pageText()).toContain('2027-01-02 08:00:00')
    expect(button('取消批次')).toBeUndefined()
    endpoints[GET] = detail({ CANCELLED: 5, RETRY_WAIT: 1 })
    await wait(5000)
    expect(button('取消批次')).toBeDefined()
  })

  it('沒有可取消的訊息時顯示原因並重新讀取', async () => {
    await open(detail({ PENDING: 1 }))
    endpoints[CANCEL] = problem(409, 'INVALID_STATE')
    endpoints[GET] = detail({ SENT: 1 })
    await cancel()
    expect(pageText()).toContain('已經沒有可以取消的訊息')
    expect(button('取消批次')).toBeUndefined()
    expect(count(GET)).toBe(2)
  })

  it('沒有收到回應時不重送，讀取成功前停用按鈕', async () => {
    await open(detail({ PENDING: 1 }))
    delete endpoints[GET]
    await cancel()
    expect(pageText()).toContain('沒有收到回應')
    expect(button('取消批次').disabled).toBe(true)
    endpoints[GET] = detail({ PENDING: 1 })
    await wait(5000)
    expect(button('取消批次').disabled).toBe(false)
    expect(count(CANCEL)).toBe(1)
  })

  it('換頁時關閉確認視窗', async () => {
    await open(detail({ PENDING: 1 }))
    await click('取消批次')
    await router.push('/quota')
    await settle()
    expect(confirmDialog()).toBeNull()
  })
})

describe('批次紀錄', () => {
  const pageOf = (items, totalItems = items.length) => jsonResponse(200, { items, totalItems })

  async function open(path = '/batches') {
    ;({ wrapper, router } = await openApp(path, 'token-1'))
  }

  it.each([
    ['ADMIN', true],
    ['OPERATOR', true],
    ['VIEWER', false],
  ])('%s 可以查看，能否新增：%s', async (role, expected) => {
    endpoints['GET /me'] = jsonResponse(200, me(role))
    endpoints[LIST] = pageOf([summary])
    await open()
    expect(wrapper.find('tbody').text()).toContain('一月通知')
    expect(wrapper.find('tbody a').attributes('href')).toBe('/batches/301')
    expect(!!button('新增批次')).toBe(expected)
  })

  it('不合法的頁碼改用第 1 頁，超出範圍時改到最後一頁', async () => {
    endpoints[LIST] = pageOf([summary], 21)
    endpoints['GET /batches?page=8&size=20'] = pageOf([], 21)
    endpoints['GET /batches?page=1&size=20'] = pageOf([{ ...summary, name: '最後一頁' }], 21)
    await open('/batches?page=x')
    expect(pageText()).toContain('一月通知')
    await router.push('/batches?page=9')
    await settle()
    expect(router.currentRoute.value.fullPath).toBe('/batches?page=2')
    expect(pageText()).toContain('最後一頁')
  })

  it('讀取失敗時可以重新讀取', async () => {
    await open()
    expect(pageText()).toContain('無法連線')
    endpoints[LIST] = pageOf([])
    await click('重新讀取')
    expect(pageText()).toContain('沒有批次')
  })
})
