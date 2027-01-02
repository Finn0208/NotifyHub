import { watch } from 'vue'
import { useAuthStore } from './auth'

/**
 * 供 store 判斷記憶體中的記錄是否仍屬於同一次登入：自行登出或換人登入時呼叫 onReset 清除，
 * 登入失效後由同一人重新登入時保留。
 */
export function useLoginSession(onReset) {
  const auth = useAuthStore()
  let memberId = null
  let session = Symbol()

  function reset() {
    onReset()
    session = Symbol()
  }

  watch(
    () => auth.user,
    (user) => {
      if (!user || user.id === memberId) return
      if (memberId !== null) reset()
      memberId = user.id
    },
    { immediate: true, flush: 'sync' },
  )
  watch(
    () => auth.token,
    (token) => {
      // 與 session.js 相同：自行登出沒有說明，登入失效則有
      if (!token && !auth.notice) reset()
    },
    { flush: 'sync' },
  )

  return {
    /** 送出前取得，登出或換人登入後才回來的結果就不會再寫入。 */
    currentSession: () => session,
    isCurrent: (requested) => requested === session,
  }
}
