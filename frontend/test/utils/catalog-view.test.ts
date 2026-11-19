import { describe, expect, it } from 'vitest'
import {
  contactHref,
  formatConstraintDate,
  formatPack,
  isConstraintSet,
  needsClarification,
  pluralForm,
} from '~/utils/catalog-view'

const normalizeSpaces = (value: string) => value.replace(/\s/g, ' ')

describe('formatPack', () => {
  it('writes a multi-item pack as count × size and a single item as size', () => {
    expect(normalizeSpaces(formatPack({ count: 12, size: 1, unit: 'l' }))).toBe('12 × 1 л')
    expect(normalizeSpaces(formatPack({ count: 1, size: 1, unit: 'kg' }))).toBe('1 кг')
  })
})

describe('pluralForm', () => {
  it.each([
    [1, 'one'],
    [2, 'few'],
    [4, 'few'],
    [5, 'many'],
    [11, 'many'],
    [12, 'many'],
    [21, 'one'],
    [22, 'few'],
    [100, 'many'],
    [111, 'many'],
  ] as const)('%i → %s', (count, form) => {
    expect(pluralForm(count)).toBe(form)
  })
})

describe('contactHref', () => {
  it('builds links only from the stored value', () => {
    expect(contactHref({ channel: 'whatsapp', value: '+7 700 123-45-67' })).toBe('https://wa.me/77001234567')
    expect(contactHref({ channel: 'phone', value: '+7 (700) 123-45-67' })).toBe('tel:+77001234567')
    expect(contactHref({ channel: 'email', value: ' buyer@example.com ' })).toBe('mailto:buyer@example.com')
  })

  it('returns null instead of inventing a link for an empty or unusable value', () => {
    expect(contactHref({ channel: 'whatsapp', value: '' })).toBeNull()
    expect(contactHref({ channel: 'phone', value: 'позвонить завтра' })).toBeNull()
    expect(contactHref({ channel: 'email', value: '   ' })).toBeNull()
  })
})

describe('constraints', () => {
  it('knows when a constraint is set', () => {
    expect(isConstraintSet(null)).toBe(false)
    expect(isConstraintSet('')).toBe(false)
    expect(isConstraintSet('  ')).toBe(false)
    expect(isConstraintSet([])).toBe(false)
    expect(isConstraintSet(['A'])).toBe(true)
    expect(isConstraintSet(0)).toBe(true)
    expect(isConstraintSet(false)).toBe(true)
  })

  it('requires the delivery address and date before calculation by default', () => {
    expect(needsClarification({ key: 'deliveryAddress', value: null })).toBe(true)
    expect(needsClarification({ key: 'deliveryDate', value: '' })).toBe(true)
    expect(needsClarification({ key: 'deliveryDate', value: '2026-11-05' })).toBe(false)
    expect(needsClarification({ key: 'maxSuppliers', value: null })).toBe(false)
  })

  it('lets a row opt in or out of the requirement', () => {
    expect(needsClarification({ key: 'maxSuppliers', value: null, requiredForCalculation: true })).toBe(true)
    expect(needsClarification({ key: 'deliveryAddress', value: null, requiredForCalculation: false })).toBe(false)
  })

  it('formats a date-only value as the same calendar day', () => {
    expect(formatConstraintDate('2026-11-05')).toContain('5 ноября 2026')
  })
})
