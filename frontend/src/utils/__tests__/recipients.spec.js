import { describe, expect, it } from 'vitest'
import { matchRecipientErrors, parseRecipients } from '../recipients'

const parse = (text, names = ['name', 'code']) => parseRecipients(text, names)
const person = (row, phone, name, code) => ({ row, phone, variables: { name, code } })
const many = (count) =>
  ['phone', ...Array.from({ length: count }, (_, i) => `09${String(i).padStart(8, '0')}`)].join(
    '\n',
  )

describe('parseRecipients', () => {
  it.each([
    ['Tab', 'phone\tname\tcode\n0900000001\t小明\tA1\n0900000002\t小華\tB2'],
    ['逗號', 'phone,name,code\n0900000001,小明,A1\n0900000002,小華,B2'],
    [
      'CRLF、BOM 與結尾換行',
      '\uFEFFphone\tname\tcode\r\n0900000001\t小明\tA1\r\n0900000002\t小華\tB2\r\n',
    ],
    [
      '欄位順序不同、名稱前後空白',
      'code\t name \tphone\nA1\t小明\t0900000001\nB2\t小華\t0900000002',
    ],
    ['忽略多餘欄位', 'phone,備註,name,code\n0900000001,x,小明,A1\n0900000002,,小華,B2'],
  ])('%s', (title, text) => {
    expect(parse(text)).toEqual({
      recipients: [person(2, '0900000001', '小明', 'A1'), person(3, '0900000002', '小華', 'B2')],
      errors: new Map(),
      problem: null,
      paddedCount: 0,
    })
  })

  it('略過空白列但保留列號，引號內的換行不算新的一列', () => {
    const text =
      '\t\t\nphone\tname\tcode\n\n0900000001\t"小\n明"\tA1\n\t \t\n0900000002\t小華\tB2\n\n'
    expect(parse(text).recipients).toEqual([
      person(4, '0900000001', '小\n明', 'A1'),
      person(6, '0900000002', '小華', 'B2'),
    ])
  })

  it('以標題列決定分隔符號，不自動偵測', () => {
    expect(
      parse('phone\tname\n0900000001\t您好,小明,請查收', ['name']).recipients[0].variables,
    ).toEqual({
      name: '您好,小明,請查收',
    })
    expect(parse('phone\n0900000001;x', []).recipients[0].phone).toBe('0900000001;x')
  })

  it.each([
    ['第一個欄位名稱', '"備\n註"\tphone\tcode\nx\t0900000001\tA1'],
    ['前面有空白列', '\t\t\n"備\r\n註"\tphone\tcode\r\nx\t0900000001\tA1'],
    ['其他欄位名稱', 'phone\t"備\n註"\tcode\n0900000001\tx\tA1'],
  ])('%s的儲存格內有換行時仍以 Tab 解析', (title, text) => {
    const { recipients, problem } = parse(text, ['code'])
    expect(problem).toBeNull()
    expect(recipients).toMatchObject([{ phone: '0900000001', variables: { code: 'A1' } }])
  })

  it('逗號分隔的欄位名稱可以有引號與換行', () => {
    expect(parse('"備\n註","phone",code\nx,0900000001,A1', ['code']).recipients).toMatchObject([
      { phone: '0900000001', variables: { code: 'A1' } },
    ])
  })

  it.each(['""', '" "', '""\t""'])('只輸入 %s 時顯示缺少欄位，不丟出例外', (text) => {
    expect(parse(text, ['code'])).toMatchObject({
      recipients: [],
      problem: '缺少欄位：phone、code',
    })
  })

  it('只為 9 碼且以 9 開頭的號碼補 0', () => {
    const { recipients, paddedCount } = parse(
      'phone\n900000001\n 900000002 \n0900000003\n+886900000004\n90000000\n800000001',
      [],
    )
    expect(recipients.map(({ phone }) => phone)).toEqual([
      '0900000001',
      '0900000002',
      '0900000003',
      '+886900000004',
      '90000000',
      '800000001',
    ])
    expect(paddedCount).toBe(2)
  })

  it('變數值維持原樣，模板的 phone 變數使用同一欄', () => {
    expect(parse('phone\tcode\n900000001\t 007 ', ['code', 'phone']).recipients[0]).toEqual({
      row: 2,
      phone: '0900000001',
      variables: { code: ' 007 ', phone: '0900000001' },
    })
  })

  it.each([
    ['缺少欄位', 'Phone\tcode\n0900000001\tA1', '缺少欄位：phone、name'],
    ['欄位重複', 'phone\tname\tcode\tname\n0900000001\ta\tb\tc', '欄位重複：name'],
    ['只有標題', 'phone\tname\tcode\n\n', '只有欄位名稱，沒有收件人。'],
    [
      '引號沒有成對',
      'phone\tname\tcode\n0900000001\ta\tb\n0900000002\t"a\tb',
      '第 3 列的引號沒有成對，無法解析。',
    ],
  ])('%s', (title, text, problem) => {
    expect(parse(text).problem).toBe(problem)
  })

  it('空白內容沒有收件人，也不是錯誤', () => {
    expect(parse(' \n\t\n')).toMatchObject({ recipients: [], problem: null })
  })

  it('標示空白值與過多的資料', () => {
    const { errors } = parse('phone,name,code\n,小明,A1\n0900000002, \n0900000003,您好,小明,A1,,')
    expect([...errors]).toEqual([
      [0, { phone: '號碼空白' }],
      [1, { 'variables.name': '值為空白', 'variables.code': '值為空白' }],
      [2, { row: '資料比欄位名稱多，請檢查值裡是否有逗號或 Tab' }],
    ])
  })

  it('最多 1,000 位，超過時不截斷', () => {
    expect(parse(many(1000), [])).toMatchObject({ problem: null })
    const { recipients, problem } = parse(many(1001), [])
    expect(recipients).toHaveLength(1001)
    expect(problem).toBe('一次最多 1,000 位收件人，目前有 1,001 位。')
  })
})

describe('matchRecipientErrors', () => {
  const recipients = [{ row: 2 }, { row: 5 }, { row: 7 }]
  const match = (field, message) => matchRecipientErrors([{ field, message }], recipients)

  it('依位置對應欄位與整列', () => {
    const { byRecipient, others } = matchRecipientErrors(
      [
        { field: 'recipients[1].phone', message: '格式錯誤' },
        { field: 'recipients[1].variables.code', message: '缺少' },
        { field: 'recipients[2]', message: '過長' },
        { field: 'name', message: '必填' },
        { field: 'recipients[9].phone', message: '超出範圍' },
        { field: 'recipients', message: '筆數' },
      ],
      recipients,
    )
    expect([...byRecipient]).toEqual([
      [1, { phone: '格式錯誤', 'variables.code': '缺少' }],
      [2, { row: '過長' }],
    ])
    expect(others.map(({ field }) => field)).toEqual(['name', 'recipients[9].phone', 'recipients'])
  })

  it.each([
    ['與 recipients[1] 的號碼重複', '與第 2 位（第 5 列）的號碼重複'],
    ['與 recipients[9] 的號碼重複', '與 recipients[9] 的號碼重複'],
    ['號碼與 recipients[1] 相同', '號碼與 recipients[1] 相同'],
  ])('重複號碼的訊息：%s', (message, expected) => {
    expect(match('recipients[2].phone', message).byRecipient.get(2)).toEqual({ phone: expected })
  })
})
