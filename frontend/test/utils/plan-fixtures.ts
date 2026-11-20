import type { CheckoutOptions, CheckoutPlan, CheckoutPreview, PlanKind, PlanLine, PlanPart } from '../../app/utils/api-types-procurement'

export const money = (amount: string) => ({ amount, currency: 'KZT' })
export const supplier = (id: string, name: string) => ({ id, name, verificationStatus: 'VERIFIED' as const, managed: true, isMySupplier: false, isPrivateRecord: false })

export const planLine = (overrides: Partial<PlanLine> = {}): PlanLine => ({
  offerId: 'o2',
  cartOfferId: 'o1',
  productId: 'p1',
  name: 'Сметана 20 % 400 г',
  brand: 'Ферма Алатау',
  saleUnit: { kind: 'PACK', label: 'Стакан 400 г' },
  quantity: '4',
  need: { value: '1.6', unit: 'KG' },
  purchased: { value: '1.6', unit: 'KG' },
  overbuy: null,
  unitPrice: money('700.00'),
  lineTotal: money('2800.00'),
  change: null,
  ...overrides,
})

export const part = (lines: PlanLine[], name = 'Поставщик Б', overrides: Partial<PlanPart> = {}): PlanPart => ({
  supplier: supplier('s-b', name),
  mine: false,
  lines,
  goodsTotal: money('2800.00'),
  delivery: { kind: 'FREE' },
  minimumOrder: { rule: { kind: 'NONE' }, met: 'YES', shortfall: null },
  total: money('2800.00'),
  why: ['CHEAPEST_FOR_LINES'],
  ...overrides,
})

export const plan = (overrides: Partial<CheckoutPlan> = {}): CheckoutPlan => ({
  kind: 'FEWER_DELIVERIES',
  feasible: true,
  parts: [part([planLine({ change: 'SUPPLIER' })])],
  deliveriesCount: 1,
  totals: { goodsKnown: money('2800.00'), deliveryKnown: money('0.00'), total: money('2800.00'), overbuyLines: 0 },
  confirmed: true,
  differenceFromAsIs: money('-300.00'),
  replacements: 1,
  clarifications: [],
  excluded: [],
  unmet: [],
  ...overrides,
})

export const infeasible = (kind: PlanKind): CheckoutPlan => plan({
  kind,
  feasible: false,
  parts: [],
  deliveriesCount: 0,
  totals: { goodsKnown: money('0.00'), deliveryKnown: money('0.00'), total: null, overbuyLines: 0 },
  confirmed: false,
  differenceFromAsIs: null,
  replacements: 0,
  unmet: [{ cartOfferId: 'o1', name: 'Сметана 20 %', reasons: ['NOT_MY_SUPPLIER', 'NOT_MY_SUPPLIER', 'ABSENT'] }],
})

export const defaultOptions: CheckoutOptions = { allowAlternatives: false, allowOverbuy: false, desiredDeliveryDate: '2026-11-21' }

export const preview = (overrides: Partial<CheckoutPreview> = {}): CheckoutPreview => ({
  options: defaultOptions,
  plans: [plan({ kind: 'AS_IS', differenceFromAsIs: null, replacements: 0 }), plan({ kind: 'CHEAPEST' }), plan({ kind: 'FEWER_DELIVERIES' }), infeasible('MY_SUPPLIERS')],
  recommended: 'CHEAPEST',
  fingerprint: 'fp-1',
  calculatedAt: '2026-11-20T10:00:00Z',
  cartUpdatedAt: '2026-11-20T09:59:00Z',
  blockedOfferIds: [],
  ...overrides,
})
