import { afterEach, describe, expect, it, vi } from 'vitest'

describe.each(['UTC', 'America/New_York', 'Asia/Taipei', 'Pacific/Kiritimati'])(
  '電腦時區為 %s',
  (tz) => {
    afterEach(() => {
      vi.unstubAllEnvs()
      vi.useRealTimers()
    })

    async function load() {
      vi.stubEnv('TZ', tz)
      vi.resetModules()
      return import('../time')
    }

    it('顯示台北時間', async () => {
      const { formatDateTime, formatDateTimeWithSeconds } = await load()
      expect(formatDateTime('2027-01-05T02:03:59Z')).toBe('2027-01-05 10:03')
      expect(formatDateTime('2026-12-31T16:00:00.123Z')).toBe('2027-01-01 00:00')
      expect(formatDateTimeWithSeconds('2026-12-31T16:00:07.123Z')).toBe('2027-01-01 00:00:07')
    })

    it.each([
      ['2026-12-31T15:59:59Z', '2026-12-31'],
      ['2026-12-31T16:00:00Z', '2027-01-01'],
    ])('%s 的台北日期為 %s', async (now, expected) => {
      const { taipeiToday } = await load()
      vi.useFakeTimers({ toFake: ['Date'], now: new Date(now) })
      expect(taipeiToday()).toBe(expected)
    })

    it.each([
      ['2026-12-31T15:59:59Z', '2026-12-25', '2026-12-31'],
      ['2026-12-31T16:00:00Z', '2026-12-26', '2027-01-01'],
      ['2027-03-14T16:00:00Z', '2027-03-09', '2027-03-15'],
    ])('%s 的最近 7 天為 %s 至 %s', async (now, from, to) => {
      const { taipeiToday } = await load()
      const { recentPeriod } = await import('../reports')
      vi.useFakeTimers({ toFake: ['Date'], now: new Date(now) })
      expect(recentPeriod(taipeiToday())).toEqual({ from, to })
    })

    // 2027-03-14 是紐約日光節約時間開始的日期，當天沒有 02:30
    it.each([
      ['2027-01-05', '10:00', '2027-01-05T02:00:00.000Z'],
      ['2027-01-01', '00:00', '2026-12-31T16:00:00.000Z'],
      ['2027-03-14', '02:30', '2027-03-13T18:30:00.000Z'],
      ['2027-11-07', '01:30', '2027-11-06T17:30:00.000Z'],
    ])('日期元件選 %s、時間 %s', async (date, time, expected) => {
      const { fromPickerDate, taipeiInstant, toPickerDate } = await load()
      const picked = fromPickerDate(toPickerDate(date))
      expect(picked).toBe(date)
      expect(new Date(taipeiInstant(picked, time)).toISOString()).toBe(expected)
    })

    it.each([
      ['2027-01-05', '2027-01-06T00:00:00+08:00'],
      ['2027-01-31', '2027-02-01T00:00:00+08:00'],
      ['2026-12-31', '2027-01-01T00:00:00+08:00'],
      ['2028-02-28', '2028-02-29T00:00:00+08:00'],
      ['2027-03-14', '2027-03-15T00:00:00+08:00'],
    ])('結束日期 %s 換成隔天 0 點', async (date, expected) => {
      const { startOfDay, startOfNextDay } = await load()
      expect(startOfDay(date)).toBe(`${date}T00:00:00+08:00`)
      expect(startOfNextDay(date)).toBe(expected)
    })

    it('沒有選擇日期', async () => {
      const { fromPickerDate, toPickerDate } = await load()
      expect(toPickerDate(null)).toBeNull()
      expect(fromPickerDate(null)).toBeNull()
      expect(fromPickerDate(new Date(NaN))).toBeNull()
    })
  },
)

it.each([
  ['2027-01-05', true],
  ['2028-02-29', true],
  ['2027-02-29', false],
  ['2027-04-31', false],
  ['2027-13-01', false],
  ['2027-00-10', false],
  ['1969-12-31', false],
  ['9999-12-31', false],
  ['2027-1-5', false],
  [undefined, false],
  [['2027-01-05', '2027-01-06'], false],
])('%s 是否為合法日期：%s', async (date, expected) => {
  const { isValidDate } = await import('../time')
  expect(isValidDate(date)).toBe(expected)
})
