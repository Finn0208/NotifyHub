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
const SEND = 'POST /batches'
const PREVIOUS = '上一個批次可能已建立，請先查看批次紀錄'
// 第 1 位在第 2 列，空白列之後的第 2、3 位在第 4、5 列
const PASTED = 'phone\tcode\n900000001\tA1\n\n0900000002\tB2\n0900000003\tC3'

const template = (variables = ['code']) => ({
  id: 7,
  name: '驗證碼',
  content: '您的驗證碼為 {{code}}',
  variables,
  status: 'ACTIVE',
  version: 1,
})
const pageOf = (items) => jsonResponse(200, { items, page: 0, size: 100, totalItems: items.length })
const created = () => jsonResponse(202, { id: 301, totalCount: 3, reservedPoints: 3 })

describe('批次發送', () => {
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
      [SEND]: created(),
      'GET /batches/301': problem(404, 'NOT_FOUND'),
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
  const rows = () =>
    wrapper.findAll('tbody tr').map((row) =>
      row
        .findAll('td')
        .map((cell) => cell.text())
        .join(' '),
    )

  async function open() {
    ;({ wrapper, router, auth } = await openApp('/batches/new', 'token-1'))
  }

  async function fillForm(recipients = PASTED) {
    wrapper.findComponent(Select).vm.$emit('update:modelValue', 7)
    await settle()
    await fill({ name: ' 一月通知 ', recipients })
  }

  async function openFilled(recipients) {
    await open()
    await fillForm(recipients)
  }

  async function reject(errors, code = 'INVALID_RECIPIENTS') {
    endpoints[SEND] = problem(422, code, errors)
    await submit()
  }

  it('略過空白列並補 0 後送出，連按只送一次，成功後前往詳情', async () => {
    let respond
    endpoints[SEND] = () => new Promise((resolve) => (respond = resolve))
    await openFilled()
    expect(pageText()).toContain('已為 1 筆號碼補上開頭的 0')
    await submit()
    await submit()
    expect(calls()).toHaveLength(1)
    expect(field('recipients').disabled).toBe(true)
    expect(bodies()[0]).toEqual({
      name: '一月通知',
      templateId: 7,
      recipients: [
        { phone: '0900000001', variables: { code: 'A1' } },
        { phone: '0900000002', variables: { code: 'B2' } },
        { phone: '0900000003', variables: { code: 'C3' } },
      ],
    })
    respond(created())
    await settle()
    expect(router.currentRoute.value.fullPath).toBe('/batches/301')
    expect(pageText()).toContain('共 3 位，預扣 3 點')
  })

  it('成功後返回，表單是空的', async () => {
    await openFilled()
    await submit()
    await router.push('/batches/new')
    await settle()
    expect(field('recipients').value).toBe('')
    expect(field('name').value).toBe('')
    expect(button('發送').disabled).toBe(true)
    expect(pageText()).not.toContain(PREVIOUS)
  })

  it('號碼不出現在網址與瀏覽器儲存空間', async () => {
    await openFilled()
    delete endpoints[SEND]
    await submit()
    const stored = JSON.stringify([{ ...sessionStorage }, { ...localStorage }])
    expect(stored + router.currentRoute.value.fullPath).not.toMatch(/90000000\d/)
    expect(field('recipients').getAttribute('autocomplete')).toBe('off')
  })

  it.each([
    ['缺少欄位', 'phone\n0900000001', '缺少欄位：code'],
    ['值空白', 'phone\tcode\n0900000001\t', 'code：值為空白'],
  ])('%s時不能送出', async (title, text, message) => {
    await openFilled(text)
    expect(pageText()).toContain(message)
    expect(button('發送').disabled).toBe(true)
    await submit()
    expect(calls()).toHaveLength(0)
  })

  describe('後端標示的錯誤', () => {
    it('略過空白列後仍標示在正確的收件人，修改內容後清除', async () => {
      await openFilled()
      await reject([
        { field: 'recipients[1].phone', message: '與 recipients[0] 的號碼重複' },
        { field: 'recipients[1].variables.code', message: '缺少變數或值為空白' },
      ])
      expect(rows()).toEqual([
        '第 2 位（貼上的第 4 列） 0900000002 B2 phone：與第 1 位（第 2 列）的號碼重複code：缺少變數或值為空白',
      ])
      expect(wrapper.findAll('tbody .invalid').map((cell) => cell.text())).toEqual([
        '0900000002',
        'B2',
      ])
      expect(pageText()).toContain('1 位收件人的資料有誤，整批沒有建立，也沒有扣點')

      field('onlyErrors').click()
      await settle()
      expect(rows()).toHaveLength(3)

      await fill({ recipients: PASTED.replace('B2', 'B3') })
      expect(wrapper.findAll('tbody .invalid')).toHaveLength(0)
      expect(pageText()).not.toContain('資料有誤')
    })

    it('內容過長標示整列', async () => {
      await openFilled()
      await reject([{ field: 'recipients[2]', message: '內容過長' }], 'MESSAGE_TOO_LONG')
      expect(rows()).toEqual(['第 3 位（貼上的第 5 列） 0900000003 C3 內容過長'])
    })

    it('模板剛增加變數時，提示要補上的欄位', async () => {
      await openFilled()
      endpoints['GET /templates/7'] = jsonResponse(200, template(['code', 'name']))
      await reject([{ field: 'recipients[0].variables.name', message: '缺少變數或值為空白' }])
      expect(pageText()).toContain('模板剛增加了變數 name')
      expect(pageText()).toContain('缺少欄位：name')
      expect(field('recipients').value).toBe(PASTED)
    })

    it('其他欄位與額度不足', async () => {
      await openFilled()
      endpoints[SEND] = problem(400, 'VALIDATION_FAILED', [{ field: 'name', message: '必填' }])
      await submit()
      expect(fieldError('name')).toBe('必填')
      await reject(undefined, 'INSUFFICIENT_QUOTA')
      expect(pageText()).toContain('額度不足。整批沒有建立')
    })

    it('模板已封存時更新選單並保留貼上的內容', async () => {
      await openFilled()
      endpoints[TEMPLATES] = pageOf([])
      endpoints[SEND] = problem(409, 'INVALID_STATE')
      await submit()
      expect(pageText()).toContain('模板已不是啟用中')
      expect(field('recipients').value).toBe(PASTED)
    })
  })

  describe('結果不明', () => {
    async function sendWithoutResponse() {
      delete endpoints[SEND]
      await openFilled()
      await submit()
      expect(pageText()).toContain('沒有收到回應，批次可能已建立')
      endpoints[SEND] = created()
    }

    it('內容沒變時沿用 key，不需確認', async () => {
      await sendWithoutResponse()
      await submit()
      expect(confirmDialog()).toBeNull()
      expect(keys()).toHaveLength(2)
      expect(keys()[1]).toBe(keys()[0])
    })

    it('改了內容要先確認，確認後才以新的 key 送出', async () => {
      await sendWithoutResponse()
      await fill({ recipients: 'phone\tcode\n0900000009\tZ9' })
      await submit()
      expect(confirmDialog().textContent).toContain(PREVIOUS)
      expect(calls()).toHaveLength(1)
      await accept()
      expect(keys()[1]).not.toBe(keys()[0])
    })

    it('離開後回來時提示，再次發送前確認；單筆發送不受影響', async () => {
      await sendWithoutResponse()
      await router.push('/send')
      await settle()
      expect(pageText()).not.toContain('可能已建立')
      await router.push('/batches/new')
      await settle()
      expect(pageText()).toContain(PREVIOUS)
      await fillForm()
      await submit()
      expect(confirmDialog().textContent).toContain(PREVIOUS)
    })

    it('登入失效後由同一人登入時保留', async () => {
      await sendWithoutResponse()
      auth.handleUnauthenticated()
      await settle()
      endpoints['POST /auth/login'] = jsonResponse(200, { accessToken: 'token-2' })
      await auth.login('member@example.com', 'x')
      await router.push('/batches/new')
      await settle()
      expect(pageText()).toContain(PREVIOUS)
    })

    it('送出途中離開，之後沒有回應時以 toast 提示', async () => {
      let fail
      endpoints[SEND] = () => new Promise((resolve, reject) => (fail = reject))
      await openFilled()
      await submit()
      await router.push('/quota')
      fail(new TypeError('Failed to fetch'))
      await settle()
      expect(pageText()).toContain('沒有收到回應，請查看批次紀錄')
    })
  })

  it.each([
    ['第一次送出', false, 'INSUFFICIENT_QUOTA', 422, '發送失敗，沒有建立額度不足。'],
    ['結果不明後重試', true, 'FORBIDDEN', 403, '批次可能已建立無法確認先前的結果'],
  ])('%s途中離開後被拒絕，以 toast 提示', async (title, retry, code, status, expected) => {
    let respond
    await openFilled()
    if (retry) {
      delete endpoints[SEND]
      await submit()
    }
    endpoints[SEND] = () => new Promise((resolve) => (respond = resolve))
    await submit()
    await router.push('/quota')
    respond(problem(status, code))
    await settle()
    expect(pageText()).toContain(expected)
  })

  it('預約以台北時間送出，沒有選擇時不送出', async () => {
    await openFilled()
    field('scheduled').click()
    await settle()
    await submit()
    expect(fieldError('scheduledAt')).toContain('請選擇')
    wrapper.findComponent(DatePicker).vm.$emit('update:modelValue', new Date(2027, 0, 5))
    await fill({ scheduledTime: '10:00' })
    await submit()
    expect(bodies()[0].scheduledAt).toBe('2027-01-05T10:00:00+08:00')
  })

  it('1,000 位收件人分頁顯示，第 1,000 位的錯誤直接看得到', async () => {
    const lines = Array.from({ length: 1000 }, (_, i) => `9${String(i).padStart(8, '0')}\tA${i}`)
    await openFilled(['phone\tcode', ...lines].join('\n'))
    expect(pageText()).toContain('已為 1,000 筆號碼補上開頭的 0')
    expect(rows()).toHaveLength(50)
    await reject([{ field: 'recipients[999].phone', message: '號碼格式錯誤' }])
    expect(bodies()[0].recipients).toHaveLength(1000)
    expect(rows()).toEqual(['第 1000 位（貼上的第 1001 列） 0900000999 A999 phone：號碼格式錯誤'])
  })

  it('VIEWER 直接輸入網址時回到總覽', async () => {
    endpoints['GET /me'] = jsonResponse(200, me('VIEWER'))
    await open()
    expect(router.currentRoute.value.name).toBe('overview')
  })

  it('按「我已查看」後清除提示', async () => {
    delete endpoints[SEND]
    await openFilled()
    await submit()
    await router.push('/quota')
    await router.push('/batches/new')
    await settle()
    await click('我已查看')
    expect(pageText()).not.toContain(PREVIOUS)
  })
})
