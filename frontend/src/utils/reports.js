import { addDays, daysBetween } from './time'

export const MAX_REPORT_DAYS = 92

/** 數量欄位，名稱與 API 相同。 */
export const COUNT_FIELDS = {
  created: '建立',
  accepted: '已接受',
  delivered: '已送達',
  undelivered: '未送達',
  failed: '失敗',
  cancelled: '已取消',
}

// 四種顏色兩兩之間都通過色盲檢查，線條交叉時仍能分辨；另外以不同的點形狀輔助
const SERIES = [
  { field: 'failed', color: '#ec4647', pointStyle: 'rectRot' },
  { field: 'undelivered', color: '#f2a600', pointStyle: 'triangle' },
  { field: 'delivered', color: '#00b894', pointStyle: 'circle' },
  // 越後面畫在越下層。全部送達時與「已送達」重疊，因此放在最下層並加粗
  { field: 'created', color: '#257de0', pointStyle: 'rect', borderWidth: 5 },
]

/** 沒有已接受的訊息時為 null，顯示「—」而不是 0%。後端已四捨五入到 4 位小數，這裡不再進位。 */
export function formatRate(rate) {
  return rate === null ? '—' : `${(Math.round(rate * 10000) / 100).toFixed(2)}%`
}

/** 含今天的最近幾天。today 為台北日期。 */
export function recentPeriod(today, days = 7) {
  return { from: addDays(today, 1 - days), to: today }
}

/** 後端也會檢查，但在前端先擋下才能標示在欄位。沒有問題時為 null。 */
export function periodProblem({ from, to }) {
  if (from > to) return '開始日期不可晚於結束日期'
  if (daysBetween(from, to) + 1 > MAX_REPORT_DAYS) return `最多查詢 ${MAX_REPORT_DAYS} 天`
  return null
}

export function hasMessages(items) {
  return items.some(({ created }) => created > 0)
}

export function toChartData(items) {
  return {
    labels: items.map(({ date }) => date),
    datasets: SERIES.map(({ field, color, pointStyle, borderWidth = 2 }) => ({
      label: COUNT_FIELDS[field],
      data: items.map((item) => item[field]),
      borderColor: color,
      backgroundColor: color,
      borderWidth,
      pointStyle,
      // 天數多時只畫線，避免點擠在一起
      pointRadius: items.length > 31 ? 0 : 4,
      pointHoverRadius: 6,
    })),
  }
}
