import { describe, expect, it } from 'vitest'
import { newPasswordErrors, passwordProblem } from '../password'

const TOO_SHORT = '密碼至少 12 個字元'
const TOO_LONG = '密碼過長，UTF-8 編碼不可超過 72 bytes（中文字通常占 3 bytes）'
const BLANK = '密碼不可全為空白'

describe('新密碼的規則與後端相同', () => {
  it.each([
    ['11 個字元', 'a'.repeat(11), TOO_SHORT],
    ['12 個字元', 'a'.repeat(12), null],
    ['72 bytes', 'a'.repeat(72), null],
    ['73 bytes', 'a'.repeat(73), TOO_LONG],
    ['24 個中文字為 72 bytes', '密'.repeat(24), null],
    ['25 個中文字為 75 bytes', '密'.repeat(25), TOO_LONG],
    ['emoji 算一個字元，11 個', '😀'.repeat(11), TOO_SHORT],
    ['emoji 算一個字元，12 個', '😀'.repeat(12), null],
    ['空字串', '', BLANK],
    ['半形空白', ' '.repeat(12), BLANK],
    ['全形空白', '\u3000'.repeat(12), BLANK],
    ['Java 視為空白的控制字元', '\u001c'.repeat(12), BLANK],
    ['Java 不視為空白的不換行空格', '\u00a0'.repeat(12), null],
    ['前後的空白也計入', ' aaaaaaaaaa ', null],
  ])('%s', (title, password, expected) => {
    expect(passwordProblem(password)).toBe(expected)
  })

  it('密碼合格才比對兩次輸入', () => {
    expect(newPasswordErrors('password', 'short', 'other')).toEqual({ password: TOO_SHORT })
    expect(newPasswordErrors('password', 'a'.repeat(12), 'other')).toEqual({
      confirmation: '兩次輸入的密碼不同',
    })
    expect(newPasswordErrors('password', 'a'.repeat(12), 'a'.repeat(12))).toBeNull()
  })
})
