import { describe, expect, it } from 'vitest'
import type { SaleUnit } from '../../app/utils/api-types-procurement'
import {
  formatQuantityNumber,
  isAtMinimum,
  isValidQuantity,
  normalizeQuantity,
  parseQuantity,
  quantityToApi,
  quantityWithUnit,
  sameSaleUnit,
  stepQuantity,
} from '../../app/utils/quantity'

const pack: SaleUnit = { kind: 'PACK', label: 'Бутылка 1,5 л' }
const cheese: SaleUnit = { kind: 'WEIGHT', unit: 'KG', step: '0.5', min: '1', label: 'кг' }

describe('parseQuantity', () => {
  it('reads a decimal comma, a dot and spaces', () => {
    expect(parseQuantity('1,5')).toBe(1.5)
    expect(parseQuantity('1.5')).toBe(1.5)
    expect(parseQuantity(' 2 ')).toBe(2)
    expect(parseQuantity('1 500,5')).toBe(1500.5)
  })

  it('refuses empty, text, zero and negative values', () => {
    for (const text of ['', 'abc', '0', '-1', '1,2,3', ',']) {
      expect(parseQuantity(text), text).toBeNull()
    }
  })
})

describe('normalizeQuantity', () => {
  it('rounds packs to a whole number of at least 1 and at most 9999', () => {
    expect(normalizeQuantity(2.6, pack)).toBe(3)
    expect(normalizeQuantity(0.2, pack)).toBe(1)
    expect(normalizeQuantity(123456, pack)).toBe(9999)
  })

  it('snaps weight to the step and keeps the supplier minimum', () => {
    expect(normalizeQuantity(1.3, cheese)).toBe(1.5)
    expect(normalizeQuantity(0.2, cheese)).toBe(1)
    expect(normalizeQuantity(2.76, cheese)).toBe(3)
  })

  it('does not drift on decimal steps', () => {
    const tenth: SaleUnit = { kind: 'WEIGHT', unit: 'L', step: '0.1', min: '0.1', label: 'л' }
    expect(normalizeQuantity(0.30000000000000004, tenth)).toBe(0.3)
    expect(stepQuantity(0.2, tenth, 1)).toBe(0.3)
  })
})

describe('stepQuantity', () => {
  it('steps packs by one and asks to remove at 1', () => {
    expect(stepQuantity(3, pack, 1)).toBe(4)
    expect(stepQuantity(3, pack, -1)).toBe(2)
    expect(stepQuantity(1, pack, -1)).toBe(0)
    expect(isAtMinimum(1, pack)).toBe(true)
    expect(isAtMinimum(2, pack)).toBe(false)
  })

  it('steps weight by the step and removes below the minimum', () => {
    expect(stepQuantity(1, cheese, 1)).toBe(1.5)
    expect(stepQuantity(1.5, cheese, -1)).toBe(1)
    expect(stepQuantity(1, cheese, -1)).toBe(0)
    expect(stepQuantity(0, cheese, 1)).toBe(1)
  })
})

describe('isValidQuantity', () => {
  it('accepts only what the server accepts', () => {
    expect(isValidQuantity(3, pack)).toBe(true)
    expect(isValidQuantity(2.5, pack)).toBe(false)
    expect(isValidQuantity(0, pack)).toBe(false)
    expect(isValidQuantity(1.5, cheese)).toBe(true)
    expect(isValidQuantity(1.2, cheese)).toBe(false)
    expect(isValidQuantity(0.5, cheese)).toBe(false)
    expect(isValidQuantity(10000, pack)).toBe(false)
  })
})

describe('formatting', () => {
  it('writes a decimal comma and no trailing zeros', () => {
    expect(formatQuantityNumber(1.5)).toBe('1,5')
    expect(formatQuantityNumber('2.000')).toBe('2')
  })

  it('sends a plain decimal string', () => {
    expect(quantityToApi(2)).toBe('2')
    expect(quantityToApi(2.5)).toBe('2.5')
    expect(quantityToApi(0.125)).toBe('0.125')
  })

  it('words a quantity with its sale unit', () => {
    expect(quantityWithUnit('3', pack)).toBe('3 × Бутылка 1,5 л')
    expect(quantityWithUnit('2.5', cheese)).toBe('2,5 кг')
  })

  it('treats the same kind of pack and the same measure as the same sale unit', () => {
    expect(sameSaleUnit(pack, { kind: 'PACK', label: 'Бутылка 1,5 л' })).toBe(true)
    expect(sameSaleUnit(pack, { kind: 'PACK', label: 'Блок 6 × 1,5 л' })).toBe(false)
    expect(sameSaleUnit(cheese, { ...cheese, step: '1' } as SaleUnit)).toBe(true)
    expect(sameSaleUnit(cheese, { ...cheese, unit: 'L' } as SaleUnit)).toBe(false)
    expect(sameSaleUnit(pack, cheese)).toBe(false)
  })
})
