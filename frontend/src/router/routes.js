import { ADMIN, SENDERS } from '@/utils/roles'
import LoginView from '@/views/LoginView.vue'
import PlaceholderView from '@/views/PlaceholderView.vue'
import RegisterView from '@/views/RegisterView.vue'

/** 登入後的畫面。沒有 roles 代表三種角色都能進入；有 icon 的會出現在選單，順序相同；
 * 不在選單的畫面以 menu 指定要標示的選單項目。 */
export const appRoutes = [
  page(
    '/',
    'overview',
    { title: '總覽', icon: 'pi pi-home' },
    () => import('@/views/OverviewView.vue'),
  ),
  page(
    '/send',
    'send',
    { title: '單筆發送', icon: 'pi pi-send', roles: SENDERS },
    () => import('@/views/messages/SendView.vue'),
  ),
  page(
    '/batches/new',
    'batch-new',
    { title: '批次發送', icon: 'pi pi-users', roles: SENDERS },
    () => import('@/views/batches/BatchSendView.vue'),
  ),
  page(
    '/batches',
    'batches',
    { title: '批次紀錄', icon: 'pi pi-list' },
    () => import('@/views/batches/BatchesView.vue'),
  ),
  page(
    '/batches/:id(\\d+)',
    'batch-detail',
    { title: '批次詳情', menu: '/batches' },
    () => import('@/views/batches/BatchDetailView.vue'),
  ),
  page(
    '/messages',
    'messages',
    { title: '訊息紀錄', icon: 'pi pi-envelope' },
    () => import('@/views/messages/MessagesView.vue'),
  ),
  page(
    '/messages/:id(\\d+)',
    'message-detail',
    { title: '訊息詳情', menu: '/messages' },
    () => import('@/views/messages/MessageDetailView.vue'),
  ),
  page(
    '/templates',
    'templates',
    { title: '模板管理', icon: 'pi pi-file-edit' },
    () => import('@/views/templates/TemplatesView.vue'),
  ),
  page(
    '/quota',
    'quota',
    { title: '額度', icon: 'pi pi-wallet' },
    () => import('@/views/quota/QuotaView.vue'),
  ),
  page(
    '/reports',
    'reports',
    { title: '報表', icon: 'pi pi-chart-bar' },
    () => import('@/views/reports/ReportsView.vue'),
  ),
  page('/members', 'members', { title: '會員管理', icon: 'pi pi-id-card', roles: [ADMIN] }),
]

/** 還沒實作的畫面先使用 PlaceholderView。 */
function page(path, name, meta, component = PlaceholderView) {
  return { path, name, meta, component }
}

export const routes = [
  { path: '/login', name: 'login', component: LoginView, meta: { title: '登入', public: true } },
  {
    path: '/register',
    name: 'register',
    component: RegisterView,
    meta: { title: '註冊企業', public: true },
  },
  // 版面的選單會讀取 appRoutes，因此延後載入，避免循環匯入
  { path: '/', component: () => import('@/layouts/AppLayout.vue'), children: appRoutes },
  { path: '/:unknown(.*)*', redirect: '/' },
]
