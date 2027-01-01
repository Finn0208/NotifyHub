import { expect, it } from 'vitest'
import { menuFor } from '../menu'

const SHARED = ['總覽', '批次紀錄', '訊息紀錄', '模板管理', '額度', '報表']

it.each([
  ['ADMIN', [...SHARED, '單筆發送', '批次發送', '會員管理']],
  ['OPERATOR', [...SHARED, '單筆發送', '批次發送']],
  ['VIEWER', SHARED],
])('%s 的選單', (role, expected) => {
  expect(
    menuFor(role)
      .map((item) => item.title)
      .sort(),
  ).toEqual(expected.sort())
})
