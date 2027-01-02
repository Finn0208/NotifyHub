import { shallowRef } from 'vue'
import { defineStore } from 'pinia'
import { useLoginSession } from './loginSession'

/**
 * 記錄沒有收到回應、可能已建立的會員，離開會員管理再回來時仍能說明。
 * 只存在記憶體，只有正規化的 email，不含姓名與密碼。清除的時機見 loginSession.js。
 */
export const useUnresolvedMembersStore = defineStore('unresolvedMembers', () => {
  /** 以每次送出的識別值為鍵，值為 { email, acknowledged }；同一個 email 可能送出多次。 */
  const records = new Map()
  const { currentSession, isCurrent } = useLoginSession(() => records.clear())
  /** 已離開畫面的新增得知會員存在，每次都是新的物件，讓重新開啟的列表得知要更新。 */
  const lateChange = shallowRef(null)

  function add(id, email, requested) {
    if (isCurrent(requested)) records.set(id, { email, acknowledged: false })
  }

  /** 這一次送出確定沒有建立，相同 email 的其他次仍保留。 */
  const remove = (id) => records.delete(id)

  const has = (email) => [...records.values()].some((record) => record.email === email)

  /** 已確定會員存在，不需要再說明。 */
  function resolve(email) {
    records.forEach((record, id) => {
      if (record.email === email) records.delete(id)
    })
  }

  /** 使用者已得知可能建立，改用其他 email 時不再確認；相同的 email 仍會說明。 */
  function acknowledge(email) {
    records.forEach((record) => {
      if (record.email === email) record.acknowledged = true
    })
  }

  /** 改用 email 送出前，需要先確認的其他 email。 */
  function othersThan(email) {
    const others = [...records.values()].filter((r) => r.email !== email && !r.acknowledged)
    return [...new Set(others.map((record) => record.email))]
  }

  function notifyLateChange() {
    lateChange.value = {}
  }

  return {
    currentSession,
    add,
    remove,
    has,
    resolve,
    acknowledge,
    othersThan,
    lateChange,
    notifyLateChange,
  }
})
