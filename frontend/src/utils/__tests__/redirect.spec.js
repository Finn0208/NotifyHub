import { describe, expect, it } from 'vitest'
import { loginLocation, safeRedirect } from '../redirect'

describe('safeRedirect', () => {
  it.each(['/', '/messages', '/messages/12', '/messages?status=FAILED&page=2', '/reports#daily'])(
    '接受站內路徑 %s',
    (path) => {
      expect(safeRedirect(path)).toBe(path)
    },
  )

  it.each([
    'https://example.com',
    '//example.com',
    '/\\example.com',
    '\\\\example.com',
    '/\t/example.com',
    '/\n/example.com',
    '/.//example.com',
    'javascript:alert(1)',
    'messages',
    '',
    null,
    undefined,
    ['/messages', '/quota'],
  ])('拒絕 %j', (value) => {
    expect(safeRedirect(value)).toBe('/')
  })

  it.each(['/login', '/login?redirect=/login', '/register'])('不回到 %s', (path) => {
    expect(safeRedirect(path)).toBe('/')
  })
})

describe('loginLocation', () => {
  it('保留原路徑，總覽不需要', () => {
    expect(loginLocation('/quota')).toEqual({ name: 'login', query: { redirect: '/quota' } })
    expect(loginLocation('/')).toEqual({ name: 'login', query: {} })
    expect(loginLocation(null)).toEqual({ name: 'login', query: {} })
  })
})
