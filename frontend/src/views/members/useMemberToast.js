import { useToast } from 'primevue/usetoast'
import { useAuthStore } from '@/stores/auth'

/**
 * 會員操作的結果以 toast 顯示，離開畫面或被降級而回到總覽時仍看得到。
 * 已登出、登入失效或換人登入時不顯示。
 */
export function useMemberToast() {
  const toast = useToast()
  const auth = useAuthStore()
  const operatorId = auth.user.id

  return function notify(severity, summary, detail) {
    if (auth.user?.id !== operatorId) return
    toast.add({ severity, summary, detail, life: severity === 'success' ? 3000 : 10000 })
  }
}
