import { describe, expect, it } from 'vitest'
import { formatMoney, formatQuantity, isKnownAmount } from '~/utils/format'

const normalizeSpaces = (value: string | null) => value?.replace(/\s/g, ' ') ?? null

describe('formatMoney', () => {
  it('formats tenge without fake fractions', () => {
    expect(normalizeSpaces(formatMoney({ amount: '14400', currency: 'KZT' }))).toBe('14 400 ₸')
  })

  it('keeps real fractions', () => {
    expect(normalizeSpaces(formatMoney({ amount: '125.5', currency: 'KZT' }))).toBe('125,50 ₸')
  })

  it('never turns an unknown amount into zero', () => {
    expect(formatMoney(null)).toBeNull()
    expect(formatMoney(undefined)).toBeNull()
    expect(formatMoney({ amount: '', currency: 'KZT' })).toBeNull()
    expect(isKnownAmount({ amount: '0', currency: 'KZT' })).toBe(true)
  })
})

describe('formatQuantity', () => {
  it('uses explicit units', () => {
    expect(normalizeSpaces(formatQuantity(20, 'l'))).toBe('20 л')
    expect(normalizeSpaces(formatQuantity(2.5, 'kg'))).toBe('2,5 кг')
  })
})
