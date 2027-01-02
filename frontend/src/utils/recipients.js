import Papa from 'papaparse'

export const MAX_RECIPIENTS = 1000
const PHONE = 'phone'

const isBlank = (value) => value.trim() === ''

/**
 * 解析從 Excel 貼上的收件人。第一個非空白列是欄位名稱，所有值都視為文字。
 *
 * @param {string[]} variableNames 模板的變數
 * @returns {{
 *   recipients: { row: number, phone: string, variables: Record<string, string> }[],
 *   errors: Map<number, Record<string, string>>,
 *   problem: string | null,
 *   paddedCount: number,
 * }} row 是貼上的第幾列，包含標題與空白列，引號內的換行不算新的一列。
 *   errors 以收件人的位置（從 0 起算）為鍵，欄位與後端相同，整列的錯誤為 row。
 *   problem 是整份內容的問題
 */
export function parseRecipients(text, variableNames) {
  const empty = { recipients: [], errors: new Map(), problem: null, paddedCount: 0 }
  const content = text.replace(/^\uFEFF/, '').replace(/\r\n?/g, '\n')
  if (!/[^\s,]/.test(content)) return empty

  // 明確指定分隔符號，並保留空白列才能算出正確的列號
  const { data, errors: syntaxErrors } = Papa.parse(content, {
    delimiter: detectDelimiter(content),
    newline: '\n',
    skipEmptyLines: false,
  })
  // 引號沒有成對時，後面的列會被併在一起，因此不使用任何結果
  if (syntaxErrors.length > 0) {
    return { ...empty, problem: `第 ${syntaxErrors[0].row + 1} 列的引號沒有成對，無法解析。` }
  }

  const headerIndex = data.findIndex((cells) => !cells.every(isBlank))
  // 只有 "" 這類空的儲存格時沒有標題列，視為缺少所有欄位
  const header = (data[headerIndex] ?? []).map((name) => name.trim())
  const required = [...new Set([PHONE, ...variableNames])]
  const missing = required.filter((name) => !header.includes(name))
  if (missing.length > 0) return { ...empty, problem: `缺少欄位：${missing.join('、')}` }
  const repeated = required.filter((name) => header.indexOf(name) !== header.lastIndexOf(name))
  if (repeated.length > 0) return { ...empty, problem: `欄位重複：${repeated.join('、')}` }

  const columns = Object.fromEntries(required.map((name) => [name, header.indexOf(name)]))
  const recipients = []
  const errors = new Map()
  let paddedCount = 0
  for (let i = headerIndex + 1; i < data.length; i++) {
    const cells = data[i]
    if (cells.every(isBlank)) continue
    const valueOf = (name) => cells[columns[name]] ?? ''

    let phone = valueOf(PHONE).trim()
    // Excel 會去掉號碼開頭的 0
    if (/^9\d{8}$/.test(phone)) {
      phone = `0${phone}`
      paddedCount++
    }
    const variables = Object.fromEntries(
      variableNames.map((name) => [name, name === PHONE ? phone : valueOf(name)]),
    )

    const found = {}
    if (cells.slice(header.length).some((cell) => !isBlank(cell))) {
      found.row = '資料比欄位名稱多，請檢查值裡是否有逗號或 Tab'
    }
    if (isBlank(phone)) found.phone = '號碼空白'
    for (const name of variableNames) {
      if (isBlank(variables[name])) found[`variables.${name}`] = '值為空白'
    }
    if (Object.keys(found).length > 0) errors.set(recipients.length, found)
    recipients.push({ row: i + 1, phone, variables })
  }

  let problem = null
  if (recipients.length === 0) problem = '只有欄位名稱，沒有收件人。'
  else if (recipients.length > MAX_RECIPIENTS) {
    problem = `一次最多 ${MAX_RECIPIENTS.toLocaleString('en-US')} 位收件人，目前有 ${recipients.length.toLocaleString('en-US')} 位。`
  }
  return { recipients, errors, problem, paddedCount }
}

/**
 * 第一個非空白列以 Tab 能分成多欄就用 Tab，否則用逗號。
 * 欄位名稱可能在引號內換行，因此由 Papa Parse 分列，不可直接以換行切開。
 */
function detectDelimiter(content) {
  let delimiter = ','
  Papa.parse(content, {
    delimiter: '\t',
    newline: '\n',
    step({ data }, parser) {
      delimiter = data.length > 1 ? '\t' : ','
      if (data.some((cell) => /[^\s,]/.test(cell))) parser.abort()
    },
  })
  return delimiter
}

/**
 * 將後端的 recipients[3].phone 對應到送出的收件人。送出的陣列已略過空白列，因此直接以位置對應。
 *
 * @param {{ field: string, message: string }[]} errors
 * @param {{ row: number }[]} recipients 該次請求送出的收件人
 * @returns {{ byRecipient: Map<number, Record<string, string>>, others: object[] }}
 *   byRecipient 的格式與 parseRecipients 的 errors 相同
 */
export function matchRecipientErrors(errors, recipients) {
  const byRecipient = new Map()
  const others = []
  for (const error of errors) {
    const [, index, field = 'row'] = /^recipients\[(\d+)\](?:\.(.+))?$/.exec(error.field) ?? []
    if (!recipients[index]) {
      others.push(error)
      continue
    }
    const found = byRecipient.get(Number(index)) ?? {}
    found[field] ??= describeDuplicate(error.message, recipients)
    byRecipient.set(Number(index), found)
  }
  return { byRecipient, others }
}

/** 文字格式與預期不符時，顯示後端原本的訊息。 */
function describeDuplicate(message, recipients) {
  const [, index] = /^與 recipients\[(\d+)\] 的號碼重複$/.exec(message) ?? []
  const other = recipients[index]
  return other ? `與第 ${Number(index) + 1} 位（第 ${other.row} 列）的號碼重複` : message
}
