import { describe, expect, it } from 'vitest'
import { formatRate, periodProblem, toChartData } from '../reports'

describe('報表', () => {
  it.each([
    [null, '—'],
    [0, '0.00%'],
    [0.9524, '95.24%'],
    [0.9999, '99.99%'],
    [0.0001, '0.01%'],
    [0.57, '57.00%'],
    [1, '100.00%'],
  ])('送達率 %s 顯示為 %s', (rate, expected) => {
    expect(formatRate(rate)).toBe(expected)
  })

  it('每一種 4 位小數的送達率都不進位', () => {
    for (let i = 0; i <= 10000; i++) {
      const digits = String(i).padStart(3, '0')
      expect(formatRate(Number((i / 10000).toFixed(4)))).toBe(
        `${digits.slice(0, -2)}.${digits.slice(-2)}%`,
      )
    }
  })

  it.each([
    ['2027-01-01', '2027-01-01', null],
    ['2026-12-31', '2027-04-01', null],
    ['2026-12-31', '2027-04-02', '最多查詢 92 天'],
    ['2027-01-02', '2027-01-01', '開始日期不可晚於結束日期'],
  ])('%s 至 %s', (from, to, expected) => {
    expect(periodProblem({ from, to })).toBe(expected)
  })

  it('圖表的數字直接使用 API 的欄位', () => {
    const item = { date: '2027-01-01', created: 9, delivered: 5, undelivered: 2, failed: 1 }
    const { labels, datasets } = toChartData([item])
    expect(labels).toEqual(['2027-01-01'])
    expect(Object.fromEntries(datasets.map(({ label, data }) => [label, data[0]]))).toEqual({
      建立: 9,
      已送達: 5,
      未送達: 2,
      失敗: 1,
    })
  })
})
