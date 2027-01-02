import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import DatePicker from 'primevue/datepicker'
import { openApp, settle } from '@/testing/app'
import {
  accept,
  button,
  click,
  confirmDialog,
  field,
  fieldError,
  fill,
  pageText,
  submitForm,
} from '@/testing/dom'
import { callsTo, jsonResponse, me, problem, stubApi } from '@/testing/helpers'

const TOP_UP = 'POST /quota/top-ups'
const LIST = 'GET /quota/transactions?page=0&size=20'
const MAY_EXIST = '加值可能已入帳'
const REJECTED = '加值失敗，沒有入帳'
const PREVIOUS = '上一筆加值可能已入帳'

const transaction = (overrides) => ({
  id: 1,
  type: 'TOP_UP',
  points: 1000,
  messageId: null,
  note: null,
  createdAt: '2026-12-31T16:00:00Z',
  ...overrides,
})
const pageOf = (items, totalItems = items.length) =>
  jsonResponse(200, { items, page: 0, size: 20, totalItems })
const quota = (available, reserved = 0) => jsonResponse(200, { available, reserved })
const noResponse = () => Promise.reject(new TypeError('Failed to fetch'))

describe('額度', () => {
  let wrapper
  let router
  let auth
  let endpoints
  let fetchMock

  beforeEach(() => {
    sessionStorage.clear()
    vi.stubGlobal('matchMedia', () => ({ addEventListener() {}, removeEventListener() {} }))
    endpoints = {
      'GET /me': jsonResponse(200, me('ADMIN')),
      'GET /quota': quota(0),
      [LIST]: pageOf([]),
      [TOP_UP]: jsonResponse(201, transaction()),
    }
    fetchMock = stubApi(endpoints)
  })

  afterEach(() => {
    wrapper?.unmount()
    vi.unstubAllGlobals()
  })

  const calls = () => callsTo(fetchMock, TOP_UP)
  const keys = () => calls().map(([, options]) => options.headers['Idempotency-Key'])
  const body = (index) => JSON.parse(calls()[index][1].body)
  const submit = () => submitForm('#top-up')
  const balance = () => document.querySelector('[data-value="available"]')?.textContent
  const listUrls = () =>
    fetchMock.mock.calls.map(([url]) => url).filter((url) => url.includes('/quota/transactions'))

  async function open(path = '/quota') {
    ;({ wrapper, router, auth } = await openApp(path, 'token-1'))
  }

  async function openFilled(path) {
    await open(path)
    await fill({ points: '1000', note: ' 一月 ' })
  }

  /** 送出後還沒有回應就離開，回傳讓請求得到結果的函式。 */
  async function leaveWhileSending() {
    let respond
    endpoints[TOP_UP] = () => new Promise((resolve) => (respond = resolve))
    await submit()
    await router.push('/messages')
    await settle()
    return async (response) => {
      respond(response)
      await settle()
    }
  }

  describe('加值', () => {
    it('連按只送一次，成功後清空表單與篩選，餘額與明細立即更新', async () => {
      let respond
      endpoints['GET /quota/transactions?page=0&size=20&type=CAPTURE'] = pageOf([])
      endpoints[TOP_UP] = () => new Promise((resolve) => (respond = resolve))
      await openFilled('/quota?type=CAPTURE')
      expect(balance()).toBe('0')
      await submit()
      await submit()
      expect(calls()).toHaveLength(1)
      expect(button('加值').disabled).toBe(true)
      expect(keys()[0]).toMatch(/^[0-9a-f-]{36}$/)
      expect(body(0)).toEqual({ points: 1000, note: '一月' })

      endpoints['GET /quota'] = quota(1000)
      endpoints[LIST] = pageOf([transaction({ note: '一月' })])
      respond(jsonResponse(201, transaction()))
      await settle()
      expect(pageText()).toContain('已加值 1,000 點')
      expect(balance()).toBe('1,000')
      expect(router.currentRoute.value.fullPath).toBe('/quota')
      expect(wrapper.find('tbody tr').text()).toContain('2027-01-01 00:00')
      expect(wrapper.find('tbody tr').text()).toContain('一月')
      expect(field('points').value).toBe('')
    })

    it('沒有篩選時網址不變，也會重新讀取明細', async () => {
      await openFilled()
      await submit()
      expect(listUrls()).toHaveLength(2)
    })

    it.each(['', '0', '1.5', '-1', '1e3', '1000001', 'abc'])('點數「%s」不送出', async (points) => {
      await open()
      await fill({ points })
      await submit()
      expect(fieldError('points')).toBe('請輸入 1 至 1,000,000 的整數')
      expect(calls()).toHaveLength(0)
    })

    it('備註空白時不送出備註', async () => {
      await open()
      await fill({ points: '5', note: '  ' })
      await submit()
      expect(body(0)).toEqual({ points: 5 })
    })

    it('後端的錯誤標示在欄位', async () => {
      endpoints[TOP_UP] = problem(400, 'VALIDATION_FAILED', [{ field: 'note', message: '太長' }])
      await openFilled()
      await submit()
      expect(fieldError('note')).toBe('太長')
      expect(pageText()).not.toContain(PREVIOUS)
    })

    it('成功但餘額與明細讀取失敗時，說明已加值，重新讀取後消失', async () => {
      await openFilled()
      endpoints['GET /quota'] = problem(500, 'INTERNAL_ERROR')
      endpoints[LIST] = problem(500, 'INTERNAL_ERROR')
      await submit()
      expect(pageText()).toContain('已加值，但餘額讀取失敗')
      expect(pageText()).toContain('已加值，但明細讀取失敗')
      expect(balance()).toBeUndefined()

      endpoints['GET /quota'] = quota(1000)
      endpoints[LIST] = pageOf([transaction()])
      await click('重新讀取')
      await click('重新讀取')
      expect(pageText()).not.toContain('已加值，但')
      expect(balance()).toBe('1,000')
      // 之後一般的讀取失敗，不再說成已加值
      endpoints[LIST] = problem(500, 'INTERNAL_ERROR')
      await click('重新整理')
      expect(pageText()).toContain('系統發生錯誤')
      expect(pageText()).not.toContain('已加值，但')
    })

    it('加值前送出的讀取較晚成功時，不影響加值後的錯誤說明', async () => {
      const late = []
      endpoints['GET /quota'] = () => new Promise((resolve) => late.push(() => resolve(quota(0))))
      endpoints[LIST] = () => new Promise((resolve) => late.push(() => resolve(pageOf([]))))
      await openFilled()
      endpoints['GET /quota'] = problem(500, 'INTERNAL_ERROR')
      endpoints[LIST] = problem(500, 'INTERNAL_ERROR')
      await submit()
      late.forEach((respond) => respond())
      await settle()
      expect(pageText()).toContain('已加值，但餘額讀取失敗')
      expect(pageText()).toContain('已加值，但明細讀取失敗')
    })

    it('結果不明時重新讀取餘額與明細但不重送，內容沒變時沿用 key', async () => {
      endpoints[TOP_UP] = noResponse
      await openFilled()
      await submit()
      expect(pageText()).toContain(MAY_EXIST)
      expect(pageText()).toContain('異動明細')
      expect(wrapper.find('.top-up').text()).not.toContain('發送')
      expect(calls()).toHaveLength(1)
      expect(listUrls()).toHaveLength(2)
      expect(callsTo(fetchMock, 'GET /quota')).toHaveLength(2)
      await submit()
      expect(confirmDialog()).toBeNull()
      expect(keys()[1]).toBe(keys()[0])
    })

    it('結果不明後改了內容要先確認，才以新的 key 送出', async () => {
      endpoints[TOP_UP] = noResponse
      await openFilled()
      await submit()
      await fill({ points: '2000' })
      await submit()
      expect(confirmDialog().textContent).toContain(PREVIOUS)
      expect(calls()).toHaveLength(1)
      await accept()
      expect(keys()[1]).not.toBe(keys()[0])
    })

    it('IDEMPOTENCY_CONFLICT 提示查看明細，不換 key 重送', async () => {
      endpoints[TOP_UP] = problem(409, 'IDEMPOTENCY_CONFLICT')
      await openFilled()
      await submit()
      expect(pageText()).toContain('確認先前的加值是否已入帳')
      expect(calls()).toHaveLength(1)
    })

    it.each([
      ['被拒絕', () => problem(400, 'VALIDATION_FAILED'), REJECTED],
      ['沒有回應', noResponse, `${MAY_EXIST}沒有收到回應，請查看異動明細`],
      ['成功', () => jsonResponse(201, transaction()), '已加值 1,000 點'],
    ])('送出途中離開，之後%s，使用加值的文字', async (title, response, expected) => {
      await openFilled()
      const respond = await leaveWhileSending()
      await respond(response())
      const toast = document.querySelector('.p-toast').textContent
      expect(toast).toContain(expected)
      expect(toast).not.toMatch(/發送|建立/)
      expect(router.currentRoute.value.name).toBe('messages')
    })

    it('送出途中離開又回來，得知成功後重新讀取，保留篩選與正在輸入的內容', async () => {
      const filtered = 'GET /quota/transactions?page=0&size=20&type=TOP_UP'
      endpoints[filtered] = pageOf([])
      await openFilled()
      const respond = await leaveWhileSending()
      await router.push('/quota?type=TOP_UP')
      await settle()
      expect(pageText()).toContain(PREVIOUS)
      await fill({ points: '5' })

      endpoints['GET /quota'] = quota(1000)
      endpoints[filtered] = problem(500, 'INTERNAL_ERROR')
      await respond(jsonResponse(201, transaction()))
      expect(balance()).toBe('1,000')
      expect(pageText()).toContain('已加值，但明細讀取失敗')
      expect(pageText()).not.toContain(PREVIOUS)
      expect(field('points').value).toBe('5')

      endpoints[filtered] = pageOf([transaction({ note: '剛加值' })])
      await click('重新讀取')
      expect(wrapper.find('tbody tr').text()).toContain('剛加值')
      expect(router.currentRoute.value.fullPath).toBe('/quota?type=TOP_UP')
    })

    it('結果不明後重試並離開，被拒絕時仍提示可能已入帳', async () => {
      endpoints[TOP_UP] = noResponse
      await openFilled()
      await submit()
      const respond = await leaveWhileSending()
      await respond(problem(403, 'FORBIDDEN'))
      expect(pageText()).toContain(MAY_EXIST)
      expect(pageText()).not.toContain(REJECTED)
      await router.push('/quota')
      await settle()
      expect(pageText()).toContain(PREVIOUS)
    })

    it('登出後才被拒絕，不提示', async () => {
      await openFilled()
      const respond = await leaveWhileSending()
      auth.logout()
      await settle()
      await respond(problem(400, 'VALIDATION_FAILED'))
      expect(pageText()).not.toContain(REJECTED)
    })

    it('途中被降級時表單消失，仍說明原因', async () => {
      await openFilled()
      endpoints['GET /me'] = jsonResponse(200, me('VIEWER'))
      endpoints[TOP_UP] = problem(403, 'FORBIDDEN')
      await submit()
      expect(field('points')).toBeNull()
      expect(pageText()).toContain('您沒有執行此操作的權限')
      expect(pageText()).not.toContain(PREVIOUS)
    })

    it('結果不明後被降級，仍提示可能已入帳', async () => {
      endpoints[TOP_UP] = noResponse
      await openFilled()
      await submit()
      endpoints['GET /me'] = jsonResponse(200, me('OPERATOR'))
      endpoints[TOP_UP] = problem(403, 'FORBIDDEN')
      await submit()
      expect(field('points')).toBeNull()
      expect(pageText()).toContain(PREVIOUS)
    })
  })

  it.each([
    ['ADMIN', true],
    ['OPERATOR', false],
    ['VIEWER', false],
  ])('%s 看得到餘額與明細，看得到加值：%s', async (role, canTopUp) => {
    endpoints['GET /me'] = jsonResponse(200, me(role))
    endpoints['GET /quota'] = quota(1234, 56)
    endpoints[LIST] = pageOf([transaction()])
    await open()
    expect(balance()).toBe('1,234')
    expect(wrapper.findAll('tbody tr')).toHaveLength(1)
    expect(button('加值') !== undefined).toBe(canTopUp)
    expect(field('points') !== null).toBe(canTopUp)
  })

  describe('異動明細', () => {
    it('結束日期換算成隔天台北 0 點', async () => {
      await open('/quota?type=CAPTURE&from=2026-12-31&to=2026-12-31&page=2')
      const query = new URL(listUrls()[0], 'http://x').searchParams
      expect(Object.fromEntries(query)).toEqual({
        page: '1',
        size: '20',
        type: 'CAPTURE',
        from: '2026-12-31T00:00:00+08:00',
        to: '2027-01-01T00:00:00+08:00',
      })
    })

    it('不合法的條件改用預設值，開始晚於結束時不讀取', async () => {
      await open('/quota?type=X&from=2027-02-30&page=0')
      expect(listUrls()).toEqual(['/api/v1/quota/transactions?page=0&size=20'])
      await router.push('/quota?from=2027-01-02&to=2027-01-01')
      await settle()
      expect(fieldError('from')).toBe('開始日期不可晚於結束日期')
      expect(listUrls()).toHaveLength(1)
    })

    it.each([
      ['按「清除」', () => click('清除')],
      ['加值成功', () => submit()],
    ])('選了日期但還沒搜尋，%s時日期欄也清空', async (title, action) => {
      await openFilled()
      const dates = () => wrapper.findAllComponents(DatePicker).map((d) => d.props('modelValue'))
      for (const picker of wrapper.findAllComponents(DatePicker)) {
        picker.vm.$emit('update:modelValue', new Date(2026, 11, 3))
      }
      await settle()
      expect(dates()).toEqual([new Date(2026, 11, 3), new Date(2026, 11, 3)])
      await action()
      expect(dates()).toEqual([null, null])
      expect(listUrls()).toHaveLength(2)
    })

    it('頁碼超出範圍時改到最後一頁', async () => {
      endpoints['GET /quota/transactions?page=8&size=20'] = pageOf([], 1)
      endpoints[LIST] = pageOf([transaction()])
      await open('/quota?page=9')
      expect(router.currentRoute.value.fullPath).toBe('/quota')
      expect(wrapper.findAll('tbody tr')).toHaveLength(1)
    })

    it('換條件讀取中不顯示舊的明細，較晚回來的舊回應不覆蓋', async () => {
      let respondOld
      endpoints['GET /quota/transactions?page=0&size=20&type=RESERVE'] = () =>
        new Promise((resolve) => (respondOld = resolve))
      endpoints['GET /quota/transactions?page=0&size=20&type=RELEASE'] = pageOf([
        transaction({ type: 'RELEASE', note: '新的', messageId: 9 }),
      ])
      endpoints[LIST] = pageOf([transaction({ note: '最初' })])
      await open()
      await router.push('/quota?type=RESERVE')
      await settle()
      expect(pageText()).not.toContain('最初')
      await router.push('/quota?type=RELEASE')
      await settle()
      respondOld(pageOf([transaction({ note: '舊的' })]))
      await settle()
      expect(pageText()).toContain('新的')
      expect(pageText()).not.toContain('舊的')
      expect(wrapper.find('tbody a').attributes('href')).toBe('/messages/9')
    })
  })
})
