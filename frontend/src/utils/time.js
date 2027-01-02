// 台北沒有日光節約時間，因此固定為 +08:00
const TAIPEI_OFFSET = '+08:00'
const MIN_YEAR = 1970
const MAX_YEAR = 9998

const formatter = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Taipei',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
  hourCycle: 'h23',
})

function taipeiParts(instant) {
  return Object.fromEntries(
    formatter.formatToParts(new Date(instant)).map(({ type, value }) => [type, value]),
  )
}

/** 將後端的時間顯示為台北時間，例如 2027-01-05 10:00，不使用電腦的時區。 */
export function formatDateTime(instant) {
  const parts = taipeiParts(instant)
  return `${parts.year}-${parts.month}-${parts.day} ${parts.hour}:${parts.minute}`
}

export function formatDateTimeWithSeconds(instant) {
  return `${formatDateTime(instant)}:${taipeiParts(instant).second}`
}

/*
 * 以下的「日期」都是 2027-01-05 格式的台北日期。
 */

export function taipeiToday() {
  return formatDateTime(Date.now()).slice(0, 10)
}

export function addDays(date, days) {
  const [year, month, day] = date.split('-').map(Number)
  return new Date(Date.UTC(year, month - 1, day + days)).toISOString().slice(0, 10)
}

/** to 減 from 的天數，同一天為 0。 */
export function daysBetween(from, to) {
  return (Date.parse(to) - Date.parse(from)) / 86_400_000
}

/** 2027-02-30 這類不存在的日期也視為不合法。 */
export function isValidDate(date) {
  if (typeof date !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(date)) return false
  const year = Number(date.slice(0, 4))
  if (year < MIN_YEAR || year > MAX_YEAR) return false
  const [, month, day] = date.split('-').map(Number)
  return month >= 1 && month <= 12 && day >= 1 && addDays(date, 0) === date
}

/** 該日期台北時間 time（HH:mm）的時間點，可直接傳給後端。 */
export function taipeiInstant(date, time) {
  return `${date}T${time}:00${TAIPEI_OFFSET}`
}

export function startOfDay(date) {
  return taipeiInstant(date, '00:00')
}

/** 列表的 to 不包含該時間點，因此結束日期要換成隔天 0 點。 */
export function startOfNextDay(date) {
  return startOfDay(addDays(date, 1))
}

/*
 * PrimeVue 的日期元件以電腦時區的 Date 表示日期，因此只使用它的年月日，不使用時間。
 */

export function toPickerDate(date) {
  if (!date) return null
  const [year, month, day] = date.split('-').map(Number)
  return new Date(year, month - 1, day)
}

export function fromPickerDate(value) {
  if (!(value instanceof Date) || Number.isNaN(value.getTime())) return null
  const pad = (number, length) => String(number).padStart(length, '0')
  return [pad(value.getFullYear(), 4), pad(value.getMonth() + 1, 2), pad(value.getDate(), 2)].join(
    '-',
  )
}
