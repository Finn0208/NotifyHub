import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import * as authApi from '@/api/auth'

const TOKEN_KEY = 'notifyhub.token'

export const useAuthStore = defineStore('auth', () => {
  const token = ref(sessionStorage.getItem(TOKEN_KEY))
  const user = ref(null)
  const role = computed(() => user.value?.role ?? null)
  /** 顯示在登入頁的說明，例如登入已失效。 */
  const notice = ref(null)
  /** 讀取 /me 失敗但 token 仍保留時的錯誤，以及重試時要前往的路徑。 */
  const loadFailure = ref(null)

  let loading = null
  let changingPassword = false

  function setToken(newToken) {
    token.value = newToken
    notice.value = null
    sessionStorage.setItem(TOKEN_KEY, newToken)
  }

  function clear(newNotice) {
    sessionStorage.removeItem(TOKEN_KEY)
    // 先設定說明再清除 token：session.js 監看 token，並依說明決定是否保留原路徑
    notice.value = newNotice
    user.value = null
    loadFailure.value = null
    token.value = null
  }

  async function login(email, password) {
    const { accessToken } = await authApi.login(email, password)
    user.value = null
    setToken(accessToken)
  }

  /** 註冊的回應不含 token，因此接著登入。註冊成功但登入失敗時回傳 false。 */
  async function register(form) {
    await authApi.register(form)
    try {
      await login(form.email, form.password)
      return true
    } catch {
      notice.value = '註冊成功，請登入。'
      return false
    }
  }

  /** 同一個 token 同時只讀取一次。 */
  function loadUser() {
    const requested = token.value
    if (loading?.token === requested) return loading.promise
    const current = { token: requested }
    current.promise = authApi
      .getMe()
      .then((me) => {
        if (token.value === requested) user.value = me
      })
      .finally(() => {
        if (loading === current) loading = null
      })
    loading = current
    return current.promise
  }

  /** 會員管理的回應中有自己時，更新頁首的姓名。 */
  function syncName({ id, name }) {
    if (user.value?.id === id && user.value.name !== name) user.value = { ...user.value, name }
  }

  function logout() {
    clear(null)
  }

  /** 修改密碼期間舊 token 會失效，其他請求此時收到的 401 不代表需要登出。 */
  function handleUnauthenticated() {
    if (!changingPassword) expire()
  }

  function expire() {
    clear('登入已失效，請重新登入。')
  }

  /** 成功後舊 token 全部失效，因此以新密碼換新的 token。只有換 token 失敗時才回傳 false 並登出。 */
  async function changePassword(currentPassword, newPassword) {
    changingPassword = true
    try {
      await authApi.changePassword(currentPassword, newPassword)
      try {
        const { accessToken } = await authApi.login(user.value.email, newPassword)
        setToken(accessToken)
        return true
      } catch {
        clear('密碼已更新，請以新密碼登入。')
        return false
      }
    } catch (error) {
      if (error.code === 'UNAUTHENTICATED') expire()
      throw error
    } finally {
      changingPassword = false
    }
  }

  return {
    token,
    user,
    role,
    notice,
    loadFailure,
    login,
    register,
    loadUser,
    syncName,
    logout,
    handleUnauthenticated,
    changePassword,
  }
})
