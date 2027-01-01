import { createRouter, createWebHistory } from 'vue-router'
import { createGuard } from './guard'
import { routes } from './routes'

export function createAppRouter(auth, history = createWebHistory(import.meta.env.BASE_URL)) {
  const router = createRouter({ history, routes })
  router.beforeEach(createGuard(auth))
  router.afterEach((to, from, failure) => {
    if (!failure) document.title = `${to.meta.title} - NotifyHub`
  })
  return router
}
