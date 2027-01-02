import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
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

const LIST = 'GET /members?page=0&size=20'
const CREATE = 'POST /members'
const PASSWORD = 'initial password 1'

const member = (overrides) => ({
  id: 2,
  email: 'amy@example.com',
  name: '示範員工',
  role: 'OPERATOR',
  status: 'ACTIVE',
  createdAt: '2026-12-31T16:00:00Z',
  ...overrides,
})
const self = member({ id: 1, email: 'admin@example.com', name: '測試會員', role: 'ADMIN' })
const pageOf = (items, totalItems = items.length) =>
  jsonResponse(200, { items, page: 0, size: 20, totalItems })
const noResponse = () => Promise.reject(new TypeError('Failed to fetch'))

describe('會員管理', () => {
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
      [LIST]: pageOf([member(), self]),
      'GET /members/1': jsonResponse(200, self),
      'GET /members/2': jsonResponse(200, member()),
    }
    fetchMock = stubApi(endpoints)
  })

  afterEach(() => {
    wrapper?.unmount()
    vi.unstubAllGlobals()
  })

  const calls = (endpoint) => callsTo(fetchMock, endpoint)
  const body = (endpoint, index = 0) => JSON.parse(calls(endpoint)[index][1].body)
  const path = () => router.currentRoute.value.fullPath
  const row = (name) => wrapper.findAll('tbody tr').find((tr) => tr.text().includes(name))
  const labels = (name) =>
    row(name)
      .findAll('button')
      .map((b) => b.text())
  const dialog = () => document.querySelector('.p-dialog:not(.p-confirmdialog)')
  const toast = () => document.querySelector('.p-toast').textContent

  async function open(url = '/members') {
    ;({ wrapper, router, auth } = await openApp(url, 'token-1'))
  }

  async function rowClick(name, label) {
    await row(name)
      .findAll('button')
      .find((b) => b.text() === label)
      .trigger('click')
    await settle()
  }

  /** 送出後等待，回傳讓請求得到結果的函式。 */
  function hold(endpoint) {
    let respond
    endpoints[endpoint] = () => new Promise((resolve) => (respond = resolve))
    return async (response) => {
      respond(response)
      await settle()
    }
  }

  async function leave() {
    await router.push('/templates')
    await settle()
  }

  async function comeBack(url = '/members') {
    await router.push(url)
    await settle()
  }

  /** 以測試會員重新登入，id 不同時為換人登入。 */
  async function signIn(id = 1) {
    endpoints['POST /auth/login'] = jsonResponse(200, { accessToken: 'token-2' })
    endpoints['GET /me'] = jsonResponse(200, { ...me('ADMIN'), id })
    await auth.login('admin@example.com', PASSWORD)
  }

  describe('列表', () => {
    it('顯示會員，自己那一列只能修改並說明原因', async () => {
      await open()
      const text = row('示範員工').text()
      for (const part of ['amy@example.com', '操作人員', '啟用中', '2027-01-01 00:00']) {
        expect(text).toContain(part)
      }
      expect(labels('示範員工')).toEqual(['修改', '重設密碼', '停用'])
      expect(labels('測試會員')).toEqual(['修改'])
      expect(row('測試會員').text()).toContain('這是您的帳號，不可停用')
    })

    it.each(['OPERATOR', 'VIEWER'])('%s 直接輸入網址時回到總覽', async (role) => {
      endpoints['GET /me'] = jsonResponse(200, me(role))
      await open()
      expect(path()).toBe('/')
      expect(calls(LIST)).toHaveLength(0)
    })

    it('狀態與頁碼放在網址，不合法時用預設值，超出範圍時到最後一頁', async () => {
      await open('/members?status=X&page=0')
      expect(calls(LIST)).toHaveLength(1)
      const disabled = 'GET /members?page=0&size=20&status=DISABLED'
      endpoints[disabled] = pageOf([member({ status: 'DISABLED' })])
      wrapper.findComponent(Select).vm.$emit('update:modelValue', 'DISABLED')
      wrapper.findComponent(Select).vm.$emit('change')
      await settle()
      expect(path()).toBe('/members?status=DISABLED')
      expect(labels('示範員工')).toEqual(['修改', '重設密碼', '啟用'])

      endpoints['GET /members?page=8&size=20&status=DISABLED'] = pageOf([], 1)
      await router.push('/members?status=DISABLED&page=9')
      await settle()
      expect(path()).toBe('/members?status=DISABLED')
    })

    it('讀取失敗時可以重新讀取', async () => {
      endpoints[LIST] = problem(500, 'INTERNAL_ERROR')
      await open()
      expect(pageText()).toContain('系統發生錯誤')
      endpoints[LIST] = pageOf([member()])
      await click('重新讀取')
      expect(row('示範員工')).toBeDefined()
    })
  })

  describe('新增', () => {
    const form = {
      email: ' New@Example.com ',
      name: '新會員',
      password: PASSWORD,
      confirmation: PASSWORD,
    }
    const created = member({ id: 3, email: 'new@example.com', name: '新會員' })
    const submit = () => submitForm('#create-member')

    async function openForm(url) {
      await open(url)
      await click('新增會員')
      await fill(form)
    }

    /** 第一次沒有收到回應，之後列表中也沒有，表單保留。 */
    async function openUncertain() {
      endpoints[CREATE] = noResponse
      await openForm()
      await submit()
      expect(pageText()).toContain('目前列表中沒有這個 Email')
    }

    it('連按只送一次，成功後清除篩選並顯示新會員', async () => {
      endpoints['GET /members?page=0&size=20&status=DISABLED'] = pageOf([])
      const respond = hold(CREATE)
      await openForm('/members?status=DISABLED')
      await submit()
      await submit()
      expect(calls(CREATE)).toHaveLength(1)
      expect(button('關閉').disabled).toBe(true)
      expect(body(CREATE)).toEqual({
        email: form.email,
        name: '新會員',
        role: 'OPERATOR',
        password: PASSWORD,
      })
      endpoints[LIST] = pageOf([created, self])
      await respond(jsonResponse(201, created))
      expect(dialog()).toBeNull()
      expect(path()).toBe('/members')
      expect(row('新會員')).toBeDefined()
      expect(toast()).toContain('會員已建立')
    })

    it('密碼先在前端檢查，後端的錯誤標示在欄位', async () => {
      await openForm()
      await fill({ password: 'short', confirmation: 'short' })
      await submit()
      expect(fieldError('password')).toBe('密碼至少 12 個字元')
      await fill({ password: PASSWORD, confirmation: 'other' })
      await submit()
      expect(fieldError('confirmation')).toBe('兩次輸入的密碼不同')
      expect(calls(CREATE)).toHaveLength(0)

      await fill(form)
      endpoints[CREATE] = problem(400, 'VALIDATION_FAILED', [
        { field: 'email', message: '格式錯誤' },
        { field: 'password', message: '後端的說明' },
      ])
      await submit()
      expect(fieldError('email')).toBe('格式錯誤')
      expect(fieldError('password')).toBe('後端的說明')

      endpoints[CREATE] = problem(409, 'DUPLICATE_EMAIL')
      await submit()
      expect(fieldError('email')).toBe('此 Email 已被使用。')
      expect(calls(LIST)).toHaveLength(1)
    })

    it('密碼欄位不讓瀏覽器填入既有的密碼，關閉後清除', async () => {
      await openForm()
      for (const id of ['password', 'confirmation']) {
        expect(field(id).getAttribute('autocomplete')).toBe('new-password')
      }
      await click('關閉')
      await click('新增會員')
      expect(field('password').value).toBe('')
      expect(field('confirmation').value).toBe('')
    })

    it.each([
      ['沒有回應', noResponse],
      ['5xx', () => problem(500, 'INTERNAL_ERROR')],
    ])('%s後不重送，比對時忽略大小寫與前後空白，找到就關閉表單', async (title, response) => {
      endpoints[CREATE] = () => {
        endpoints[LIST] = pageOf([member({ ...created, email: ' NEW@example.com ' }), self])
        return response()
      }
      await openForm()
      await submit()
      expect(calls(CREATE)).toHaveLength(1)
      expect(dialog()).toBeNull()
      expect(toast()).toContain('列表中已有這個 Email 的會員')
      expect(toast()).not.toContain('會員已建立')
      expect(row('新會員')).toBeDefined()
    })

    it('沒找到時保留表單，相同 Email 再送不需確認', async () => {
      await openUncertain()
      expect(field('password').value).toBe(PASSWORD)
      endpoints[CREATE] = jsonResponse(201, created)
      await submit()
      expect(confirmDialog()).toBeNull()
      expect(calls(CREATE)).toHaveLength(2)
      expect(dialog()).toBeNull()
    })

    it.each([
      ['直接再送', async () => {}],
      [
        '關閉表單後重新填寫',
        async () => {
          await click('關閉')
          await click('新增會員')
          await fill({ ...form, email: 'NEW@example.com' })
        },
      ],
    ])('沒有回應後%s收到 DUPLICATE_EMAIL，說明可能是剛才已建立並更新列表', async (title, again) => {
      await openUncertain()
      await again()
      endpoints[CREATE] = problem(409, 'DUPLICATE_EMAIL')
      endpoints[LIST] = pageOf([created, self])
      await submit()
      expect(fieldError('email')).toContain('可能是剛才已建立')
      expect(row('新會員')).toBeDefined()
    })

    it('改用其他 Email 前先確認，取消就不送出', async () => {
      await openUncertain()
      endpoints[CREATE] = jsonResponse(201, created)
      await fill({ email: 'other@example.com' })
      await submit()
      expect(confirmDialog().textContent).toContain('new@example.com 可能已建立')
      expect(calls(CREATE)).toHaveLength(1)
      await accept()
      expect(calls(CREATE)).toHaveLength(2)
    })

    it('列表也讀取失敗時，確認之前不能再送出', async () => {
      endpoints[CREATE] = () => {
        endpoints[LIST] = noResponse
        return noResponse()
      }
      await openForm()
      await submit()
      expect(pageText()).toContain('確認之前不能再次送出')
      await submit()
      expect(calls(CREATE)).toHaveLength(1)
      endpoints[LIST] = pageOf([self])
      await click('重新確認')
      expect(pageText()).toContain('目前列表中沒有這個 Email')
      await submit()
      expect(calls(CREATE)).toHaveLength(2)
    })

    it('送出途中離開，以 toast 說明可能已建立；登出後不提示', async () => {
      const respond = hold(CREATE)
      await openForm()
      await submit()
      await router.push('/templates')
      await settle()
      await respond(problem(500, 'INTERNAL_ERROR'))
      expect(toast()).toContain('會員可能已建立')
      wrapper.unmount()

      const respondLater = hold(CREATE)
      await openForm()
      await submit()
      auth.logout()
      await settle()
      await respondLater(jsonResponse(201, created))
      expect(pageText()).not.toContain('會員已建立')
    })

    it('送出途中離開又回來，得知成功後重新讀取，保留篩選與頁碼', async () => {
      const filtered = 'GET /members?page=1&size=20&status=ACTIVE'
      endpoints[filtered] = pageOf([member()], 21)
      const respond = hold(CREATE)
      await openForm()
      await submit()
      await leave()
      await comeBack('/members?status=ACTIVE&page=2')
      expect(calls(filtered)).toHaveLength(1)
      endpoints[filtered] = pageOf([member(), member({ id: 4, name: '原本在第 1 頁' })], 22)
      await respond(jsonResponse(201, created))
      expect(toast()).toContain('會員已建立')
      expect(calls(filtered)).toHaveLength(2)
      expect(row('原本在第 1 頁')).toBeDefined()
      expect(path()).toBe('/members?status=ACTIVE&page=2')

      // 已確定建立，不再視為結果不明
      await click('新增會員')
      await fill({ ...form, email: 'other@example.com' })
      endpoints[CREATE] = problem(403, 'FORBIDDEN')
      await submit()
      expect(confirmDialog()).toBeNull()
      expect(toast()).toContain('新增會員失敗')
    })

    it('送出途中離開，被明確拒絕時說明失敗，也不再視為可能已建立', async () => {
      const respond = hold(CREATE)
      await openForm()
      await submit()
      await leave()
      await comeBack()
      await respond(problem(409, 'DUPLICATE_EMAIL'))
      expect(toast()).toContain('新增會員失敗')
      expect(toast()).not.toContain('可能')
      await click('新增會員')
      await fill(form)
      await submitWith(problem(409, 'DUPLICATE_EMAIL'))
      expect(fieldError('email')).toBe('此 Email 已被使用。')
    })

    async function submitWith(response) {
      endpoints[CREATE] = response
      await submit()
    }

    it('第一次就沒有權限時說明失敗；先前沒有回應時改為說明可能已建立', async () => {
      await openForm()
      await submitWith(problem(403, 'FORBIDDEN'))
      expect(toast()).toContain('新增會員失敗')
      expect(pageText()).not.toContain('可能已建立')
      wrapper.unmount()

      await openUncertain()
      await submitWith(() => {
        endpoints['GET /me'] = jsonResponse(200, me('VIEWER'))
        return problem(403, 'FORBIDDEN')
      })
      expect(path()).toBe('/')
      expect(toast()).toContain('會員可能已建立')
      expect(toast()).toContain('您沒有執行此操作的權限')
      expect(toast()).not.toContain('失敗')
    })

    it('沒有回應後再送被拒絕，仍在表單時保留可能已建立的說明', async () => {
      await openUncertain()
      await submitWith(problem(403, 'FORBIDDEN'))
      expect(dialog().textContent).toContain('會員可能已建立')
      expect(dialog().textContent).toContain('您沒有執行此操作的權限')
    })

    it.each([
      [false, '新增會員失敗', '會員可能已建立'],
      [true, '會員可能已建立', '失敗'],
    ])(
      '離開並重新登入後才收到 UNAUTHENTICATED，先前沒有回應：%s',
      async (uncertain, expected, unexpected) => {
        if (uncertain) await openUncertain()
        else await openForm()
        const respond = hold(CREATE)
        await submit()
        await leave()
        auth.handleUnauthenticated()
        await signIn()
        await comeBack()
        await respond(problem(401, 'UNAUTHENTICATED'))
        expect(toast()).toContain(expected)
        expect(toast()).not.toContain(unexpected)
      },
    )

    describe('沒有回應後離開會員管理再回來', () => {
      const duplicate = () => problem(409, 'DUPLICATE_EMAIL')

      async function createAgain(response) {
        await click('新增會員')
        await fill({ ...form, email: 'NEW@example.com' })
        await submitWith(response)
      }

      it('相同 Email 收到 DUPLICATE_EMAIL，說明可能是剛才已建立並重新讀取', async () => {
        await openUncertain()
        await leave()
        await comeBack()
        const before = calls(LIST).length
        endpoints[LIST] = pageOf([created, self])
        await createAgain(duplicate())
        expect(fieldError('email')).toContain('可能是剛才已建立')
        expect(calls(LIST)).toHaveLength(before + 1)
        expect(row('新會員')).toBeDefined()
      })

      it('送出途中離開、還沒有結果時也一樣', async () => {
        hold(CREATE)
        await openForm()
        await submit()
        await leave()
        await comeBack()
        await createAgain(duplicate())
        expect(fieldError('email')).toContain('可能是剛才已建立')
      })

      it('再送一次的途中又離開，以 toast 說明並重新讀取新畫面', async () => {
        await openUncertain()
        const respond = hold(CREATE)
        await submit()
        await leave()
        await comeBack()
        endpoints[LIST] = pageOf([created, self])
        await respond(duplicate())
        expect(toast()).toContain('可能是剛才已建立')
        expect(toast()).not.toContain('失敗')
        expect(row('新會員')).toBeDefined()
      })

      it('改用其他 Email 前仍先確認', async () => {
        await openUncertain()
        await leave()
        await comeBack()
        await click('新增會員')
        await fill({ ...form, email: 'other@example.com' })
        await submit()
        expect(confirmDialog().textContent).toContain('new@example.com 可能已建立')
      })

      it.each([
        ['登入失效後由同一人登入時保留', () => auth.handleUnauthenticated(), 1, true],
        ['登入失效後換人登入時清除', () => auth.handleUnauthenticated(), 9, false],
        ['自行登出後清除', () => auth.logout(), 1, false],
      ])('%s', async (title, signOut, id, kept) => {
        await openUncertain()
        signOut()
        await settle()
        await signIn(id)
        await comeBack()
        await createAgain(duplicate())
        expect(fieldError('email')).toContain('此 Email 已被使用')
        expect(fieldError('email').includes('可能是剛才已建立')).toBe(kept)
      })

      it('不把 Email 與密碼放進瀏覽器的儲存空間', async () => {
        await openUncertain()
        await leave()
        expect(JSON.stringify({ ...sessionStorage, ...localStorage })).not.toMatch(
          /initial password|new@example/i,
        )
      })
    })
  })

  describe('修改', () => {
    const UPDATE = 'PUT /members/2'
    const submit = () => submitForm('#edit-member')

    it('以最新的詳情開啟，儲存後更新列表', async () => {
      endpoints['GET /members/2'] = jsonResponse(200, member({ name: '最新姓名' }))
      endpoints[UPDATE] = jsonResponse(200, member({ name: '改名' }))
      await open()
      await rowClick('示範員工', '修改')
      expect(field('name').value).toBe('最新姓名')
      await fill({ name: '改名' })
      endpoints[LIST] = pageOf([member({ name: '改名' }), self])
      await submit()
      expect(body(UPDATE)).toEqual({ name: '改名', role: 'OPERATOR' })
      expect(dialog()).toBeNull()
      expect(row('改名')).toBeDefined()
      expect(wrapper.find('header').text()).toContain('測試會員')
    })

    it('自己的角色不可修改，改名後頁首更新', async () => {
      endpoints['PUT /members/1'] = jsonResponse(200, { ...self, name: '新姓名' })
      await open()
      await rowClick('測試會員', '修改')
      expect(pageText()).toContain('不可修改自己的角色')
      expect(field('role').getAttribute('aria-disabled')).toBe('true')
      await fill({ name: '新姓名' })
      endpoints[LIST] = pageOf([{ ...self, name: '新姓名' }])
      await submit()
      expect(body('PUT /members/1')).toEqual({ name: '新姓名', role: 'ADMIN' })
      expect(wrapper.find('header').text()).toContain('新姓名')
      expect(calls('GET /me')).toHaveLength(1)
    })

    it('沒有回應時說明可能已儲存，並重新讀取列表，可再儲存', async () => {
      endpoints[UPDATE] = noResponse
      await open()
      await rowClick('示範員工', '修改')
      await submit()
      expect(pageText()).toContain('修改可能已儲存')
      expect(calls(LIST)).toHaveLength(2)
      endpoints[UPDATE] = jsonResponse(200, member())
      await submit()
      expect(dialog()).toBeNull()
    })

    it('第一次就沒有權限時說明失敗', async () => {
      endpoints[UPDATE] = problem(403, 'FORBIDDEN')
      await open()
      await rowClick('示範員工', '修改')
      await submit()
      expect(toast()).toContain('修改會員失敗')
      expect(pageText()).not.toContain('可能已')
    })

    it('沒有回應後再儲存時沒有權限，說明可能已更新而不是失敗', async () => {
      endpoints[UPDATE] = noResponse
      await open()
      await rowClick('示範員工', '修改')
      await submit()
      endpoints[UPDATE] = problem(403, 'FORBIDDEN')
      await submit()
      expect(toast()).toContain('會員可能已更新')
      expect(toast()).toContain('您沒有執行此操作的權限')
      expect(toast()).not.toContain('失敗')
      expect(dialog().textContent).toContain('修改可能已儲存')
    })

    it.each([
      [false, '修改會員失敗', '會員可能已更新'],
      [true, '會員可能已更新', '失敗'],
    ])(
      '離開並重新登入後才收到 UNAUTHENTICATED，先前沒有回應：%s',
      async (uncertain, expected, unexpected) => {
        await open()
        await rowClick('示範員工', '修改')
        if (uncertain) {
          endpoints[UPDATE] = noResponse
          await submit()
        }
        const respond = hold(UPDATE)
        await submit()
        await leave()
        auth.handleUnauthenticated()
        await signIn()
        await comeBack()
        await respond(problem(401, 'UNAUTHENTICATED'))
        expect(toast()).toContain(expected)
        expect(toast()).not.toContain(unexpected)
      },
    )
  })

  describe('停用與啟用', () => {
    const DISABLE = 'POST /members/2/disable'

    it('確認後才停用，取消就不送出', async () => {
      endpoints[DISABLE] = jsonResponse(200, member({ status: 'DISABLED' }))
      await open()
      await rowClick('示範員工', '停用')
      expect(confirmDialog().textContent).toContain('該會員會立即被登出')
      await click('取消')
      expect(calls(DISABLE)).toHaveLength(0)

      await rowClick('示範員工', '停用')
      endpoints[LIST] = pageOf([member({ status: 'DISABLED' }), self])
      await accept()
      expect(calls(DISABLE)).toHaveLength(1)
      expect(row('示範員工').text()).toContain('已停用')
    })

    it.each([
      ['INVALID_STATE', () => problem(409, 'INVALID_STATE'), '可能已被他人改變'],
      ['沒有回應', noResponse, '操作可能已生效'],
    ])('啟用時%s，說明並重新讀取，不重送', async (title, response, message) => {
      endpoints[LIST] = pageOf([member({ status: 'DISABLED' })])
      endpoints['POST /members/2/enable'] = () => {
        endpoints[LIST] = pageOf([member()])
        return response()
      }
      await open()
      await rowClick('示範員工', '啟用')
      expect(toast()).toContain(message)
      expect(calls('POST /members/2/enable')).toHaveLength(1)
      expect(labels('示範員工')).toContain('停用')
    })
  })

  describe('重設密碼', () => {
    const RESET = 'PUT /members/2/password'
    const submit = () => submitForm('#reset-password')

    async function openForm() {
      await open()
      await rowClick('示範員工', '重設密碼')
      await fill({ newPassword: PASSWORD, confirmation: PASSWORD })
    }

    it('檢查並確認後才送出，密碼不留在畫面、網址與儲存空間', async () => {
      endpoints[RESET] = jsonResponse(204)
      await openForm()
      expect(field('newPassword').getAttribute('autocomplete')).toBe('new-password')
      await fill({ newPassword: ' '.repeat(12) })
      await submit()
      expect(fieldError('newPassword')).toBe('密碼不可全為空白')
      await fill({ newPassword: PASSWORD })
      await submit()
      expect(confirmDialog().textContent).toContain('該會員會立即被登出')
      expect(calls(RESET)).toHaveLength(0)
      await accept()
      expect(body(RESET)).toEqual({ newPassword: PASSWORD })
      expect(toast()).toContain('密碼已重設')
      expect(dialog()).toBeNull()
      expect(pageText()).not.toContain(PASSWORD)
      expect(path()).toBe('/members')
      expect(JSON.stringify({ ...sessionStorage, ...localStorage })).not.toContain(PASSWORD)
    })

    it('已停用的會員改為說明仍是停用', async () => {
      endpoints[LIST] = pageOf([member({ status: 'DISABLED' })])
      await openForm()
      await submit()
      expect(confirmDialog().textContent).toContain('重設後仍是停用')
    })

    it('沒有回應時說明可能已更新，成功前保留提示', async () => {
      endpoints[RESET] = noResponse
      await openForm()
      await submit()
      await accept()
      expect(pageText()).toContain('密碼可能已更新')
      endpoints[RESET] = problem(400, 'VALIDATION_FAILED', [
        { field: 'newPassword', message: '後端的說明' },
      ])
      await submit()
      await accept()
      expect(fieldError('newPassword')).toBe('後端的說明')
      expect(pageText()).toContain('密碼可能已更新')
      expect(calls(RESET)).toHaveLength(2)
    })
  })

  describe('操作中權限改變', () => {
    async function resetWith(response) {
      endpoints['PUT /members/2/password'] = response
      await open()
      await rowClick('示範員工', '重設密碼')
      await fill({ newPassword: PASSWORD, confirmation: PASSWORD })
      await submitForm('#reset-password')
      await accept()
    }

    it('被降級時說明原因並回到總覽，表單關閉', async () => {
      await resetWith(() => {
        endpoints['GET /me'] = jsonResponse(200, me('VIEWER'))
        return problem(403, 'FORBIDDEN')
      })
      expect(path()).toBe('/')
      expect(toast()).toContain('您沒有執行此操作的權限')
      expect(dialog()).toBeNull()
      expect(wrapper.find('nav').text()).not.toContain('會員管理')
    })

    it('停用他人時被降級，不再讀取列表', async () => {
      endpoints['POST /members/2/disable'] = () => {
        endpoints['GET /me'] = jsonResponse(200, me('OPERATOR'))
        return problem(403, 'FORBIDDEN')
      }
      await open()
      await rowClick('示範員工', '停用')
      await accept()
      expect(path()).toBe('/')
      expect(calls(LIST)).toHaveLength(1)
    })

    it('被停用時回登入頁，不另外提示', async () => {
      await resetWith(problem(401, 'UNAUTHENTICATED'))
      expect(path()).toBe('/login?redirect=/members')
      expect(wrapper.text()).toContain('登入已失效')
      expect(toast()).toBe('')
      expect(dialog()).toBeNull()
    })
  })
})
