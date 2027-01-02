import { reactive, shallowRef } from 'vue'
import { defineStore } from 'pinia'
import { useLoginSession } from './loginSession'

/**
 * 記錄「有結果不明的發送或加值」，離開畫面後 key 已遺失，再回到發送頁時才能提醒。
 * 只存在記憶體，不含號碼、點數與內容。清除的時機見 loginSession.js。
 */
export const useUnresolvedSendsStore = defineStore('unresolvedSends', () => {
  /** 以每個發送畫面自己的識別值為鍵，值為類型，例如 'message'。 */
  const records = reactive(new Map())
  const { currentSession, isCurrent } = useLoginSession(() => records.clear())
  /** 已離開畫面的請求最近一次成功：{ kind }，每次都是新的物件，讓重新開啟的畫面得知要更新。 */
  const lateSuccess = shallowRef(null)

  function update(id, kind, requested, unresolved) {
    if (!isCurrent(requested)) return
    if (unresolved) records.set(id, kind)
    else records.delete(id)
  }

  function notifyLateSuccess(kind) {
    lateSuccess.value = { kind }
  }

  const has = (kind) => [...records.values()].includes(kind)

  function acknowledge(kind) {
    records.forEach((recorded, id) => {
      if (recorded === kind) records.delete(id)
    })
  }

  return { currentSession, isCurrent, update, has, acknowledge, lateSuccess, notifyLateSuccess }
})
