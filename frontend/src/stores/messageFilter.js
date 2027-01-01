import { ref, watch } from 'vue'
import { defineStore } from 'pinia'
import { useAuthStore } from './auth'

/**
 * 訊息紀錄的號碼篩選。完整號碼不放在網址，避免留在瀏覽器的歷史紀錄，
 * 因此只存在記憶體：從詳情返回時保留，重新整理、登出或換人登入時清除。
 */
export const useMessageFilterStore = defineStore('messageFilter', () => {
  const phone = ref('')
  const auth = useAuthStore()
  watch(
    () => auth.token,
    (token) => {
      if (!token) phone.value = ''
    },
    { flush: 'sync' },
  )
  return { phone }
})
