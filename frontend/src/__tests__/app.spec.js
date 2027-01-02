import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { request } from '@/api/client'
import { openApp, settle } from '@/testing/app'
import { callsTo, jsonResponse, me, problem, stubApi, tokenOf } from '@/testing/helpers'

const TOKEN_KEY = 'notifyhub.token'

// 使用真正的 client、登入狀態與路由，只替換 fetch
describe('登入流程', () => {
  let wrapper
  let auth
  let router

  beforeEach(() => {
    sessionStorage.clear()
    vi.stubGlobal('matchMedia', () => ({ addEventListener() {}, removeEventListener() {} }))
  })

  afterEach(() => {
    wrapper?.unmount()
    vi.unstubAllGlobals()
  })

  async function open(path, token) {
    ;({ wrapper, auth, router } = await openApp(path, token))
  }

  const path = () => router.currentRoute.value.fullPath
  const field = (id) => document.getElementById(id)
  const fieldError = (id) => document.querySelector(`[data-error="${id}"]`)?.textContent

  function fill(values) {
    for (const [id, value] of Object.entries(values)) {
      field(id).value = value
      field(id).dispatchEvent(new Event('input'))
    }
  }

  async function submit() {
    // 對話框開啟時，後方的畫面也可能有表單
    const form = document.querySelector('.p-dialog form') ?? document.querySelector('form')
    form.dispatchEvent(new Event('submit', { cancelable: true }))
    await settle()
  }

  describe('權限', () => {
    const ALL = ['/', '/batches', '/batches/1', '/messages', '/messages/1', '/templates']
    const EVERYONE = [...ALL, '/quota', '/reports']
    const SENDERS = ['/send', '/batches/new']

    it.each([
      ['ADMIN', [...EVERYONE, ...SENDERS, '/members'], []],
      ['OPERATOR', [...EVERYONE, ...SENDERS], ['/members']],
      ['VIEWER', EVERYONE, [...SENDERS, '/members']],
    ])('%s', async (role, allowed, denied) => {
      stubApi({ 'GET /me': jsonResponse(200, me(role)) })
      await open('/', 'token-1')
      for (const target of allowed) {
        await router.push(target)
        expect(path()).toBe(target)
      }
      for (const target of denied) {
        await router.push('/quota')
        await router.push(target)
        expect(path()).toBe('/')
      }
    })

    it('未登入時轉到登入頁並保留路徑', async () => {
      const fetchMock = stubApi({})
      await open('/messages?status=FAILED')
      expect(router.currentRoute.value.name).toBe('login')
      expect(router.currentRoute.value.query.redirect).toBe('/messages?status=FAILED')
      expect(fetchMock).not.toHaveBeenCalled()
    })

    it('已登入時離開登入頁，未知的路徑回總覽', async () => {
      stubApi({ 'GET /me': jsonResponse(200, me()) })
      await open('/login', 'token-1')
      expect(path()).toBe('/')
      await router.push('/quota')
      await router.push('/no/such/page')
      expect(path()).toBe('/')
    })
  })

  describe('啟動', () => {
    it('讀取 /me 後顯示企業、姓名與角色', async () => {
      const fetchMock = stubApi({ 'GET /me': jsonResponse(200, me('VIEWER')) })
      await open('/quota', 'token-1')
      expect(path()).toBe('/quota')
      for (const text of ['測試企業', '測試會員', '檢視者', '登出']) {
        expect(wrapper.text()).toContain(text)
      }
      expect(callsTo(fetchMock, 'GET /me')).toHaveLength(1)
    })

    it('UNAUTHENTICATED 清除 token 並回登入頁', async () => {
      stubApi({ 'GET /me': problem(401, 'UNAUTHENTICATED') })
      await open('/quota', 'token-1')
      expect(path()).toBe('/login?redirect=/quota')
      expect(wrapper.text()).toContain('登入已失效')
      expect(sessionStorage.getItem(TOKEN_KEY)).toBeNull()
    })

    it.each([
      ['網路錯誤', null, '無法連線'],
      ['後端沒開', () => new Response('', { status: 500 }), '伺服器目前無法使用'],
      ['INTERNAL_ERROR', () => problem(500, 'INTERNAL_ERROR'), '系統發生錯誤'],
      ['FORBIDDEN', () => problem(403, 'FORBIDDEN'), '權限'],
    ])('%s 時保留 token，重試後回到原畫面', async (name, failure, message) => {
      const endpoints = failure ? { 'GET /me': failure } : {}
      const fetchMock = stubApi(endpoints)
      await open('/quota', 'token-1')
      expect(wrapper.text()).toContain(message)
      expect(sessionStorage.getItem(TOKEN_KEY)).toBe('token-1')
      expect(fetchMock).toHaveBeenCalledTimes(1)

      const retry = () => wrapper.findAll('button').find((button) => button.text() === '重試')
      await retry().trigger('click')
      await settle()
      expect(fetchMock).toHaveBeenCalledTimes(2)
      expect(wrapper.text()).toContain(message)

      endpoints['GET /me'] = jsonResponse(200, me())
      await retry().trigger('click')
      await settle()
      expect(path()).toBe('/quota')
      expect(wrapper.text()).toContain('測試企業')
    })

    const click = (label) =>
      wrapper
        .findAll('button')
        .find((button) => button.text() === label)
        .trigger('click')

    it('讀取失敗時可以登出，回到登入頁且不保留原路徑', async () => {
      stubApi({})
      await open('/quota', 'token-1')
      await click('登出')
      await settle()
      expect(path()).toBe('/login')
      expect(field('email')).not.toBeNull()
      expect(wrapper.text()).not.toContain('載入中')
      expect(sessionStorage.getItem(TOKEN_KEY)).toBeNull()
    })

    it('登出後舊的讀取才失敗時，仍留在登入頁', async () => {
      let failOld
      const endpoints = {}
      stubApi(endpoints)
      await open('/quota', 'token-1')
      endpoints['GET /me'] = () => new Promise((resolve, reject) => (failOld = reject))
      await click('重試')
      await settle()
      await click('登出')
      await settle()
      failOld(new TypeError('Failed to fetch'))
      await settle()
      expect(path()).toBe('/login')
    })

    it('重試沒有回應時也能登出，舊的失敗不影響重新登入', async () => {
      const endpoints = {}
      stubApi(endpoints)
      await open('/quota', 'token-1')
      let failOld
      endpoints['GET /me'] = () => new Promise((resolve, reject) => (failOld = reject))
      await click('重試')
      await settle()
      await click('登出')
      await settle()
      expect(path()).toBe('/login')

      endpoints['POST /auth/login'] = jsonResponse(200, { accessToken: 'token-2' })
      endpoints['GET /me'] = jsonResponse(200, me())
      fill({ email: 'admin@example.com', password: 'test password 1' })
      await submit()
      expect(path()).toBe('/')
      failOld(new TypeError('Failed to fetch'))
      await settle()
      expect(path()).toBe('/')
      expect(wrapper.text()).toContain('測試企業')
      expect(auth.loadFailure).toBeNull()
    })
  })

  describe('登入頁', () => {
    it('登入後回到原畫面', async () => {
      const fetchMock = stubApi({
        'POST /auth/login': jsonResponse(200, { accessToken: 'token-1' }),
        'GET /me': jsonResponse(200, me()),
      })
      await open('/messages/12')
      fill({ email: 'admin@example.com', password: 'test password 1' })
      await submit()
      expect(path()).toBe('/messages/12')
      expect(tokenOf(callsTo(fetchMock, 'GET /me')[0])).toBe('Bearer token-1')
    })

    it('不會前往站外網址', async () => {
      stubApi({
        'POST /auth/login': jsonResponse(200, { accessToken: 'token-1' }),
        'GET /me': jsonResponse(200, me()),
      })
      await open('/login?redirect=//example.com')
      await submit()
      expect(path()).toBe('/')
    })

    it('不檢查密碼長度，由後端判斷', async () => {
      const fetchMock = stubApi({ 'POST /auth/login': problem(401, 'INVALID_CREDENTIALS') })
      await open('/login')
      fill({ email: 'admin@example.com', password: 'x' })
      await submit()
      expect(callsTo(fetchMock, 'POST /auth/login')).toHaveLength(1)
    })

    it('密碼錯誤時留在登入頁', async () => {
      stubApi({ 'POST /auth/login': problem(401, 'INVALID_CREDENTIALS') })
      await open('/login?redirect=/quota')
      await submit()
      expect(path()).toBe('/login?redirect=/quota')
      expect(wrapper.text()).toContain('密碼錯誤')
      expect(auth.token).toBeNull()
    })

    it('送出期間停用按鈕，連按只送出一次', async () => {
      let respond
      const fetchMock = stubApi({
        'POST /auth/login': () => new Promise((resolve) => (respond = resolve)),
      })
      await open('/login')
      await submit()
      await submit()
      expect(document.querySelector('button[type=submit]').disabled).toBe(true)
      expect(fetchMock).toHaveBeenCalledTimes(1)
      respond(problem(401, 'INVALID_CREDENTIALS'))
      await settle()
      expect(document.querySelector('button[type=submit]').disabled).toBe(false)
    })
  })

  describe('註冊', () => {
    const form = {
      organizationName: '測試企業',
      name: '測試會員',
      email: 'admin@example.com',
      password: 'test password 1',
      confirmation: 'test password 1',
    }

    it('成功後自動登入', async () => {
      const fetchMock = stubApi({
        'POST /auth/register': jsonResponse(201, me()),
        'POST /auth/login': jsonResponse(200, { accessToken: 'token-1' }),
        'GET /me': jsonResponse(200, me()),
      })
      await open('/register')
      fill(form)
      await submit()
      expect(path()).toBe('/')
      expect(JSON.parse(callsTo(fetchMock, 'POST /auth/login')[0][1].body)).toEqual({
        email: form.email,
        password: form.password,
      })
    })

    it('自動登入失敗時請使用者登入', async () => {
      stubApi({ 'POST /auth/register': jsonResponse(201, me()) })
      await open('/register')
      fill(form)
      await submit()
      expect(path()).toBe('/login')
      expect(wrapper.text()).toContain('註冊成功')
    })

    it('錯誤標示在欄位', async () => {
      const endpoints = { 'POST /auth/register': problem(409, 'DUPLICATE_EMAIL') }
      const fetchMock = stubApi(endpoints)
      await open('/register')
      fill({ ...form, password: 'too short', confirmation: 'too short' })
      await submit()
      expect(fieldError('password')).toBe('密碼至少 12 個字元')
      fill({ ...form, confirmation: '不同的密碼' })
      await submit()
      expect(fieldError('confirmation')).toContain('不同')
      expect(fetchMock).not.toHaveBeenCalled()

      fill(form)
      await submit()
      expect(fieldError('email')).toContain('已被使用')

      endpoints['POST /auth/register'] = problem(400, 'VALIDATION_FAILED', [
        { field: 'password', message: '密碼太短' },
      ])
      await submit()
      expect(fieldError('password')).toBe('密碼太短')
      expect(fieldError('email')).toBeUndefined()
    })
  })

  describe('使用中的登入狀態', () => {
    it('token 失效時回登入頁，重新登入後回到原畫面', async () => {
      stubApi({
        'GET /me': jsonResponse(200, me()),
        'GET /x': problem(401, 'UNAUTHENTICATED'),
        'POST /auth/login': jsonResponse(200, { accessToken: 'token-2' }),
      })
      await open('/messages?page=2', 'token-1')
      await Promise.allSettled([request('GET', '/x'), request('GET', '/x')])
      await settle()
      expect(router.currentRoute.value.name).toBe('login')
      expect(wrapper.text()).toContain('登入已失效')
      await submit()
      expect(path()).toBe('/messages?page=2')
    })

    it('登出後清除 token，不保留原路徑', async () => {
      stubApi({ 'GET /me': jsonResponse(200, me()) })
      await open('/quota', 'token-1')
      await wrapper
        .findAll('button')
        .find((button) => button.text() === '登出')
        .trigger('click')
      await settle()
      expect(path()).toBe('/login')
      expect(wrapper.text()).not.toContain('登入已失效')
      expect(sessionStorage.getItem(TOKEN_KEY)).toBeNull()
    })

    it('FORBIDDEN 更新選單，沒有權限時回總覽，同時多個只重讀一次', async () => {
      const endpoints = {
        'GET /me': jsonResponse(200, me('ADMIN')),
        'GET /x': problem(403, 'FORBIDDEN'),
      }
      const fetchMock = stubApi(endpoints)
      await open('/members', 'token-1')
      expect(wrapper.find('nav').text()).toContain('會員管理')

      endpoints['GET /me'] = jsonResponse(200, me('VIEWER'))
      await Promise.allSettled([request('GET', '/x'), request('GET', '/x')])
      await settle()
      expect(path()).toBe('/')
      expect(wrapper.find('nav').text()).not.toContain('會員管理')
      expect(callsTo(fetchMock, 'GET /me')).toHaveLength(2)
    })

    it('仍有權限時留在原畫面', async () => {
      stubApi({
        'GET /me': jsonResponse(200, me('VIEWER')),
        'GET /x': problem(403, 'FORBIDDEN'),
      })
      await open('/quota', 'token-1')
      await request('GET', '/x').catch(() => {})
      await settle()
      expect(path()).toBe('/quota')
    })

    it('重新讀取 /me 也被拒絕時不會一直重試', async () => {
      const endpoints = {
        'GET /me': jsonResponse(200, me()),
        'GET /x': problem(403, 'FORBIDDEN'),
      }
      const fetchMock = stubApi(endpoints)
      await open('/quota', 'token-1')
      endpoints['GET /me'] = problem(403, 'FORBIDDEN')
      await request('GET', '/x').catch(() => {})
      await settle()
      expect(callsTo(fetchMock, 'GET /me')).toHaveLength(2)
      expect(path()).toBe('/quota')
      expect(auth.token).toBe('token-1')
    })
  })

  describe('修改密碼', () => {
    const passwords = {
      currentPassword: 'test password 1',
      newPassword: 'test password 2',
      confirmation: 'test password 2',
    }

    async function openDialog() {
      await open('/quota', 'token-1')
      await wrapper.find('button[aria-haspopup]').trigger('click')
      await settle()
      document.querySelector('[role=menuitem] a, [role=menuitem] .p-menu-item-content').click()
      await settle()
    }

    it('成功後換上新的 token，留在原畫面', async () => {
      const fetchMock = stubApi({
        'GET /me': jsonResponse(200, me()),
        // 修改期間，其他請求會因舊 token 失效而收到 401
        'PUT /me/password': async () => {
          await request('GET', '/x').catch(() => {})
          return jsonResponse(204)
        },
        'GET /x': problem(401, 'UNAUTHENTICATED'),
        'POST /auth/login': jsonResponse(200, { accessToken: 'token-2' }),
      })
      await openDialog()
      fill(passwords)
      await submit()
      expect(path()).toBe('/quota')
      expect(sessionStorage.getItem(TOKEN_KEY)).toBe('token-2')
      expect(JSON.parse(callsTo(fetchMock, 'POST /auth/login')[0][1].body)).toEqual({
        email: 'admin@example.com',
        password: passwords.newPassword,
      })
      expect(document.body.textContent).toContain('密碼已更新')
    })

    it('目前密碼錯誤標示在欄位，token 不變', async () => {
      const fetchMock = stubApi({
        'GET /me': jsonResponse(200, me()),
        'PUT /me/password': problem(400, 'VALIDATION_FAILED', [
          { field: 'currentPassword', message: '目前密碼錯誤' },
        ]),
      })
      await openDialog()
      fill(passwords)
      await submit()
      expect(fieldError('currentPassword')).toBe('目前密碼錯誤')
      expect(path()).toBe('/quota')
      expect(auth.token).toBe('token-1')
      expect(callsTo(fetchMock, 'POST /auth/login')).toHaveLength(0)
    })

    it('新密碼先在前端檢查，目前密碼不檢查；後端的錯誤仍顯示', async () => {
      const fetchMock = stubApi({
        'GET /me': jsonResponse(200, me()),
        'PUT /me/password': problem(400, 'VALIDATION_FAILED', [
          { field: 'newPassword', message: '後端的說明' },
        ]),
      })
      await openDialog()
      fill({ currentPassword: 'old', newPassword: 'too short', confirmation: 'too short' })
      await submit()
      expect(fieldError('newPassword')).toBe('密碼至少 12 個字元')
      expect(fieldError('currentPassword')).toBeUndefined()
      expect(callsTo(fetchMock, 'PUT /me/password')).toHaveLength(0)

      fill({ ...passwords, currentPassword: 'old' })
      await submit()
      expect(callsTo(fetchMock, 'PUT /me/password')).toHaveLength(1)
      expect(fieldError('newPassword')).toBe('後端的說明')
    })

    it('token 已失效時回登入頁', async () => {
      stubApi({
        'GET /me': jsonResponse(200, me()),
        'PUT /me/password': problem(401, 'UNAUTHENTICATED'),
      })
      await openDialog()
      fill(passwords)
      await submit()
      expect(path()).toBe('/login?redirect=/quota')
    })

    it('密碼已更新但無法換 token 時，請使用者以新密碼登入', async () => {
      stubApi({ 'GET /me': jsonResponse(200, me()), 'PUT /me/password': jsonResponse(204) })
      await openDialog()
      fill(passwords)
      await submit()
      expect(path()).toBe('/login?redirect=/quota')
      expect(wrapper.text()).toContain('以新密碼登入')
    })
  })
})
