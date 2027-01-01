const PUBLIC_PATHS = ['/login', '/register']

/** 登入後要前往的路徑。只接受站內路徑，其他一律回總覽。 */
export function safeRedirect(value) {
  if (typeof value !== 'string' || !value.startsWith('/')) return '/'
  // 瀏覽器會把反斜線視為斜線，並忽略 Tab 與換行，因此 /\example.com 會連到站外
  if (value.startsWith('//') || value.includes('\\') || hasControlCharacter(value)) return '/'

  const { pathname } = new URL(value, window.location.origin)
  if (pathname.startsWith('//') || PUBLIC_PATHS.includes(pathname)) return '/'
  return value
}

function hasControlCharacter(value) {
  return [...value].some((character) => character.charCodeAt(0) < 0x20)
}

export function loginLocation(returnPath) {
  const redirect = safeRedirect(returnPath)
  return { name: 'login', query: redirect === '/' ? {} : { redirect } }
}
