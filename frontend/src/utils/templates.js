export const DRAFT = 'DRAFT'
export const ACTIVE = 'ACTIVE'
export const ARCHIVED = 'ARCHIVED'

export const ENCODINGS = { GSM7: 'GSM-7', UCS2: 'UCS-2' }

export const TEMPLATE_STATUSES = {
  [DRAFT]: { label: '草稿', severity: 'warn' },
  [ACTIVE]: { label: '啟用中', severity: 'success' },
  [ARCHIVED]: { label: '已封存', severity: 'secondary' },
}
