import { ROLE_LABELS } from './roles'

export const ACTIVE = 'ACTIVE'
export const DISABLED = 'DISABLED'

export const MEMBER_STATUSES = {
  [ACTIVE]: { label: '啟用中', severity: 'success' },
  [DISABLED]: { label: '已停用', severity: 'secondary' },
}

export const ROLE_OPTIONS = Object.entries(ROLE_LABELS).map(([value, label]) => ({ value, label }))

/** 與後端儲存的規則相同，比對前兩邊都要正規化。 */
export function normalizeEmail(email) {
  return email.trim().toLowerCase()
}
