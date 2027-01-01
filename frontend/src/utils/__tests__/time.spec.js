import { afterEach, describe, expect, it, vi } from 'vitest'

describe('formatDateTime', () => {
  afterEach(() => vi.unstubAllEnvs())

  it.each(['UTC', 'America/New_York', 'Asia/Taipei'])(
    '電腦時區為 %s 時仍顯示台北時間',
    async (tz) => {
      vi.stubEnv('TZ', tz)
      vi.resetModules()
      const { formatDateTime } = await import('../time')
      expect(formatDateTime('2027-01-05T02:03:59Z')).toBe('2027-01-05 10:03')
      expect(formatDateTime('2026-12-31T16:00:00.123Z')).toBe('2027-01-01 00:00')
    },
  )
})
