import { loginLocation, safeRedirect } from '@/utils/redirect'

export function canAccess(route, role) {
  return !route.meta.roles || route.meta.roles.includes(role)
}

/** 只是方便使用，真正的權限檢查在後端。 */
export function createGuard(auth) {
  return async (to) => {
    const requested = auth.token
    if (requested && !auth.user) {
      try {
        await auth.loadUser()
      } catch (error) {
        // 只有 UNAUTHENTICATED 會清除 token，其他錯誤由 App.vue 顯示重試與登出
        if (auth.token === requested) {
          auth.loadFailure = { error, path: to.fullPath }
          return false
        }
      }
      // 讀取期間自行登出或重新登入時，這次換頁已過時，不可再轉頁。登入失效則有說明，仍要轉到登入頁
      if (auth.token !== requested && !auth.notice) return false
    }
    auth.loadFailure = null

    if (to.meta.public) return auth.user ? safeRedirect(to.query.redirect) : true
    if (!auth.user) return loginLocation(to.fullPath)
    return canAccess(to, auth.role) ? true : { name: 'overview' }
  }
}
