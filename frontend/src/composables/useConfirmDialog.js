import { onScopeDispose, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useConfirm } from 'primevue/useconfirm'

/**
 * 危險操作的確認視窗。視窗由 App.vue 顯示，不會隨畫面消失，
 * 因此換頁、登出或網址改變時在這裡關閉，避免在其他畫面仍能確認。
 */
export function useConfirmDialog() {
  const confirm = useConfirm()
  const route = useRoute()
  let current = null

  function open({ header, message, acceptLabel, rejectLabel, accept }) {
    const opened = {}
    current = opened
    const finish = (callback) => () => {
      if (current !== opened) return
      current = null
      callback?.()
    }
    confirm.require({
      header,
      message,
      icon: 'pi pi-exclamation-triangle',
      defaultFocus: 'reject',
      acceptProps: { label: acceptLabel, severity: 'danger' },
      rejectProps: { label: rejectLabel, severity: 'secondary', outlined: true },
      accept: finish(accept),
      reject: finish(),
      onHide: finish(),
    })
  }

  function close() {
    if (!current) return
    // PrimeVue 的 close 不會呼叫 reject 或 onHide
    current = null
    confirm.close()
  }

  watch(() => route.fullPath, close, { flush: 'sync' })
  onScopeDispose(close)

  return { open, isOpen: () => current !== null }
}
