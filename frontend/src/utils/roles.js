export const ADMIN = 'ADMIN'
export const OPERATOR = 'OPERATOR'
export const VIEWER = 'VIEWER'

/** 可以發送與管理模板的角色。 */
export const SENDERS = [ADMIN, OPERATOR]

export const ROLE_LABELS = {
  [ADMIN]: '管理員',
  [OPERATOR]: '操作人員',
  [VIEWER]: '檢視者',
}
