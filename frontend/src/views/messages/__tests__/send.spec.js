import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import DatePicker from 'primevue/datepicker'
import Select from 'primevue/select'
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

const TEMPLATES = 'GET /templates?page=0&size=100&status=ACTIVE'
const SEND = 'POST /messages'
const MAY_EXIST = '訊息可能已建立'
const REJECTED = '發送失敗，沒有建立'

const template = (overrides) => ({
  id: 7,
  name: '驗證碼',
  content: '您的驗證碼為 {{code}}',
  variables: ['code'],
  status: 'ACTIVE',
  version: 1,
  ...overrides,
})
const pageOf = (items, totalItems = items.length) =>
  jsonResponse(200, { items, page: 0, size: 100, totalItems })

describe('單筆發送', () => {
  let wrapper
  let router
  let auth
  let endpoints
  let fetchMock

  beforeEach(() => {
    sessionStorage.clear()
    vi.stubGlobal('matchMedia', () => ({ addEventListener() {}, removeEventListener() {} }))
    endpoints = {
      'GET /me': jsonResponse(200, me('OPERATOR')),
      [TEMPLATES]: pageOf([template()]),
      'GET /templates/7': jsonResponse(200, template()),
      [SEND]: jsonResponse(202, { id: 9001, status: 'PENDING' }),
      'GET /messages/9001': problem(404, 'NOT_FOUND'),
    }
    fetchMock = stubApi(endpoints)
  })

  afterEach(() => {
    wrapper?.unmount()
    vi.unstubAllGlobals()
  })

  const calls = () => callsTo(fetchMock, SEND)
  const keys = () => calls().map(([, options]) => options.headers['Idempotency-Key'])
  const bodies = () => calls().map(([, options]) => JSON.parse(options.body))
  const submit = () => submitForm('form')
  const name = () => router.currentRoute.value.name

  async function open() {
    ;({ wrapper, router, auth } = await openApp('/send', 'token-1'))
  }

  async function select(id) {
    wrapper.findComponent(Select).vm.$emit('update:modelValue', id)
    await settle()
  }

  async function openFilled() {
    await open()
    await select(7)
    await fill({ phone: ' 0900000003 ', 'variables.code': '1234' })
  }

  it('帶 Idempotency-Key 送出，連按只送一次，成功後前往詳情', async () => {
    let respond
    endpoints[SEND] = () => new Promise((resolve) => (respond = resolve))
    await openFilled()
    await submit()
    await submit()
    expect(calls()).toHaveLength(1)
    expect(button('發送').disabled).toBe(true)
    expect(keys()[0]).toMatch(/^[0-9a-f-]{36}$/)
    expect(bodies()[0]).toEqual({
      templateId: 7,
      phone: '0900000003',
      variables: { code: '1234' },
    })
    respond(jsonResponse(202, { id: 9001 }))
    await settle()
    expect(router.currentRoute.value.path).toBe('/messages/9001')
  })

  it('成功後按上一頁，表單是空的', async () => {
    await openFilled()
    await submit()
    router.back()
    await vi.waitFor(() => expect(name()).toBe('send'))
    await settle()
    expect(field('phone').value).toBe('')
    expect(field('variables.code')).toBeNull()
    expect(pageText()).not.toContain('上一則可能已建立')
    expect(button('發送').disabled).toBe(true)
    await submit()
    expect(calls()).toHaveLength(1)
  })

  it('送出期間離開畫面，成功後不會被帶到詳情', async () => {
    let respond
    endpoints[SEND] = () => new Promise((resolve) => (respond = resolve))
    await openFilled()
    await submit()
    await router.push('/quota')
    respond(jsonResponse(202, { id: 9001 }))
    await settle()
    expect(name()).toBe('quota')
    expect(pageText()).toContain('訊息已建立')
  })

  describe('結果不明', () => {
    async function sendWithoutResponse() {
      delete endpoints[SEND]
      await openFilled()
      await submit()
      expect(pageText()).toContain(MAY_EXIST)
      endpoints[SEND] = jsonResponse(202, { id: 9001 })
    }

    it('不自動重送，相同內容再送出時沿用 key', async () => {
      await sendWithoutResponse()
      expect(calls()).toHaveLength(1)
      await submit()
      expect(confirmDialog()).toBeNull()
      expect(keys()).toHaveLength(2)
      expect(keys()[1]).toBe(keys()[0])
    })

    it('改了內容要先確認，返回時不送出，確認後才以新的 key 送出', async () => {
      await sendWithoutResponse()
      await fill({ phone: '0900000004' })
      await submit()
      expect(confirmDialog().textContent).toContain('上一則可能已建立，請先查看訊息紀錄')
      await click('返回')
      expect(calls()).toHaveLength(1)

      await submit()
      await accept()
      expect(calls()).toHaveLength(2)
      expect(bodies()[1].phone).toBe('0900000004')
      expect(keys()[1]).not.toBe(keys()[0])
    })

    it('改了又改回原內容時，不需確認並沿用 key', async () => {
      await sendWithoutResponse()
      await fill({ phone: '0900000004' })
      await fill({ phone: '0900000003' })
      await submit()
      expect(keys()[1]).toBe(keys()[0])
    })

    it('登出時關閉確認視窗，不送出', async () => {
      await sendWithoutResponse()
      await fill({ phone: '0900000004' })
      await submit()
      auth.logout()
      await settle()
      expect(confirmDialog()).toBeNull()
      expect(calls()).toHaveLength(1)
    })
  })

  describe('離開畫面後', () => {
    const PREVIOUS = '上一則可能已建立，請先查看訊息紀錄'
    const TOAST = '沒有收到回應，請查看訊息紀錄'

    async function back() {
      await router.push('/quota')
      await router.push('/send')
      await settle()
    }

    async function failThenLeave(response) {
      if (response) endpoints[SEND] = response
      else delete endpoints[SEND]
      await openFilled()
      await submit()
      await back()
    }

    async function refill() {
      await select(7)
      await fill({ phone: '0900000003', 'variables.code': '1234' })
    }

    async function login(id) {
      endpoints['GET /me'] = jsonResponse(200, { ...me('OPERATOR'), id })
      endpoints['POST /auth/login'] = jsonResponse(200, { accessToken: 'token-2' })
      await auth.login('member@example.com', 'x')
      await router.push('/send')
      await settle()
    }

    /** 送出後還沒有回應就離開，回傳讓請求得到結果的函式。 */
    async function leaveWhileSending() {
      let respond
      endpoints[SEND] = () => new Promise((resolve) => (respond = resolve))
      await openFilled()
      await submit()
      await router.push('/quota')
      await settle()
      return async (response) => {
        respond(response)
        await settle()
      }
    }

    it.each([
      ['沒有回應', () => undefined],
      ['5xx', () => problem(500, 'INTERNAL_ERROR')],
      ['IDEMPOTENCY_CONFLICT', () => problem(409, 'IDEMPOTENCY_CONFLICT')],
    ])('%s：回來時提示，再次發送前先確認，確認後不再提示', async (title, response) => {
      await failThenLeave(response())
      expect(pageText()).toContain(PREVIOUS)
      endpoints[SEND] = problem(422, 'INSUFFICIENT_QUOTA')
      await refill()
      await submit()
      expect(confirmDialog().textContent).toContain(PREVIOUS)
      expect(calls()).toHaveLength(1)
      await accept()
      expect(calls()).toHaveLength(2)
      await back()
      expect(pageText()).not.toContain(PREVIOUS)
    })

    it('確認後又結果不明，在同一個畫面重試時不再確認並沿用 key', async () => {
      await failThenLeave()
      await refill()
      await submit()
      await accept()
      await submit()
      expect(confirmDialog()).toBeNull()
      expect(calls()).toHaveLength(3)
      expect(keys()[2]).toBe(keys()[1])
      expect(keys()[1]).not.toBe(keys()[0])
    })

    it('按「我已查看」後不再提示與確認', async () => {
      await failThenLeave()
      await click('我已查看')
      expect(pageText()).not.toContain(PREVIOUS)
      await refill()
      await submit()
      expect(confirmDialog()).toBeNull()
      expect(calls()).toHaveLength(2)
    })

    it.each([
      ['UNAUTHENTICATED', 401, true],
      ['FORBIDDEN', 403, true],
      ['IDEMPOTENCY_CONFLICT', 409, true],
      ['INSUFFICIENT_QUOTA', 422, false],
    ])('結果不明後重試收到 %s（%s），保留記錄：%s', async (code, status, kept) => {
      delete endpoints[SEND]
      await openFilled()
      await submit()
      endpoints[SEND] = problem(status, code)
      await submit()
      if (code === 'UNAUTHENTICATED') await login(1)
      else await back()
      expect(name()).toBe('send')
      expect(pageText().includes(PREVIOUS)).toBe(kept)
    })

    it.each([
      ['UNAUTHENTICATED', 401],
      ['FORBIDDEN', 403],
    ])('第一次送出就收到 %s，不記錄', async (code, status) => {
      endpoints[SEND] = problem(status, code)
      await openFilled()
      await submit()
      if (code === 'UNAUTHENTICATED') await login(1)
      else await back()
      expect(name()).toBe('send')
      expect(pageText()).not.toContain(PREVIOUS)
    })

    it.each([
      ['登入失效後同一人登入', () => auth.handleUnauthenticated(), 1, true],
      ['登入失效後換人登入', () => auth.handleUnauthenticated(), 2, false],
      ['自行登出後同一人登入', () => auth.logout(), 1, false],
    ])('%s', async (title, leave, memberId, kept) => {
      await failThenLeave()
      leave()
      await settle()
      await login(memberId)
      expect(name()).toBe('send')
      expect(pageText().includes(PREVIOUS)).toBe(kept)
    })

    it('號碼與內容不寫入瀏覽器儲存空間', async () => {
      await failThenLeave()
      const stored = JSON.stringify([{ ...sessionStorage }, { ...localStorage }])
      expect(stored).not.toMatch(/900000003|1234/)
    })

    it.each([
      ['沒有回應', () => Promise.reject(new TypeError('Failed to fetch')), true],
      ['收到 5xx', () => problem(500, 'INTERNAL_ERROR'), true],
      ['明確被拒絕', () => problem(422, 'INSUFFICIENT_QUOTA'), false],
    ])('送出途中離開，之後%s', async (title, response, unknown) => {
      const respond = await leaveWhileSending()
      await respond(response())
      expect(pageText().includes(TOAST)).toBe(unknown)
      await router.push('/send')
      await settle()
      expect(pageText().includes(PREVIOUS)).toBe(unknown)
    })

    it.each([
      ['INSUFFICIENT_QUOTA', 422, '額度不足。'],
      ['FORBIDDEN', 403, '您沒有執行此操作的權限。'],
    ])('第一次送出就離開，之後收到 %s，提示沒有建立', async (code, status, reason) => {
      const respond = await leaveWhileSending()
      await respond(problem(status, code))
      expect(pageText()).toContain(`${REJECTED}${reason}`)
      expect(pageText()).not.toContain(TOAST)
    })

    it.each([
      ['INSUFFICIENT_QUOTA', 422, false],
      ['FORBIDDEN', 403, true],
      ['IDEMPOTENCY_CONFLICT', 409, true],
    ])('結果不明後重試並離開，收到 %s（%s），仍可能已建立：%s', async (code, status, mayExist) => {
      let respond
      delete endpoints[SEND]
      await openFilled()
      await submit()
      endpoints[SEND] = () => new Promise((resolve) => (respond = resolve))
      await submit()
      await router.push('/quota')
      await settle()
      respond(problem(status, code))
      await settle()
      expect(pageText().includes(MAY_EXIST)).toBe(mayExist)
      expect(pageText().includes(REJECTED)).toBe(!mayExist)
    })

    it.each([
      ['自行登出', () => auth.logout(), 1],
      ['登入失效後換人登入', () => auth.handleUnauthenticated(), 2],
    ])('%s後才被拒絕，不提示', async (title, leave, memberId) => {
      const respond = await leaveWhileSending()
      leave()
      await settle()
      await login(memberId)
      await respond(problem(422, 'INSUFFICIENT_QUOTA'))
      expect(pageText()).not.toContain(REJECTED)
    })

    it('離開後因登入失效而被拒絕，只回到登入頁', async () => {
      const respond = await leaveWhileSending()
      await respond(problem(401, 'UNAUTHENTICATED'))
      expect(name()).toBe('login')
      expect(pageText()).not.toContain(REJECTED)
    })

    it('回應還沒回來就返回時也提示，成功後移除', async () => {
      const respond = await leaveWhileSending()
      await router.push('/send')
      await settle()
      expect(pageText()).toContain(PREVIOUS)
      await respond(jsonResponse(202, { id: 9001 }))
      expect(pageText()).not.toContain(PREVIOUS)
    })

    it('自行登出後才失敗，不提示也不記錄', async () => {
      const respond = await leaveWhileSending()
      auth.logout()
      await settle()
      await login(1)
      await respond(problem(500, 'INTERNAL_ERROR'))
      expect(name()).toBe('send')
      expect(pageText()).not.toContain(TOAST)
      expect(pageText()).not.toContain(PREVIOUS)
    })
  })

  it('IDEMPOTENCY_CONFLICT 提示查看訊息紀錄，不自動換 key 重送', async () => {
    endpoints[SEND] = problem(409, 'IDEMPOTENCY_CONFLICT')
    await openFilled()
    await submit()
    expect(pageText()).toContain('確認先前的訊息是否已建立')
    expect(wrapper.find('form a[href="/messages"]').exists()).toBe(true)
    expect(calls()).toHaveLength(1)
    await submit()
    expect(keys()[1]).toBe(keys()[0])
  })

  describe('錯誤', () => {
    it('標示在對應欄位', async () => {
      endpoints[SEND] = problem(422, 'INVALID_RECIPIENTS', [
        { field: 'variables.code', message: '缺少變數或值為空白' },
      ])
      await openFilled()
      await submit()
      expect(fieldError('variables.code')).toBe('缺少變數或值為空白')
      endpoints[SEND] = problem(422, 'INVALID_RECIPIENTS', [
        { field: 'phone', message: '號碼格式錯誤' },
      ])
      await submit()
      expect(fieldError('phone')).toBe('號碼格式錯誤')
      expect(fieldError('variables.code')).toBeUndefined()
      expect(field('variables.code').value).toBe('1234')
    })

    it('模板剛增加變數時，更新欄位後標示', async () => {
      await openFilled()
      endpoints['GET /templates/7'] = jsonResponse(200, template({ variables: ['code', 'name'] }))
      endpoints[SEND] = problem(422, 'INVALID_RECIPIENTS', [
        { field: 'variables.name', message: '缺少變數或值為空白' },
      ])
      await submit()
      expect(fieldError('variables.name')).toBe('缺少變數或值為空白')
      expect(field('variables.code').value).toBe('1234')
    })

    it('模板已封存時更新選單並保留號碼', async () => {
      await openFilled()
      endpoints[TEMPLATES] = pageOf([])
      endpoints[SEND] = problem(409, 'INVALID_STATE')
      await submit()
      expect(pageText()).toContain('模板已不是啟用中')
      expect(button('發送').disabled).toBe(true)
      expect(field('phone').value).toBe(' 0900000003 ')
    })

    it('額度不足', async () => {
      endpoints[SEND] = problem(422, 'INSUFFICIENT_QUOTA')
      await openFilled()
      await submit()
      expect(pageText()).toContain('額度不足')
      expect(pageText()).not.toContain(MAY_EXIST)
    })
  })

  it('預約以台北時間送出，沒有選擇時不送出', async () => {
    await openFilled()
    field('scheduled').click()
    await settle()
    await submit()
    expect(fieldError('scheduledAt')).toContain('請選擇')
    wrapper.findComponent(DatePicker).vm.$emit('update:modelValue', new Date(2027, 0, 5))
    await fill({ scheduledTime: '10:00' })

    endpoints[SEND] = problem(400, 'VALIDATION_FAILED', [
      { field: 'scheduledAt', message: '須在未來，且不超過 90 天' },
    ])
    await submit()
    expect(bodies()[0].scheduledAt).toBe('2027-01-05T10:00:00+08:00')
    expect(fieldError('scheduledAt')).toBe('須在未來，且不超過 90 天')
  })

  it('模板超過一頁時全部列出，預覽使用後端的結果', async () => {
    endpoints[TEMPLATES] = pageOf([template()], 101)
    endpoints['GET /templates?page=1&size=100&status=ACTIVE'] = pageOf(
      [template({ id: 8, name: '第二頁' })],
      101,
    )
    endpoints['POST /templates/7/preview'] = jsonResponse(200, {
      content: '後端的內容',
      encoding: 'UCS2',
      length: 99,
      segments: 2,
    })
    await openFilled()
    expect(
      wrapper
        .findComponent(Select)
        .props('options')
        .map((t) => t.name),
    ).toEqual(['驗證碼', '第二頁'])
    await click('預覽')
    expect(pageText()).toContain('後端的內容')
    await fill({ 'variables.code': '5' })
    expect(pageText()).not.toContain('後端的內容')
  })

  it('VIEWER 直接輸入網址時回到總覽', async () => {
    endpoints['GET /me'] = jsonResponse(200, me('VIEWER'))
    await open()
    expect(name()).toBe('overview')
  })
})
