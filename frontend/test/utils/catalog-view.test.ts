import { describe, expect, it } from 'vitest'
import {
  contactHref,
  formatConstraintDate,
  formatPack,
  isConstraintSet,
  needsClarification,
  planPacks,
  pluralForm,
} from '~/utils/catalog-view'

const normalizeSpaces = (value: string) => value.replace(/\s/g, ' ')

describe('planPacks', () => {
  it('T-06: 20 л with 12 × 1 л needs 2 packs, buys 24 л, overbuys 4 л', () => {
    expect(planPacks({ value: 20, unit: 'l' }, { count: 12, size: 1, unit: 'l' })).toEqual({
      status: 'ok',
      unit: 'l',
      packVolume: 12,
      packs: 2,
      purchased: 24,
      overbuy: 4,
    })
  })

  it('T-06: 20 л with 6 × 1 л needs 4 packs, buys 24 л, overbuys 4 л', () => {
    expect(planPacks({ value: 20, unit: 'l' }, { count: 6, size: 1, unit: 'l' })).toMatchObject({
      status: 'ok',
      packs: 4,
      purchased: 24,
      overbuy: 4,
    })
  })

  it('has no overbuy when the need is a whole number of packs', () => {
    expect(planPacks({ value: 24, unit: 'l' }, { count: 12, size: 1, unit: 'l' })).toMatchObject({
      packs: 2,
      purchased: 24,
      overbuy: 0,
    })
  })

  it('buys one pack for a small need', () => {
    expect(planPacks({ value: 1, unit: 'kg' }, { count: 1, size: 5, unit: 'kg' })).toMatchObject({
      packs: 1,
      purchased: 5,
      overbuy: 4,
    })
  })

  it('is not fooled by binary float noise (1.1 / 0.1 is not 12 packs)', () => {
    expect(planPacks({ value: 1.1, unit: 'l' }, { count: 1, size: 0.1, unit: 'l' })).toMatchObject({
      packs: 11,
      purchased: 1.1,
      overbuy: 0,
    })
  })

  it('does not convert different units: л vs кг is not comparable', () => {
    expect(planPacks({ value: 20, unit: 'kg' }, { count: 12, size: 1, unit: 'l' })).toEqual({ status: 'units_differ' })
    // Even related units of the same quantity are not converted on our own.
    expect(planPacks({ value: 500, unit: 'ml' }, { count: 12, size: 1, unit: 'l' })).toEqual({ status: 'units_differ' })
  })

  it('treats an empty, zero or negative need as no need, never as 0 packs', () => {
    const pack = { count: 12, size: 1, unit: 'l' as const }
    expect(planPacks({ value: null, unit: 'l' }, pack)).toEqual({ status: 'no_need' })
    expect(planPacks({ value: 0, unit: 'l' }, pack)).toEqual({ status: 'no_need' })
    expect(planPacks({ value: -3, unit: 'l' }, pack)).toEqual({ status: 'no_need' })
  })

  it('rejects an unusable pack', () => {
    expect(planPacks({ value: 20, unit: 'l' }, { count: 0, size: 1, unit: 'l' })).toEqual({ status: 'invalid_pack' })
    expect(planPacks({ value: 20, unit: 'l' }, { count: 12, size: 0, unit: 'l' })).toEqual({ status: 'invalid_pack' })
  })
})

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
