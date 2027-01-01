import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { request } from '@/api/client'
import { openApp, settle } from '@/testing/app'
import { callsTo, jsonResponse, me, problem, stubApi } from '@/testing/helpers'

const LIST = 'GET /templates?page=0&size=20'

const template = (overrides) => ({
  id: 7,
  name: '驗證碼',
  content: '您的驗證碼為 {{code}}',
  variables: ['code'],
  status: 'DRAFT',
  version: 3,
  createdAt: '2027-01-01T00:00:00Z',
  updatedAt: '2027-01-01T16:30:00Z',
  ...overrides,
})

const pageOf = (items, totalItems = items.length) =>
  jsonResponse(200, { items, page: 0, size: 20, totalItems })

describe('模板管理', () => {
  let wrapper
  let router
  let auth
  let endpoints
  let fetchMock

  beforeEach(() => {
    sessionStorage.clear()
    vi.stubGlobal('matchMedia', () => ({ addEventListener() {}, removeEventListener() {} }))
    endpoints = {
      'GET /me': jsonResponse(200, me()),
      [LIST]: pageOf([template()]),
      'GET /templates/7': jsonResponse(200, template()),
    }
    fetchMock = stubApi(endpoints)
  })

  afterEach(() => {
    wrapper?.unmount()
    vi.unstubAllGlobals()
  })

  async function open(path = '/templates', stubs) {
    ;({ wrapper, router, auth } = await openApp(path, 'token-1', stubs))
  }

  const path = () => router.currentRoute.value.fullPath
  const pageText = () => document.body.textContent
  const field = (id) => document.getElementById(id)
  const fieldError = (id) => document.querySelector(`[data-error="${id}"]`)?.textContent
  const calls = (endpoint) => callsTo(fetchMock, endpoint)
  const bodyOf = ([, options]) => JSON.parse(options.body)
  const form = () => document.querySelector('.p-dialog form')
  const saveButton = () => document.querySelector('.p-dialog button[type=submit]')
  const rowButtons = () => wrapper.findAll('tbody button').map((button) => button.text())
  const listUrls = () =>
    fetchMock.mock.calls.map(([url]) => url).filter((url) => url.includes('/templates?'))

  function button(label) {
    return [...document.querySelectorAll('button')].find((b) => b.textContent.trim() === label)
  }

  async function click(label) {
    button(label).click()
    await settle()
  }

  async function fill(values) {
    for (const [id, value] of Object.entries(values)) {
      field(id).value = value
      field(id).dispatchEvent(new Event('input'))
    }
    await settle()
  }

  async function submit() {
    form().dispatchEvent(new Event('submit', { cancelable: true }))
    await settle()
  }

  describe('列表', () => {
    it('顯示名稱、內容、狀態與台北時間', async () => {
      await open()
      for (const text of ['驗證碼', '{{code}}', '草稿', '2027-01-02 00:30']) {
        expect(wrapper.find('tbody').text()).toContain(text)
      }
    })

    it('沒有資料與讀取失敗分開顯示，可以重新讀取', async () => {
      delete endpoints[LIST]
      await open()
      expect(pageText()).toContain('無法連線')
      expect(pageText()).not.toContain('沒有模板')
      endpoints[LIST] = pageOf([])
      await click('重新讀取')
      expect(pageText()).toContain('沒有模板')
    })

    it('由網址還原篩選，搜尋時回到第 1 頁', async () => {
      endpoints['GET /templates?page=1&size=20&status=ACTIVE&keyword=%E4%B8%80%E6%9C%88'] = pageOf(
        [template({ name: '一月通知' })],
        21,
      )
      endpoints['GET /templates?page=0&size=20&status=ACTIVE&keyword=a%26b'] = pageOf([])
      await open('/templates?status=ACTIVE&keyword=一月&page=2')
      expect(pageText()).toContain('一月通知')
      expect(field('keyword').value).toBe('一月')

      await fill({ keyword: ' a&b ' })
      await wrapper.find('form[role=search]').trigger('submit')
      await settle()
      expect(router.currentRoute.value.query).toEqual({ status: 'ACTIVE', keyword: 'a&b' })
      expect(pageText()).toContain('沒有模板')
    })

    it('換頁', async () => {
      endpoints[LIST] = pageOf([template()], 21)
      endpoints['GET /templates?page=1&size=20'] = pageOf([template({ name: '第二頁' })], 21)
      await open()
      document.querySelector('.p-paginator-next').click()
      await settle()
      expect(path()).toBe('/templates?page=2')
      expect(pageText()).toContain('第二頁')
    })

    it.each([
      'page=0',
      'page=-1',
      'page=1.5',
      'page=abc',
      'page=9999999',
      'page=99999999999',
      'page=',
      'page=2&page=3',
      'status=UNKNOWN',
      'status=toString',
      'status=ACTIVE&status=DRAFT',
    ])('網址不合法時使用預設值：%s', async (query) => {
      await open(`/templates?${query}`)
      expect(listUrls()).toEqual(['/api/v1/templates?page=0&size=20'])
      expect(pageText()).toContain('驗證碼')
    })

    it('頁碼超出範圍時回到最後一頁，不顯示成沒有模板', async () => {
      endpoints['GET /templates?page=8&size=20&status=DRAFT'] = pageOf([], 21)
      let respond
      endpoints['GET /templates?page=1&size=20&status=DRAFT'] = () =>
        new Promise((resolve) => (respond = resolve))
      await open('/templates?status=DRAFT&page=9')
      expect(path()).toBe('/templates?status=DRAFT&page=2')
      expect(pageText()).not.toContain('沒有模板')
      respond(pageOf([template({ name: '最後一頁' })], 21))
      await settle()
      expect(pageText()).toContain('最後一頁')
    })

    it('較晚回來的舊回應不覆蓋新結果', async () => {
      let respondOld
      endpoints[LIST] = () => new Promise((resolve) => (respondOld = resolve))
      endpoints['GET /templates?page=0&size=20&status=ACTIVE'] = pageOf([
        template({ name: '新結果' }),
      ])
      await open()
      await router.push('/templates?status=ACTIVE')
      await settle()
      respondOld(pageOf([template({ name: '舊結果' })]))
      await settle()
      expect(pageText()).toContain('新結果')
      expect(pageText()).not.toContain('舊結果')
    })
  })

  describe('角色與狀態', () => {
    const DRAFT = ['預覽', '修改', '啟用', '封存']
    const ACTIVE = ['預覽', '修改', '封存']

    it.each([
      ['ADMIN', 'DRAFT', DRAFT],
      ['ADMIN', 'ACTIVE', ACTIVE],
      ['ADMIN', 'ARCHIVED', ['預覽']],
      ['OPERATOR', 'DRAFT', DRAFT],
      ['OPERATOR', 'ACTIVE', ACTIVE],
      ['OPERATOR', 'ARCHIVED', ['預覽']],
      ['VIEWER', 'DRAFT', ['預覽']],
      ['VIEWER', 'ACTIVE', ['預覽']],
      ['VIEWER', 'ARCHIVED', ['預覽']],
    ])('%s 對 %s 的按鈕', async (role, status, expected) => {
      endpoints['GET /me'] = jsonResponse(200, me(role))
      endpoints[LIST] = pageOf([template({ status })])
      await open()
      expect(rowButtons()).toEqual(expected)
      expect(!!button('新增模板')).toBe(role !== 'VIEWER')
    })
  })

  describe('新增與修改', () => {
    it('新增後關閉表單並更新列表，連按只送出一次', async () => {
      let respond
      endpoints['POST /templates'] = () => new Promise((resolve) => (respond = resolve))
      await open()
      await click('新增模板')
      await fill({ name: '通知', content: '您好' })
      await submit()
      await submit()
      expect(calls('POST /templates')).toHaveLength(1)
      expect(bodyOf(calls('POST /templates')[0])).toEqual({ name: '通知', content: '您好' })
      respond(jsonResponse(201, template()))
      await settle()
      expect(form()).toBeNull()
      expect(pageText()).toContain('草稿已建立')
      expect(calls(LIST)).toHaveLength(2)
    })

    it('修改使用最新的內容與 version', async () => {
      endpoints['GET /templates/7'] = jsonResponse(200, template({ name: '最新名稱', version: 5 }))
      endpoints['PUT /templates/7'] = jsonResponse(200, template())
      await open()
      await click('修改')
      expect(field('name').value).toBe('最新名稱')
      await fill({ content: '新內容' })
      await submit()
      expect(bodyOf(calls('PUT /templates/7')[0])).toEqual({
        name: '最新名稱',
        content: '新內容',
        version: 5,
      })
      expect(form()).toBeNull()
    })

    it('開啟時讀取失敗可以重試', async () => {
      const loaded = endpoints['GET /templates/7']
      delete endpoints['GET /templates/7']
      await open()
      await click('修改')
      expect(pageText()).toContain('無法連線')
      expect(saveButton().disabled).toBe(true)
      endpoints['GET /templates/7'] = loaded
      await click('重試')
      expect(field('name').value).toBe('驗證碼')
      expect(saveButton().disabled).toBe(false)
    })

    it('名稱重複與內容錯誤標示在欄位', async () => {
      endpoints['POST /templates'] = problem(409, 'DUPLICATE_NAME')
      await open()
      await click('新增模板')
      await fill({ name: '驗證碼', content: '{{ code }}' })
      await submit()
      expect(fieldError('name')).toContain('已被使用')

      endpoints['POST /templates'] = problem(400, 'VALIDATION_FAILED', [
        { field: 'content', message: '變數格式錯誤' },
      ])
      await submit()
      expect(fieldError('content')).toBe('變數格式錯誤')
      expect(fieldError('name')).toBeUndefined()
      expect(field('content').value).toBe('{{ code }}')
    })

    it.each([
      ['ACTIVE', true],
      ['DRAFT', false],
    ])('%s 是否提示之後的發送會使用新內容：%s', async (status, shown) => {
      endpoints['GET /templates/7'] = jsonResponse(200, template({ status }))
      await open()
      await click('修改')
      expect(pageText().includes('已建立的訊息不受影響')).toBe(shown)
    })
  })

  describe('儲存時模板已被他人改變', () => {
    async function saveAndFail(code) {
      endpoints['PUT /templates/7'] = problem(409, code)
      await open()
      await click('修改')
      await fill({ name: '我的名稱', content: '我的內容' })
      await submit()
    }

    it('VERSION_CONFLICT 不關閉也不重送，重新載入後以新的 version 儲存', async () => {
      await saveAndFail('VERSION_CONFLICT')
      expect(pageText()).toContain('已被他人修改')
      expect(field('content').value).toBe('我的內容')
      expect(saveButton().disabled).toBe(true)
      await submit()
      expect(calls('PUT /templates/7')).toHaveLength(1)

      endpoints['GET /templates/7'] = jsonResponse(
        200,
        template({ name: '別人的名稱', content: '別人的內容', version: 4 }),
      )
      endpoints['PUT /templates/7'] = jsonResponse(200, template())
      await click('重新載入')
      expect(field('name').value).toBe('別人的名稱')
      expect(field('content').value).toBe('別人的內容')
      expect(field('draftName1').value).toBe('我的名稱')
      expect(field('draftContent1').value).toBe('我的內容')
      expect(calls(LIST)).toHaveLength(2)

      await fill({ content: '合併後的內容' })
      await submit()
      expect(bodyOf(calls('PUT /templates/7')[1])).toEqual({
        name: '別人的名稱',
        content: '合併後的內容',
        version: 4,
      })
    })

    it('重新載入失敗時保留輸入，可以再試一次', async () => {
      await saveAndFail('VERSION_CONFLICT')
      const loaded = endpoints['GET /templates/7']
      delete endpoints['GET /templates/7']
      await click('重新載入')
      expect(pageText()).toContain('無法連線')
      expect(field('content').value).toBe('我的內容')
      expect(saveButton().disabled).toBe(true)
      endpoints['GET /templates/7'] = loaded
      await click('重新載入')
      expect(field('draftContent1').value).toBe('我的內容')
      expect(saveButton().disabled).toBe(false)
    })

    it('連續兩次 VERSION_CONFLICT 時，兩次的輸入都保留', async () => {
      await saveAndFail('VERSION_CONFLICT')
      await click('重新載入')
      await fill({ name: '第二次名稱', content: '第二次內容' })
      await submit()
      await click('重新載入')
      expect(field('draftName1').value).toBe('我的名稱')
      expect(field('draftContent1').value).toBe('我的內容')
      expect(field('draftName2').value).toBe('第二次名稱')
      expect(field('draftContent2').value).toBe('第二次內容')
      expect(field('name').value).toBe('驗證碼')
    })

    const ARCHIVED_NOTICE = '模板已封存，不可修改'

    function expectArchived() {
      expect(field('name').value).toBe('我的名稱')
      expect(field('content').value).toBe('我的內容')
      expect(field('content').readOnly).toBe(true)
      expect(field('content').disabled).toBe(false)
      expect(saveButton().disabled).toBe(true)
      expect(calls(LIST)).toHaveLength(2)
      expect(rowButtons()).toEqual(['預覽'])
    }

    it('INVALID_STATE 提示已封存，保留輸入並更新列表', async () => {
      await open()
      await click('修改')
      await fill({ name: '我的名稱', content: '我的內容' })
      endpoints['PUT /templates/7'] = problem(409, 'INVALID_STATE')
      endpoints[LIST] = pageOf([template({ status: 'ARCHIVED' })])
      await submit()
      expect(pageText()).toContain(ARCHIVED_NOTICE)
      expectArchived()
      await submit()
      expect(calls('PUT /templates/7')).toHaveLength(1)
    })

    it('開啟修改時才發現已封存，也更新列表', async () => {
      await open()
      endpoints['GET /templates/7'] = jsonResponse(200, template({ status: 'ARCHIVED' }))
      endpoints[LIST] = pageOf([template({ status: 'ARCHIVED' })])
      await click('修改')
      expect(pageText()).toContain(ARCHIVED_NOTICE)
      expect(calls(LIST)).toHaveLength(2)
      expect(rowButtons()).toEqual(['預覽'])
    })

    it('VERSION_CONFLICT 重新載入後才發現已封存', async () => {
      await saveAndFail('VERSION_CONFLICT')
      endpoints['GET /templates/7'] = jsonResponse(200, template({ status: 'ARCHIVED' }))
      endpoints[LIST] = pageOf([template({ status: 'ARCHIVED' })])
      await click('重新載入')
      expect(pageText()).toContain(ARCHIVED_NOTICE)
      expectArchived()
    })
  })

  describe('表單開啟時被降為 VIEWER', () => {
    const NOTICE = '沒有修改模板的權限'

    function expectNoPermission() {
      expect(field('content').value).toBe('我的內容')
      expect(field('content').readOnly).toBe(true)
      expect(field('content').disabled).toBe(false)
      expect(saveButton().disabled).toBe(true)
      expect(rowButtons()).toEqual(['預覽'])
    }

    it('儲存被拒絕後停用儲存，輸入仍可複製', async () => {
      endpoints['PUT /templates/7'] = problem(403, 'FORBIDDEN')
      await open()
      await click('修改')
      await fill({ content: '我的內容' })
      endpoints['GET /me'] = jsonResponse(200, me('VIEWER'))
      await submit()
      expect(pageText()).toContain(NOTICE)
      expectNoPermission()
      await submit()
      expect(calls('PUT /templates/7')).toHaveLength(1)
    })

    it('因其他請求得知角色改變時也相同', async () => {
      endpoints['GET /x'] = problem(403, 'FORBIDDEN')
      await open()
      await click('新增模板')
      await fill({ content: '我的內容' })
      endpoints['GET /me'] = jsonResponse(200, me('VIEWER'))
      await request('GET', '/x').catch(() => {})
      await settle()
      expect(pageText()).toContain(NOTICE)
      expectNoPermission()
    })
  })

  describe('關閉表單', () => {
    it('沒有修改時直接關閉，改回原本的內容也算沒有修改', async () => {
      await open()
      await click('修改')
      await fill({ content: '新內容' })
      await fill({ content: template().content })
      await click('關閉')
      expect(form()).toBeNull()
    })

    it.each([
      ['關閉按鈕', () => click('關閉')],
      [
        '右上角的關閉',
        async () => {
          document.querySelector('.p-dialog-close-button').click()
          await settle()
        },
      ],
    ])('有未儲存的修改時，%s 會先確認', async (name, close) => {
      await open()
      await click('修改')
      await fill({ content: '新內容' })
      await close()
      expect(pageText()).toContain('尚未儲存')
      await click('繼續編輯')
      expect(field('content').value).toBe('新內容')

      await close()
      await click('放棄並關閉')
      expect(form()).toBeNull()
    })

    it('按 Esc 會先確認，在確認視窗按 Esc 只關閉確認視窗', async () => {
      // 對話框在開啟動畫開始後才監聽鍵盤
      await open('/templates', { transition: false })
      const pressEscape = () =>
        document.dispatchEvent(new KeyboardEvent('keydown', { code: 'Escape' }))
      await click('新增模板')
      await fill({ name: '通知' })
      pressEscape()
      await vi.waitFor(() => expect(button('放棄並關閉')).toBeDefined())
      pressEscape()
      await vi.waitFor(() => expect(button('放棄並關閉')).toBeUndefined())
      expect(field('name').value).toBe('通知')
      pressEscape()
      await vi.waitFor(() => expect(button('放棄並關閉')).toBeDefined())
    })

    it('衝突後保留的輸入還沒儲存，關閉前也會確認', async () => {
      endpoints['PUT /templates/7'] = problem(409, 'VERSION_CONFLICT')
      await open()
      await click('修改')
      await fill({ content: '我的內容' })
      await submit()
      await click('重新載入')
      await click('關閉')
      expect(button('放棄並關閉')).toBeDefined()
      expect(form()).not.toBeNull()
    })
  })

  describe('啟用與封存', () => {
    it('啟用後更新列表', async () => {
      endpoints['POST /templates/7/activate'] = jsonResponse(200, template())
      await open()
      endpoints[LIST] = pageOf([template({ status: 'ACTIVE' })])
      await click('啟用')
      expect(pageText()).toContain('模板已啟用')
      expect(rowButtons()).toEqual(['預覽', '修改', '封存'])
    })

    it('封存前先確認，取消時不送出', async () => {
      endpoints['POST /templates/7/archive'] = jsonResponse(200, template())
      await open()
      await click('封存')
      expect(pageText()).toContain('封存後無法復原')
      await click('取消')
      expect(calls('POST /templates/7/archive')).toHaveLength(0)

      await click('封存')
      document.querySelector('.p-confirmdialog-accept-button').click()
      await settle()
      expect(calls('POST /templates/7/archive')).toHaveLength(1)
      expect(calls(LIST)).toHaveLength(2)
    })

    it.each([
      ['回到上一頁', () => router.back()],
      ['登出', () => auth.logout()],
    ])('%s時關閉封存的確認視窗', async (name, leave) => {
      await open('/quota')
      await router.push('/templates')
      await settle()
      await click('封存')
      expect(document.querySelector('.p-confirmdialog')).not.toBeNull()
      leave()
      await vi.waitFor(() => expect(router.currentRoute.value.name).not.toBe('templates'))
      await settle()
      expect(document.querySelector('.p-confirmdialog')).toBeNull()
      expect(calls('POST /templates/7/archive')).toHaveLength(0)
    })

    it.each(['INVALID_STATE', 'VERSION_CONFLICT'])('%s 時顯示錯誤並更新列表', async (code) => {
      endpoints['POST /templates/7/activate'] = problem(409, code)
      await open()
      endpoints[LIST] = pageOf([template({ status: 'ARCHIVED' })])
      await click('啟用')
      expect(document.querySelector('.p-toast-message-error')).not.toBeNull()
      expect(calls('POST /templates/7/activate')).toHaveLength(1)
      expect(rowButtons()).toEqual(['預覽'])
    })
  })

  describe('預覽', () => {
    const PREVIEW = 'POST /templates/7/preview'
    const result = () => document.querySelector('[aria-label="預覽結果"]')?.textContent
    const preview = (segments) =>
      jsonResponse(200, { content: '後端的內容', encoding: 'UCS2', length: 99, segments })

    it('VIEWER 可以預覽，顯示後端的結果，變數改變後清除', async () => {
      endpoints['GET /me'] = jsonResponse(200, me('VIEWER'))
      endpoints[PREVIEW] = preview(2)
      await open()
      await click('預覽')
      await fill({ 'variables.code': '1234' })
      await submit()
      expect(bodyOf(calls(PREVIEW)[0])).toEqual({ variables: { code: '1234' } })
      expect(result()).toMatch(/後端的內容.*UCS-2.*99.*2/)
      await fill({ 'variables.code': '12345' })
      expect(result()).toBeUndefined()
    })

    it('變數改變後，較晚回來的舊結果不顯示', async () => {
      let respond
      endpoints[PREVIEW] = () => new Promise((resolve) => (respond = resolve))
      await open()
      await click('預覽')
      await submit()
      await fill({ 'variables.code': '1' })
      respond(preview(1))
      await settle()
      expect(result()).toBeUndefined()
      expect(saveButton().disabled).toBe(false)
    })

    it('缺少變數標示在欄位，內容過長顯示在上方', async () => {
      endpoints[PREVIEW] = problem(400, 'VALIDATION_FAILED', [
        { field: 'variables.code', message: '缺少變數或值為空白' },
      ])
      await open()
      await click('預覽')
      await submit()
      expect(fieldError('variables.code')).toBe('缺少變數或值為空白')

      endpoints[PREVIEW] = problem(422, 'MESSAGE_TOO_LONG')
      await submit()
      expect(pageText()).toContain('不可超過 5 段')
      expect(fieldError('variables.code')).toBeUndefined()
    })

    it('沒有變數時直接顯示結果', async () => {
      endpoints['GET /templates/7'] = jsonResponse(
        200,
        template({ content: '您好', variables: [] }),
      )
      endpoints[PREVIEW] = preview(1)
      await open()
      await click('預覽')
      expect(result()).toContain('後端的內容')
    })
  })
})
