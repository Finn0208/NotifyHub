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
