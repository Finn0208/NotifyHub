import { watch } from 'vue'
import { START_LOCATION } from 'vue-router'
import { configureClient } from '@/api/client'
import { canAccess } from '@/router/guard'
import { loginLocation } from '@/utils/redirect'

/** 連接 API client、登入狀態與路由。 */
export function connectSession(router, auth) {
  configureClient({
    getToken: () => auth.token,
    onUnauthenticated: auth.handleUnauthenticated,
    onForbidden: () => refreshRole(router, auth),
  })

  watch(
    () => auth.token,
    (token) => {
      const route = router.currentRoute.value
      // 第一個畫面還沒決定時，由路由權限檢查負責轉到登入頁
      if (token || route === START_LOCATION || route.meta.public) return
      // 自行登出沒有說明，也不需要回到原畫面
      router.replace(loginLocation(auth.notice ? route.fullPath : null))
    },
    { flush: 'sync' },
  )
}

async function refreshRole(router, auth) {
  try {
    await auth.loadUser()
  } catch {
    // 原本的請求已經會顯示錯誤；token 失效時由 client 處理
    return
  }
  if (auth.user && !canAccess(router.currentRoute.value, auth.role)) {
    await router.replace('/')
  }
}
