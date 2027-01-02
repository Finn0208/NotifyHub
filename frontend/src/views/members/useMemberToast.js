import { useToast } from 'primevue/usetoast'
import { useAuthStore } from '@/stores/auth'

/** 先前沒有收到回應，再送一次又被拒絕時，接在被拒絕的原因之後。 */
export const PREVIOUS_UNKNOWN = '先前一次沒有收到回應，可能已生效，請由管理員查看會員列表確認。'

/**
 * 會員操作的結果以 toast 顯示，離開畫面或被降級而回到總覽時仍看得到。
 * 已登出、登入失效或換人登入時不顯示，並回傳 false。
 */
export function useMemberToast() {
  const toast = useToast()
  const auth = useAuthStore()
  const operatorId = auth.user.id

  return function notify(severity, summary, detail) {
    if (auth.user?.id !== operatorId) return false
    toast.add({ severity, summary, detail, life: severity === 'success' ? 3000 : 10000 })
    return true
  }
}
