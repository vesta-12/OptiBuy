import { describe, expect, it } from 'vitest'
import type { Cart } from '../../app/utils/api-types-procurement'
import { buildOptions, changeRows, isChoosable, overbuyRows, pickPlan, planKey, sameOptions, staleReason, uniqueReasons } from '../../app/utils/checkout-view'
import { defaultOptions, infeasible, part, plan, planLine, preview, supplier } from './plan-fixtures'

const NOW = new Date('2026-11-20T08:00:00Z')

describe('conditions of the calculation', () => {
  it('sends the date only when it is valid (not in the past)', () => {
    expect(buildOptions({ allowAlternatives: true, allowOverbuy: false }, '2026-11-21', NOW))
      .toEqual({ allowAlternatives: true, allowOverbuy: false, desiredDeliveryDate: '2026-11-21' })
    expect(buildOptions({ allowAlternatives: false, allowOverbuy: false }, '2026-11-01', NOW).desiredDeliveryDate).toBeNull()
    expect(buildOptions({ allowAlternatives: false, allowOverbuy: false }, '', NOW).desiredDeliveryDate).toBeNull()
  })

  it('compares all three conditions', () => {
    expect(sameOptions(defaultOptions, { ...defaultOptions })).toBe(true)
    expect(sameOptions(defaultOptions, { ...defaultOptions, allowOverbuy: true })).toBe(false)
    expect(sameOptions(defaultOptions, { ...defaultOptions, desiredDeliveryDate: null })).toBe(false)
  })
})

describe('a stale calculation', () => {
  const base = { preview: preview(), options: defaultOptions, cartUpdatedAt: '2026-11-20T09:59:00Z' }

  it('is current when nothing changed since the calculation', () => {
    expect(staleReason(base)).toBeNull()
    expect(staleReason({ ...base, preview: null })).toBeNull()
  })

  it('is stale after a change of the conditions', () => {
    expect(staleReason({ ...base, options: { ...defaultOptions, allowAlternatives: true } })).toBe('OPTIONS')
  })

  it('is stale when the cart is newer than the calculation, not when it is the same or older', () => {
    expect(staleReason({ ...base, cartUpdatedAt: '2026-11-20T10:05:00Z' })).toBe('CART')
    expect(staleReason({ ...base, cartUpdatedAt: '2026-11-20T09:00:00Z' })).toBeNull()
    expect(staleReason({ ...base, cartUpdatedAt: null })).toBeNull()
  })

  it('is stale after the server refused the checkout (OFFERS_CHANGED, PLAN_NOT_AVAILABLE)', () => {
    expect(staleReason({ ...base, forced: true })).toBe('SERVER')
  })
})

describe('the chosen plan', () => {
  it('keeps the choice of the user while it is admissible', () => {
    expect(pickPlan(preview(), 'FEWER_DELIVERIES')).toBe('FEWER_DELIVERIES')
  })

  it('falls back to the recommended plan, then to the first admissible one', () => {
    expect(pickPlan(preview(), 'MY_SUPPLIERS')).toBe('CHEAPEST')
    expect(pickPlan(preview(), null)).toBe('CHEAPEST')
    expect(pickPlan(preview({ recommended: null }), null)).toBe('AS_IS')
  })

  it('chooses nothing when no plan is admissible', () => {
    const none = preview({ plans: [infeasible('AS_IS'), infeasible('CHEAPEST')], recommended: null })
    expect(pickPlan(none, 'AS_IS')).toBeNull()
    expect(isChoosable(none.plans[0] ?? null)).toBe(false)
    expect(isChoosable(plan())).toBe(true)
  })

  it('names the four kinds for the i18n keys', () => {
    expect((['AS_IS', 'CHEAPEST', 'FEWER_DELIVERIES', 'MY_SUPPLIERS'] as const).map(planKey)).toEqual(['asIs', 'cheapest', 'fewer', 'mine'])
  })
})

describe('rows of a plan card', () => {
  const cart = {
    lines: [{
      offerId: 'o1',
      product: { id: 'p1', name: 'Сметана 20 % 400 г', brand: 'Простоквашино', imageUrl: null },
      supplier: supplier('s-a', 'Поставщик А'),
      saleUnit: { kind: 'PACK', label: 'Ящик 12 × 400 г' },
    }],
  } as unknown as Cart

  it('describes another supplier, another pack and an alternative product', () => {
    const rows = changeRows(plan({
      parts: [part([
        planLine({ change: 'SUPPLIER' }),
        planLine({ offerId: 'o3', change: 'PACK', saleUnit: { kind: 'PACK', label: 'Стакан 400 г' } }),
        planLine({ offerId: 'o4', change: 'ALTERNATIVE', name: 'Сметана 20 % 350 г', brand: 'Ферма Алатау' }),
        planLine({ offerId: 'o5', change: null }),
      ])],
    }), cart)
    expect(rows).toEqual([
      { kind: 'SUPPLIER', name: 'Сметана 20 % 400 г «Ферма Алатау»', from: 'Поставщик А', to: 'Поставщик Б' },
      { kind: 'PACK', name: 'Сметана 20 % 400 г «Ферма Алатау»', from: 'Ящик 12 × 400 г', to: 'Стакан 400 г' },
      { kind: 'ALTERNATIVE', name: 'Сметана 20 % 350 г «Ферма Алатау»', from: 'Сметана 20 % 400 г «Простоквашино»', to: 'Сметана 20 % 350 г «Ферма Алатау»' },
    ])
  })

  it('does not invent the previous value when the cart line is unknown', () => {
    const rows = changeRows(plan(), null)
    expect(rows[0]?.from).toBeNull()
  })

  it('lists only the lines that buy more than they need', () => {
    const rows = overbuyRows(plan({
      parts: [part([
        planLine({ name: 'Молоко', brand: null, need: { value: '20', unit: 'L' }, purchased: { value: '24', unit: 'L' }, overbuy: { value: '4', unit: 'L' } }),
        planLine({ offerId: 'o9' }),
      ])],
    }))
    expect(rows).toEqual([{ name: 'Молоко', purchased: '24 л', need: '20 л', extra: '4 л' }])
  })

  it('removes repeated reasons and keeps the order', () => {
    expect(uniqueReasons(['NOT_MY_SUPPLIER', 'NOT_MY_SUPPLIER', 'ABSENT'])).toEqual(['NOT_MY_SUPPLIER', 'ABSENT'])
  })
})
