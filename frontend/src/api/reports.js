import { download, request } from './client'

const query = ({ from, to }) => new URLSearchParams({ from, to })

/** from 與 to 是台北日期，兩端都包含。 */
export function getDailyReport(period) {
  return request('GET', `/reports/daily?${query(period)}`)
}

export function getTemplateReport(period) {
  return request('GET', `/reports/templates?${query(period)}`)
}

export function downloadDailyCsv(period) {
  return download(`/reports/daily.csv?${query(period)}`, 'text/csv')
}
