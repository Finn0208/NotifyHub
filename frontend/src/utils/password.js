const MIN_CHARACTERS = 12
const MAX_BYTES = 72

export const PASSWORD_HINT = `至少 ${MIN_CHARACTERS} 個字元`

/** 後端以 Java 的 isBlank 判斷，不換行空格（U+00A0、U+2007、U+202F）與 U+FEFF 不算空白，因此不用 trim。 */
function isBlank(password) {
  return [...password].every((character) => {
    const code = character.codePointAt(0)
    if (code >= 0x1c && code <= 0x1f) return true
    return /\s/.test(character) && ![0xa0, 0x2007, 0x202f, 0xfeff].includes(code)
  })
}

/** 新密碼的規則與後端的 ValidPassword 相同，沒有問題時為 null。只用於設定新密碼，登入與目前密碼不檢查。 */
export function passwordProblem(password) {
  if (isBlank(password)) return '密碼不可全為空白'
  if ([...password].length < MIN_CHARACTERS) return `密碼至少 ${MIN_CHARACTERS} 個字元`
  if (new TextEncoder().encode(password).length > MAX_BYTES) {
    return `密碼過長，UTF-8 編碼不可超過 ${MAX_BYTES} bytes（中文字通常占 3 bytes）`
  }
  return null
}

/** 新密碼與再次輸入的錯誤，以欄位名稱為鍵；都沒問題時為 null。 */
export function newPasswordErrors(field, password, confirmation) {
  const problem = passwordProblem(password)
  if (problem) return { [field]: problem }
  return password === confirmation ? null : { confirmation: '兩次輸入的密碼不同' }
}
