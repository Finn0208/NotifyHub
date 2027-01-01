import { vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import PrimeVue from 'primevue/config'
import ConfirmationService from 'primevue/confirmationservice'
import ToastService from 'primevue/toastservice'
import { createMemoryHistory } from 'vue-router'
import App from '@/App.vue'
import { createAppRouter } from '@/router'
import { connectSession } from '@/session'
import { useAuthStore } from '@/stores/auth'

/**
 * 以真正的 client、登入狀態與路由開啟整個應用程式，只有 fetch 由測試替換。
 * stubs 可停用 Vue Test Utils 預設替換的元件，例如對話框開啟動畫結束後才會監聽鍵盤。
 */
export async function openApp(path, token, stubs = {}) {
  if (token) sessionStorage.setItem('notifyhub.token', token)
  const pinia = createPinia()
  const auth = useAuthStore(pinia)
  const history = createMemoryHistory()
  history.replace(path)
  const router = createAppRouter(auth, history)
  connectSession(router, auth)
  const wrapper = mount(App, {
    attachTo: document.body,
    global: { stubs, plugins: [pinia, PrimeVue, ConfirmationService, ToastService, router] },
  })
  await settle()
  return { wrapper, auth, router }
}

/** 版面與部分畫面是延後載入的，第一次需要多等一下。 */
export async function settle() {
  await flushPromises()
  await vi.dynamicImportSettled()
  await flushPromises()
}
