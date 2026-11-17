import { describe, expect, it } from 'vitest'
import type { Calculation, Cart, InfeasibilityReason, Variant } from '../../app/utils/api-types-procurement'
import {
  brandsToText,
  canCalculate,
  compareVariantTotals,
  formatApiQuantity,
  itemUnits,
  overbuyAction,
  parseBrands,
  parseQuantityValue,
  planSuggestion,
  unitsOfDimension,
  variantName,
} from '../../app/utils/procurement-view'
import cartDraft from '../../../docs/api/fixtures/procurement/cart-get-draft.json'
import cartEmpty from '../../../docs/api/fixtures/procurement/cart-get-empty.json'
import infeasible from '../../../docs/api/fixtures/procurement/calculation-no-feasible-constraints.json'
import complete from '../../../docs/api/fixtures/procurement/calculation-complete.json'
import partialUnknown from '../../../docs/api/fixtures/procurement/calculation-partial-unknown-delivery-price.json'

const cart = (patch: Partial<Cart> = {}): Cart => ({ ...(cartDraft.body as unknown as Cart), ...patch })
const reasons = (infeasible.body as unknown as Calculation).reasons
const reasonFor = (code: string): InfeasibilityReason => reasons.find(reason => reason.code === code)!

describe('suggestion → constraint mapping', () => {
  it('ALLOW_OVERBUY switches overbuy on for the affected item and recalculates', () => {
    const base = cart()
    const plan = planSuggestion(reasonFor('OVERBUY_NOT_ALLOWED'), base)
    expect(plan).toEqual({
      kind: 'items',
      changes: [{ itemId: reasonFor('OVERBUY_NOT_ALLOWED').itemIds[0], patch: { allowOverbuy: true } }],
      recalculate: true,
    })
    expect(overbuyAction(reasonFor('OVERBUY_NOT_ALLOWED'), base)).toBe('allow')
  })

  it('ALLOW_OVERBUY on an item that already allows it removes the limit instead', () => {
    const base = cart()
    base.items = base.items.map(item => ({ ...item, allowOverbuy: true, maxOverbuy: { value: '2', unit: 'L' } }))
    const reason = reasonFor('OVERBUY_NOT_ALLOWED')
    expect(planSuggestion(reason, base)).toMatchObject({ kind: 'items', changes: [{ patch: { maxOverbuy: null } }] })
    expect(overbuyAction(reason, base)).toBe('removeLimit')
  })

  it('ALLOW_ANALOGS switches analogs on only where they are off', () => {
    const base = cart()
    const reason: InfeasibilityReason = { code: 'ANALOG_NOT_ALLOWED', itemIds: [base.items[0]!.id, base.items[1]!.id], supplierIds: [], message: '', suggestion: 'ALLOW_ANALOGS' }
    base.items = base.items.map((item, index) => ({ ...item, allowAnalogs: index === 1 }))
    expect(planSuggestion(reason, base)).toEqual({
      kind: 'items',
      changes: [{ itemId: base.items[0]!.id, patch: { allowAnalogs: true } }],
      recalculate: true,
    })
  })

  it('RAISE_MAX_SUPPLIERS raises the limit by one, keeping the other constraints', () => {
    const base = cart()
    base.constraints = { ...base.constraints, maxSuppliers: 1, desiredDeliveryDate: '2026-11-17' }
    const plan = planSuggestion(reasonFor('MAX_SUPPLIERS_EXCEEDED'), base)
    expect(plan).toEqual({ kind: 'constraints', constraints: { ...base.constraints, maxSuppliers: 2 }, recalculate: true })
  })

  it('RAISE_MAX_SUPPLIERS without a limit has nothing to change', () => {
    const base = cart()
    base.constraints = { ...base.constraints, maxSuppliers: null }
    expect(planSuggestion(reasonFor('MAX_SUPPLIERS_EXCEEDED'), base)).toEqual({ kind: 'none' })
  })

  it('a date and suppliers are chosen by the user, never guessed', () => {
    expect(planSuggestion(reasonFor('DELIVERY_DATE_UNREACHABLE'), cart())).toEqual({ kind: 'edit', target: 'date' })
    const change: InfeasibilityReason = { code: 'ZONE_NOT_COVERED', itemIds: [], supplierIds: [], message: '', suggestion: 'CHANGE_SUPPLIERS' }
    expect(planSuggestion(change, cart())).toEqual({ kind: 'edit', target: 'suppliers' })
  })

  it('no suggestion means no button', () => {
    const none: InfeasibilityReason = { code: 'NO_OFFERS_FOR_ITEM', itemIds: [], supplierIds: [], message: '', suggestion: null }
    expect(planSuggestion(none, cart())).toEqual({ kind: 'none' })
  })
})

describe('totals and differences', () => {
  const variants = (complete.body as unknown as Calculation).variants
  const partial = (partialUnknown.body as unknown as Calculation).variants[0]!

  it('compares confirmed totals only against an explicit baseline', () => {
    const [first, second] = variants as [Variant, Variant]
    if (!first.totals.total || !second.totals.total) {
      throw new Error('fixture must have two known totals')
    }
    const difference = compareVariantTotals(second, first)!
    expect(difference.direction).not.toBe('same')
    expect(Number(difference.amount.amount)).toBeCloseTo(Math.abs(Number(second.totals.total.amount) - Number(first.totals.total.amount)), 2)
    expect(compareVariantTotals(first, first)).toBeNull()
  })

  it('an unknown total is never compared', () => {
    expect(partial.totals.total).toBeNull()
    expect(compareVariantTotals(partial, variants[0]!)).toBeNull()
    expect(compareVariantTotals(variants[0]!, partial)).toBeNull()
  })

  it('names variants A, B, C', () => {
    expect([0, 1, 2].map(variantName)).toEqual(['A', 'B', 'C'])
  })
})

describe('units and quantities', () => {
  it('offers only units of the same dimension', () => {
    expect(unitsOfDimension('L')).toEqual(['L', 'ML'])
    expect(unitsOfDimension('G')).toEqual(['KG', 'G'])
    expect(unitsOfDimension('PCS')).toEqual(['PCS'])
    expect(unitsOfDimension('L')).not.toContain('KG')
  })

  it('a catalog item keeps its dimension, a custom one may pick any unit', () => {
    const base = cart()
    const milk = base.items[0]!
    expect(itemUnits(milk)).toEqual(['L', 'ML'])
    expect(itemUnits({ ...milk, kind: 'CUSTOM' })).toContain('KG')
  })

  it('an empty or non-positive field is not a quantity', () => {
    expect(parseQuantityValue(null)).toBeNull()
    expect(parseQuantityValue(0)).toBeNull()
    expect(parseQuantityValue(-2)).toBeNull()
    expect(parseQuantityValue(1.5)).toBe('1.5')
  })

  it('formats quantity with the unit label', () => {
    expect(formatApiQuantity({ value: '20', unit: 'L' })).toBe('20 л')
    expect(formatApiQuantity({ value: '10', unit: 'KG' })).toBe('10 кг')
  })

  it('splits brands on commas and drops repeats', () => {
    expect(parseBrands(' Daily, Lactel;Daily ,, ')).toEqual(['Daily', 'Lactel'])
    expect(brandsToText(['Daily', 'Lactel'])).toBe('Daily, Lactel')
    expect(parseBrands('')).toEqual([])
  })
})

describe('calculation is allowed only when nothing is missing', () => {
  it('blocks on the server list and on an empty supplier choice', () => {
    expect(canCalculate(cart({ missingForCalculation: [] }))).toBe(true)
    expect(canCalculate(cart({ missingForCalculation: ['DELIVERY_DATE'] }))).toBe(false)
    const none = cart({ missingForCalculation: [] })
    none.constraints = { ...none.constraints, supplierMode: 'SELECTED_ONLY', selectedSupplierIds: [] }
    expect(canCalculate(none)).toBe(false)
    expect(canCalculate(cart({ status: 'CHECKED_OUT' }))).toBe(false)
  })

  it('the empty-cart fixture lists the items as missing', () => {
    expect((cartEmpty.body as unknown as Cart).missingForCalculation).toContain('ITEMS')
  })
})
