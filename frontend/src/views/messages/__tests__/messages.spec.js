import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { useMessageFilterStore } from '@/stores/messageFilter'
import { openApp, settle } from '@/testing/app'
import { click, field, fieldError, fill, pageText, submitForm } from '@/testing/dom'
import { jsonResponse, me, problem, stubApi } from '@/testing/helpers'

const LIST = 'GET /messages?page=0&size=20'
const BY_PHONE = `${LIST}&phone=%2B886900000003`

const message = (overrides) => ({
  id: 9001,
  status: 'RETRY_WAIT',
  phone: '+886900000003',
  encoding: 'UCS2',
  segments: 1,
  scheduledAt: null,
  createdAt: '2027-01-01T16:30:00Z',
  ...overrides,
})
const pageOf = (items, totalItems = items.length) =>
  jsonResponse(200, { items, page: 0, size: 20, totalItems })

describe('訊息紀錄', () => {
  let wrapper
  let router
  let auth
  let endpoints
  let fetchMock

  beforeEach(() => {
    sessionStorage.clear()
    vi.stubGlobal('matchMedia', () => ({ addEventListener() {}, removeEventListener() {} }))
    endpoints = {
      'GET /me': jsonResponse(200, me('VIEWER')),
      [LIST]: pageOf([message()]),
      'GET /messages/9001': jsonResponse(
        200,
        message({ status: 'DELIVERED', templateId: 7, content: '您好', attempts: [] }),
      ),
    }
    fetchMock = stubApi(endpoints)
  })

  afterEach(() => {
    wrapper?.unmount()
    vi.unstubAllGlobals()
  })

  async function open(path = '/messages') {
    ;({ wrapper, router, auth } = await openApp(path, 'token-1'))
  }

  const fullPath = () => router.currentRoute.value.fullPath
  const search = () => submitForm('form[role=search]')
  const listUrls = () =>
    fetchMock.mock.calls
      .map(([url]) => decodeURIComponent(url.replace('/api/v1', '')))
      .filter((url) => url.startsWith('/messages?'))
  const lastUrl = () => listUrls().at(-1)

  it('顯示號碼、狀態與台北時間', async () => {
    await open()
    for (const text of ['9001', '+886900000003', '等待重試', '2027-01-02 00:30']) {
      expect(wrapper.find('tbody').text()).toContain(text)
    }
  })

  it('結束日期換成隔天 0 點，包含當天', async () => {
    await open('/messages?status=FAILED&from=2026-12-31&to=2026-12-31')
    expect(lastUrl()).toBe(
      '/messages?page=0&size=20&status=FAILED&from=2026-12-31T00:00:00+08:00&to=2027-01-01T00:00:00+08:00',
    )
    expect(field('from').value).toBe('2026-12-31')
    await search()
    expect(fullPath()).toBe('/messages?status=FAILED&from=2026-12-31&to=2026-12-31')
  })

  it('開始日期晚於結束日期時不送出，標示在欄位', async () => {
    await open('/messages?from=2027-01-02&to=2027-01-01')
    expect(listUrls()).toEqual([])
    expect(fieldError('from')).toContain('不可晚於')
    expect(pageText()).not.toContain('沒有訊息')
  })

  it.each(['status=UNKNOWN', 'status=toString', 'from=2027-02-30', 'to=abc', 'page=0'])(
    '網址不合法時使用預設值：%s',
    async (query) => {
      await open(`/messages?${query}`)
      expect(listUrls()).toEqual(['/messages?page=0&size=20'])
    },
  )

  it('頁碼超出範圍時回到最後一頁', async () => {
    endpoints['GET /messages?page=8&size=20'] = pageOf([], 21)
    endpoints['GET /messages?page=1&size=20'] = pageOf([message({ id: 1 })], 21)
    await open('/messages?page=9')
    expect(fullPath()).toBe('/messages?page=2')
  })

  it('較晚回來的舊回應不覆蓋新結果', async () => {
    let respondOld
    endpoints[LIST] = () => new Promise((resolve) => (respondOld = resolve))
    endpoints[`${LIST}&status=SENT`] = pageOf([message({ id: 2222 })])
    await open()
    await router.push('/messages?status=SENT')
    await settle()
    respondOld(pageOf([message({ id: 1111 })]))
    await settle()
    expect(pageText()).toContain('2222')
    expect(pageText()).not.toContain('1111')
  })

  it('讀取失敗可以重新讀取', async () => {
    delete endpoints[LIST]
    await open()
    expect(pageText()).toContain('無法連線')
    endpoints[LIST] = pageOf([])
    await click('重新讀取')
    expect(pageText()).toContain('沒有訊息')
  })

  describe('批次篩選', () => {
    const BY_BATCH = `${LIST}&batchId=301`

    it('搜尋時保留，可以移除，清除時一起移除', async () => {
      endpoints[BY_BATCH] = pageOf([message({ id: 9009 })])
      await open('/messages?batchId=301')
      expect(wrapper.find('tbody').text()).toContain('9009')
      expect(wrapper.find('a[href="/batches/301"]').text()).toBe('批次 #301')
      await search()
      expect(fullPath()).toBe('/messages?batchId=301')
      await click('顯示全部批次')
      expect(fullPath()).toBe('/messages')
      expect(wrapper.find('tbody').text()).toContain('9001')
      await router.push('/messages?batchId=301')
      await settle()
      await click('清除')
      expect(fullPath()).toBe('/messages')
    })

    it.each(['abc', '0', '-1', '1.5', '', '9999999999999999999', '1&batchId=2'])(
      '不合法的 batchId「%s」忽略並從網址移除，保留其他條件',
      async (value) => {
        endpoints[`${LIST}&status=FAILED`] = pageOf([message({ id: 9008 })])
        await open(`/messages?status=FAILED&batchId=${value}`)
        expect(fullPath()).toBe('/messages?status=FAILED')
        expect(lastUrl()).toBe('/messages?page=0&size=20&status=FAILED')
        expect(wrapper.find('tbody').text()).toContain('9008')
        expect(pageText()).not.toContain('顯示全部批次')
      },
    )
  })

  describe('號碼篩選', () => {
    async function searchByPhone() {
      endpoints[BY_PHONE] = pageOf([message()])
      await open()
      await fill({ phone: '+886900000003' })
      await search()
      expect(lastUrl()).toBe('/messages?page=0&size=20&phone=+886900000003')
    }

    it('不放在網址，從詳情返回時保留', async () => {
      await searchByPhone()
      expect(fullPath()).toBe('/messages')
      await router.push('/messages/9001')
      await settle()
      router.back()
      await vi.waitFor(() => expect(router.currentRoute.value.name).toBe('messages'))
      await settle()
      expect(field('phone').value).toBe('+886900000003')
      expect(lastUrl()).toContain('phone=')
    })

    it('不寫入 sessionStorage 與 localStorage，因此重新整理後清除', async () => {
      await searchByPhone()
      const stored = JSON.stringify([{ ...sessionStorage }, { ...localStorage }])
      expect(stored).not.toContain('900000003')
    })

    it.each([
      ['登出', () => auth.logout()],
      ['登入失效', () => auth.handleUnauthenticated()],
    ])('%s後換人登入時清除', async (name, leave) => {
      await searchByPhone()
      leave()
      await settle()
      expect(useMessageFilterStore().phone).toBe('')
      endpoints['POST /auth/login'] = jsonResponse(200, { accessToken: 'token-2' })
      await auth.login('other@example.com', 'x')
      await router.push('/messages')
      await settle()
      expect(field('phone').value).toBe('')
      expect(lastUrl()).toBe('/messages?page=0&size=20')
    })

    it('格式錯誤標示在欄位', async () => {
      endpoints[`${LIST}&phone=123`] = problem(400, 'VALIDATION_FAILED', [
        { field: 'phone', message: '號碼格式錯誤' },
      ])
      await open()
      await fill({ phone: '123' })
      await search()
      expect(fieldError('phone')).toBe('號碼格式錯誤')
      await click('清除')
      expect(fieldError('phone')).toBeUndefined()
      expect(wrapper.find('tbody').text()).toContain('9001')
    })
  })
})
