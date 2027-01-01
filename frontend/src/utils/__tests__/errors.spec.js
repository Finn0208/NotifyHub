import { describe, expect, it } from 'vitest'
import { errorMessage, toFormErrors } from '../errors'

describe('toFormErrors', () => {
  it('對應到欄位，同一欄位只取第一個', () => {
    const error = {
      code: 'VALIDATION_FAILED',
      errors: [
        { field: 'email', message: '第一個' },
        { field: 'email', message: '第二個' },
      ],
    }
    expect(toFormErrors(error, ['email'])).toEqual({ fields: { email: '第一個' }, form: null })
  })

  it('無法對應欄位時顯示整張表單的訊息', () => {
    const error = { code: 'VALIDATION_FAILED', errors: [{ field: 'other', message: 'x' }] }
    expect(toFormErrors(error, ['email'])).toEqual({ fields: {}, form: errorMessage(error) })
  })

  it('未知的 code 也有訊息', () => {
    expect(errorMessage({ code: 'METHOD_NOT_ALLOWED' })).toContain('未預期')
  })
})
