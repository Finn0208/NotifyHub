import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import DatePicker from 'primevue/datepicker'
import { openApp, settle } from '@/testing/app'
import { button, click, fieldError, pageText, submitForm } from '@/testing/dom'
import { jsonResponse, me, problem, stubApi, tokenOf } from '@/testing/helpers'

// jsdom 沒有 canvas
vi.mock('chart.js/auto', () => ({ default: class {} }))
vi.mock('primevue/chart', () => ({
  default: { props: ['data'], template: '<div data-chart>{{ data.labels.join() }}</div>' },
}))

const stats = (overrides) => ({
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
const report = (items) => jsonResponse(200, { from: '', to: '', items })
const range = (from, to) => `from=${from}&to=${to}`
const OLD = range('2026-12-01', '2026-12-02')
const NEW = range('2026-12-03', '2026-12-04')

describe('報表', () => {
  let wrapper
  let router
  let auth
  let endpoints
  let fetchMock
  let saved

  beforeEach(() => {
    sessionStorage.clear()
    vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-12-31T16:00:00Z') })
    vi.stubGlobal('matchMedia', () => ({ addEventListener() {}, removeEventListener() {} }))
    saved = []
    URL.createObjectURL = vi.fn((blob) => {
      saved.push({ blob })
      return 'blob:x'
    })
    URL.revokeObjectURL = vi.fn()
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function () {
      saved.at(-1).name = this.download
    })
    endpoints = {
      'GET /me': jsonResponse(200, me('VIEWER')),
      [`GET /reports/daily?${OLD}`]: report([
        {
          date: '2026-12-01',
          ...stats({ created: 1234, accepted: 1050, delivered: 1000, deliveryRate: 0.9524 }),
        },
        { date: '2026-12-02', ...stats() },
      ]),
      [`GET /reports/templates?${OLD}`]: report([
        { templateId: 7, templateName: '舊模板', ...stats({ created: 1, deliveryRate: 0 }) },
      ]),
    }
    fetchMock = stubApi(endpoints)
  })

  afterEach(() => {
    wrapper?.unmount()
    vi.useRealTimers()
    vi.restoreAllMocks()
    vi.unstubAllGlobals()
    delete URL.createObjectURL
    delete URL.revokeObjectURL
  })

  const reportUrls = () =>
    fetchMock.mock.calls.map(([url]) => url).filter((url) => url.includes('/reports/'))
  const rows = () =>
    wrapper.findAll('tbody tr').map((row) => row.findAll('td').map((cell) => cell.text()))

  async function open(path = `/reports?${OLD}`) {
    ;({ wrapper, router, auth } = await openApp(path, 'token-1'))
  }

  async function go(query) {
    await router.push(`/reports?${query}`)
    await settle()
  }

  it('顯示 API 的數字，沒有送達率時為「—」，並註明以建立日期統計', async () => {
    await open()
    expect(rows()).toEqual([
      ['2026-12-01', '1,234', '1,050', '1,000', '0', '0', '0', '95.24%', '0'],
      ['2026-12-02', '0', '0', '0', '0', '0', '0', '—', '0'],
      ['舊模板', '1', '0', '0', '0', '0', '0', '0.00%', '0'],
    ])
    expect(wrapper.find('[data-chart]').text()).toBe('2026-12-01,2026-12-02')
    expect(pageText()).toContain('以訊息的建立日期統計')
    expect(pageText()).toContain('日期可能與額度明細的扣款時間不同')
  })

  it.each(['', '?from=2026-12-01', '?from=2026-02-30&to=2026-12-01'])(
    '網址「%s」使用台北的最近 7 天',
    async (query) => {
      await open(`/reports${query}`)
      expect(reportUrls()).toEqual([
        `/api/v1/reports/daily?${range('2026-12-26', '2027-01-01')}`,
        `/api/v1/reports/templates?${range('2026-12-26', '2027-01-01')}`,
      ])
    },
  )

  it.each([
    [range('2026-12-02', '2026-12-01'), '開始日期不可晚於結束日期'],
    [range('2026-12-31', '2027-04-02'), '最多查詢 92 天'],
  ])('%s：清除舊結果、不送出並停用 CSV', async (query, message) => {
    await open()
    fetchMock.mockClear()
    await go(query)
    expect(fieldError('from')).toBe(message)
    expect(reportUrls()).toEqual([])
    expect(wrapper.find('[data-chart]').exists()).toBe(false)
    expect(rows()).toEqual([])
    expect(button('下載 CSV').disabled).toBe(true)
  })

  it('日期不合法之前的讀取，較晚回來也不顯示', async () => {
    let respond
    endpoints[`GET /reports/daily?${NEW}`] = () => new Promise((resolve) => (respond = resolve))
    await open(`/reports?${NEW}`)
    await go(range('2026-12-02', '2026-12-01'))
    respond(report([{ date: '2026-12-03', ...stats({ created: 1 }) }]))
    await settle()
    expect(rows()).toEqual([])
  })

  it('讀取中與讀取失敗時都不顯示舊日期的結果，兩個區塊各自重試', async () => {
    let respond
    await open()
    endpoints[`GET /reports/daily?${NEW}`] = () => new Promise((resolve) => (respond = resolve))
    endpoints[`GET /reports/templates?${NEW}`] = report([])
    await go(NEW)
    expect(pageText()).toContain('載入中')
    expect(pageText()).toContain('這段期間沒有使用任何模板')
    expect(pageText()).not.toMatch(/2026-12-01|舊模板/)
    expect(wrapper.find('[data-chart]').exists()).toBe(false)

    respond(problem(500, 'INTERNAL_ERROR'))
    await settle()
    expect(pageText()).toContain('系統發生錯誤')
    expect(pageText()).not.toContain('2026-12-01')
    expect(wrapper.find('[data-chart]').exists()).toBe(false)

    endpoints[`GET /reports/daily?${NEW}`] = report([{ date: '2026-12-03', ...stats() }])
    await click('重新讀取')
    expect(pageText()).toContain('這段期間沒有建立訊息')
    expect(rows()[0][0]).toBe('2026-12-03')
    expect(reportUrls().filter((url) => url.includes(`templates?${NEW}`))).toHaveLength(1)
  })

  it('選擇日期後按查詢才套用', async () => {
    await open()
    const [from, to] = wrapper.findAllComponents(DatePicker)
    from.vm.$emit('update:modelValue', new Date(2026, 11, 3))
    to.vm.$emit('update:modelValue', new Date(2026, 11, 4))
    await settle()
    expect(rows()[0][0]).toBe('2026-12-01')
    await submitForm('form')
    expect(router.currentRoute.value.fullPath).toBe(`/reports?${NEW}`)
  })

  describe('CSV', () => {
    const CSV = `GET /reports/daily.csv?${OLD}`
    const csv = () =>
      new Response('\uFEFF日期', { headers: { 'Content-Type': 'text/csv;charset=UTF-8' } })

    it('以已套用的日期下載，帶 token 並保留 BOM，連按只下載一次', async () => {
      let respond
      endpoints[CSV] = () => new Promise((resolve) => (respond = resolve))
      await open()
      await click('下載 CSV')
      expect(button('下載 CSV').disabled).toBe(true)
      respond(csv())
      await settle()
      expect(saved).toHaveLength(1)
      expect(saved[0].name).toBe('daily-report_2026-12-01_2026-12-02.csv')
      expect(new Uint8Array(await saved[0].blob.arrayBuffer())[0]).toBe(0xef)
      expect(tokenOf(fetchMock.mock.calls.at(-1))).toBe('Bearer token-1')
      expect(button('下載 CSV').disabled).toBe(false)
    })

    it.each([
      ['沒有回應', () => Promise.reject(new TypeError('Failed to fetch')), '無法連線'],
      ['5xx', () => problem(500, 'INTERNAL_ERROR'), '系統發生錯誤'],
      ['不是 CSV', () => new Response('<html>'), '未預期的錯誤'],
    ])('%s時說明原因，不產生檔案也不重試', async (title, respond, message) => {
      endpoints[CSV] = respond
      await open()
      await click('下載 CSV')
      expect(pageText()).toContain('CSV 下載失敗')
      expect(pageText()).toContain(message)
      expect(saved).toEqual([])
      expect(reportUrls().filter((url) => url.includes('.csv'))).toHaveLength(1)
      expect(rows()).toHaveLength(3)
    })

    it('下載途中改查其他日期，失敗時仍提示，並說明是哪段日期', async () => {
      let respond
      endpoints[CSV] = () => new Promise((resolve) => (respond = resolve))
      await open()
      await click('下載 CSV')
      await go(NEW)
      respond(problem(500, 'INTERNAL_ERROR'))
      await settle()
      expect(pageText()).toContain('2026-12-01 至 2026-12-02 的 CSV 下載失敗')
      expect(saved).toEqual([])
    })

    it.each([
      ['離開畫面', () => router.push('/messages')],
      ['登出', () => auth.logout()],
    ])('下載途中%s就放棄', async (title, leave) => {
      let respond
      endpoints[CSV] = () => new Promise((resolve) => (respond = resolve))
      await open()
      await click('下載 CSV')
      await leave()
      await settle()
      respond(csv())
      await settle()
      expect(saved).toEqual([])
    })
  })
})
