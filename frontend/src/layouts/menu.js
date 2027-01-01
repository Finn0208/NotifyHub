import { appRoutes } from '@/router/routes'
import { canAccess } from '@/router/guard'

export function menuFor(role) {
  return appRoutes
    .filter((route) => route.meta.icon && canAccess(route, role))
    .map(({ path, meta }) => ({ path, title: meta.title, icon: meta.icon }))
}
