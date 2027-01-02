import { reactive, watch } from 'vue'
import { defineStore } from 'pinia'
import { useAuthStore } from './auth'

/**
 * 記錄「有結果不明的發送或加值」，離開畫面後 key 已遺失，再回到發送頁時才能提醒。
 * 只存在記憶體，不含號碼、點數與內容。登入失效後由同一人重新登入時保留，自行登出或換人登入時清除。
 */
export const useUnresolvedSendsStore = defineStore('unresolvedSends', () => {
  const auth = useAuthStore()
  /** 以每個發送畫面自己的識別值為鍵，值為類型，例如 'message'。 */
  const records = reactive(new Map())
  let memberId = null
  let session = Symbol()

  function reset() {
    records.clear()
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

  /** 送出前取得，登出或換人登入後才回來的結果就不會再寫入。 */
  const currentSession = () => session
  const isCurrent = (requested) => requested === session

  function update(id, kind, requested, unresolved) {
    if (!isCurrent(requested)) return
    if (unresolved) records.set(id, kind)
    else records.delete(id)
  }

  const has = (kind) => [...records.values()].includes(kind)

  function acknowledge(kind) {
    records.forEach((recorded, id) => {
      if (recorded === kind) records.delete(id)
    })
  }

  return { currentSession, isCurrent, update, has, acknowledge }
})
