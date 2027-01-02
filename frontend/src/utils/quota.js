export const TRANSACTION_TYPES = {
  TOP_UP: { label: '加值', severity: 'success' },
  RESERVE: { label: '預扣', severity: 'warn' },
  CAPTURE: { label: '扣款', severity: 'info' },
  RELEASE: { label: '退還', severity: 'secondary' },
}

export const MAX_TOP_UP = 1_000_000
