import { describe, expect, it } from 'vitest'
import type { Cart, CheckoutPlan, MinimumOrderState, PlanLine, PlanPart } from '../../app/utils/api-types-procurement'
import {
  almatyDate,
  canCheckout,
  defaultDeliveryDate,
  deliveryView,
  isDeliveryDateValid,
  minimumView,
  planDifference,
  planReplacements,
} from '../../app/utils/cart-view'

const money = (amount: string) => ({ amount, currency: 'KZT' })
const supplier = (id: string, name: string) => ({ id, name, verificationStatus: 'VERIFIED' as const, managed: true, isMySupplier: false, isPrivateRecord: false })

const planLine = (offerId: string, fromOfferId: string | null): PlanLine => ({
  offerId,
  fromOfferId,
  name: 'Сметана 20 % 400 г',
  brand: 'Ферма Алатау',
  saleUnit: { kind: 'PACK', label: 'Стакан 400 г' },
  quantity: '4',
  unitPrice: money('700.00'),
  lineTotal: money('2800.00'),
})

const part = (lines: PlanLine[], name: string): PlanPart => ({
  supplier: supplier('s-b', name),
  lines,
  goodsTotal: money('2800.00'),
  delivery: { kind: 'FREE' },
  minimumOrder: { rule: { kind: 'NONE' }, met: 'YES', shortfall: null },
  total: money('2800.00'),
})

const plan = (overrides: Partial<CheckoutPlan>): CheckoutPlan => ({
  kind: 'FEWER_DELIVERIES',
  parts: [part([planLine('o2', 'o1')], 'Поставщик Б')],
  deliveriesCount: 1,
  totals: { goodsKnown: money('2800.00'), deliveryKnown: money('0.00'), total: money('2800.00') },
  differenceFromAsIs: money('-300.00'),
  replacements: 1,
  ...overrides,
})

describe('delivery and minimum order wording', () => {
  it('never turns an unknown delivery into free or into 0', () => {
    expect(deliveryView({ kind: 'UNKNOWN', reason: 'BY_AGREEMENT' })).toEqual({ kind: 'unknown' })
    expect(deliveryView({ kind: 'UNKNOWN', reason: 'ZONE_UNKNOWN' })).toEqual({ kind: 'unknown' })
    expect(deliveryView({ kind: 'FREE' })).toEqual({ kind: 'free' })
    expect(deliveryView({ kind: 'KNOWN', cost: money('1500.00') })).toEqual({ kind: 'known', amount: money('1500.00') })
  })

  it('tells met, short with the shortfall, and unknown apart', () => {
    const rule = { kind: 'AMOUNT', amount: money('10000.00'), includesDelivery: 'NO' } as const
    const state = (met: MinimumOrderState['met'], shortfall: MinimumOrderState['shortfall'] = null): MinimumOrderState => ({ rule, met, shortfall })
    expect(minimumView(state('YES')).kind).toBe('met')
    expect(minimumView(state('NO', money('2500.00')))).toEqual({ kind: 'short', shortfall: money('2500.00'), amount: money('10000.00') })
    expect(minimumView(state('UNKNOWN')).kind).toBe('unknown')
    expect(minimumView({ rule: { kind: 'NONE' }, met: 'YES', shortfall: null }).kind).toBe('none')
    expect(minimumView({ rule: { kind: 'UNKNOWN' }, met: 'UNKNOWN', shortfall: null }).kind).toBe('unknown')
  })
})

describe('plans', () => {
  it('reports the difference with a direction and an absolute amount', () => {
    expect(planDifference(plan({ differenceFromAsIs: money('-300.00') }))).toEqual({ direction: 'lower', amount: money('300.00') })
    expect(planDifference(plan({ differenceFromAsIs: money('450.50') }))).toEqual({ direction: 'higher', amount: money('450.50') })
    expect(planDifference(plan({ differenceFromAsIs: money('0.00') }))?.direction).toBe('same')
  })

  it('has no difference when the server could not compute it, and none for «Как в корзине»', () => {
    expect(planDifference(plan({ differenceFromAsIs: null }))).toBeNull()
    expect(planDifference(plan({ kind: 'AS_IS', differenceFromAsIs: money('10.00') }))).toBeNull()
  })

  it('lists the replacements with the old supplier from the cart', () => {
    const cart = { lines: [{ offerId: 'o1', supplier: supplier('s-a', 'Поставщик А') }] } as unknown as Cart
    expect(planReplacements(plan({}), cart)).toEqual([
      { name: 'Сметана 20 % 400 г', brand: 'Ферма Алатау', from: 'Поставщик А', to: 'Поставщик Б', unitPrice: money('700.00') },
    ])
  })

  it('lists no replacements for lines that stayed with their supplier', () => {
    const stay = plan({ parts: [part([planLine('o1', null)], 'Поставщик А')], replacements: 0 })
    expect(planReplacements(stay, null)).toEqual([])
  })
})

describe('cart state', () => {
  const cart = (problem: 'UNAVAILABLE' | null, groups: number): Cart => ({
    lines: [{ problem }],
    groups: Array.from({ length: groups }, () => ({})),
  } as unknown as Cart)

  it('allows checkout only with groups and without unavailable lines', () => {
    expect(canCheckout(cart(null, 1))).toBe(true)
    expect(canCheckout(cart('UNAVAILABLE', 1))).toBe(false)
    expect(canCheckout(cart(null, 0))).toBe(false)
    expect(canCheckout(null)).toBe(false)
  })
})

describe('delivery date (Almaty)', () => {
  // 2026-11-19 20:00 UTC is already 2026-11-20 01:00 in Almaty (UTC+5).
  const now = new Date('2026-11-19T20:00:00Z')

  it('uses the Almaty calendar day, tomorrow by default', () => {
    expect(almatyDate(0, now)).toBe('2026-11-20')
    expect(defaultDeliveryDate(now)).toBe('2026-11-21')
  })

  it('accepts today and later, refuses the past and malformed text', () => {
    expect(isDeliveryDateValid('2026-11-20', now)).toBe(true)
    expect(isDeliveryDateValid('2026-12-01', now)).toBe(true)
    expect(isDeliveryDateValid('2026-11-19', now)).toBe(false)
    expect(isDeliveryDateValid('20.11.2026', now)).toBe(false)
    expect(isDeliveryDateValid('', now)).toBe(false)
  })
})
