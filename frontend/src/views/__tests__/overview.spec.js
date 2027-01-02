import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { openApp, settle } from '@/testing/app'
import { pageText } from '@/testing/dom'
import { callsTo, jsonResponse, me, problem, stubApi } from '@/testing/helpers'

// jsdom 沒有 canvas
vi.mock('chart.js/auto', () => ({ default: class {} }))
vi.mock('primevue/chart', () => ({
  default: { props: ['data'], template: '<div data-chart>{{ data.labels.length }}</div>' },
}))

const DAILY = 'GET /reports/daily?from=2026-12-25&to=2026-12-31'
const NEXT_DAILY = 'GET /reports/daily?from=2026-12-26&to=2027-01-01'
const MESSAGES = 'GET /messages?page=0&size=5'

const day = (date, overrides) => ({
  date,
  created: 0,
  accepted: 0,
  delivered: 0,
  undelivered: 0,
  failed: 0,
  cancelled: 0,
  deliveryRate: null,
  points: 0,
  ...overrides,
})
const daily = (items) => jsonResponse(200, { items })
const message = {
  id: 9001,
  status: 'DELIVERED',
  phone: '+886900000003',
  createdAt: '2026-12-31T02:00:00Z',
}

describe('總覽', () => {
  let wrapper
  let endpoints
  let fetchMock

  beforeEach(() => {
    sessionStorage.clear()
    // 台北 2026-12-31 23:59:59
    vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-12-31T15:59:59Z') })
    vi.stubGlobal('matchMedia', () => ({ addEventListener() {}, removeEventListener() {} }))
    endpoints = {
      'GET /me': jsonResponse(200, me('VIEWER')),
      'GET /quota': jsonResponse(200, { available: 1234, reserved: 5 }),
      [DAILY]: daily([
        day('2026-12-30', { created: 77 }),
        day('2026-12-31', { created: 42, accepted: 40, delivered: 39, deliveryRate: 0.975 }),
      ]),
      [MESSAGES]: jsonResponse(200, { items: [message], totalItems: 1 }),
    }
    fetchMock = stubApi(endpoints)
  })

  afterEach(() => {
    wrapper?.unmount()
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })

  const section = (name) => wrapper.find(`[data-section="${name}"]`)
  const textOf = (name) => section(name).text()

  async function open() {
    ;({ wrapper } = await openApp('/', 'token-1'))
  }

  async function retry(name) {
    await section(name).find('button').trigger('click')
    await settle()
  }

  it.each(['ADMIN', 'OPERATOR', 'VIEWER'])('%s 看得到全部區塊與日期', async (role) => {
    endpoints['GET /me'] = jsonResponse(200, me(role))
    await open()
    expect(textOf('quota')).toContain('1,234')
    expect(textOf('today')).toContain('今日（2026-12-31）')
    expect(textOf('today')).toContain('建立42')
    expect(textOf('today')).toContain('97.50%')
    expect(textOf('today')).not.toContain('77')
    expect(textOf('week')).toContain('2026-12-25 至 2026-12-31')
    expect(section('week').find('[data-chart]').exists()).toBe(true)
    expect(textOf('messages')).toContain('2026-12-31 10:00')
    expect(callsTo(fetchMock, DAILY)).toHaveLength(1)
  })

  it('讀取期間跨過午夜，今日與最近 7 天仍是同一個日期；重新讀取後一起更新', async () => {
    let respond
    endpoints[DAILY] = () => new Promise((resolve) => (respond = resolve))
    await open()
    vi.setSystemTime(new Date('2026-12-31T16:00:01Z'))
    respond(daily([day('2026-12-31', { created: 42 })]))
    await settle()
    expect(textOf('today')).toContain('今日（2026-12-31）')
    expect(textOf('today')).toContain('建立42')
    expect(textOf('week')).toContain('至 2026-12-31')
  })

  it('跨過午夜後重試，兩個區塊一起換成新的日期', async () => {
    endpoints[DAILY] = problem(500, 'INTERNAL_ERROR')
    endpoints[NEXT_DAILY] = daily([day('2027-01-01', { created: 3 })])
    await open()
    vi.setSystemTime(new Date('2026-12-31T16:00:01Z'))
    await retry('week')
    expect(textOf('today')).toContain('今日（2027-01-01）')
    expect(textOf('today')).toContain('建立3')
    expect(textOf('week')).toContain('2026-12-26 至 2027-01-01')
  })

  it('新註冊的企業顯示空白狀態，不像讀取錯誤', async () => {
    endpoints['GET /quota'] = jsonResponse(200, { available: 0, reserved: 0 })
    endpoints[DAILY] = daily([day('2026-12-30'), day('2026-12-31')])
    endpoints[MESSAGES] = jsonResponse(200, { items: [], totalItems: 0 })
    await open()
    expect(textOf('quota')).toContain('目前沒有點數')
    expect(textOf('today')).toContain('今天還沒有建立訊息')
    expect(textOf('week')).toContain('最近 7 天還沒有建立訊息')
    expect(textOf('messages')).toContain('還沒有訊息')
    expect(section('week').find('[data-chart]').exists()).toBe(false)
    expect(pageText()).not.toContain('重新讀取')
    expect(pageText()).not.toContain('錯誤')
  })

  it.each([
    ['GET /quota', ['quota'], ['today', 'week', 'messages']],
    [DAILY, ['today', 'week'], ['quota', 'messages']],
    [MESSAGES, ['messages'], ['quota', 'today', 'week']],
  ])('%s 失敗時只影響對應的區塊，可以單獨重試', async (endpoint, failed, others) => {
    const success = endpoints[endpoint]
    endpoints[endpoint] = problem(500, 'INTERNAL_ERROR')
    await open()
    for (const name of failed) {
      expect(textOf(name)).toContain('系統發生錯誤')
      // 不顯示成 0，也不顯示成沒有資料
      expect(section(name).find('dd').exists()).toBe(false)
      expect(textOf(name)).not.toContain('還沒有')
    }
    for (const name of others) expect(textOf(name)).not.toContain('系統發生錯誤')

    endpoints[endpoint] = success
    const before = fetchMock.mock.calls.length
    await retry(failed[0])
    expect(pageText()).not.toContain('系統發生錯誤')
    expect(fetchMock.mock.calls).toHaveLength(before + 1)
  })
})
