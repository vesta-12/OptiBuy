/**
 * Synthetic procurement data for the cafe purchase flow mockups: calculation variants (C-07),
 * purchases with a request to each supplier (C-10), the user's own marks (C-11) and the history
 * (C-12). Real code: docs/api/04-procurement.md; every number here is invented and is NOT market data.
 *
 * Invariants kept in the fixtures (MVP_USER_STORIES §7–§8):
 * - T-06 is exact: milk 20 л, A = 2 × (12 × 1 л) × 7 200 ₸ + доставка 2 500 ₸ = 16 900 ₸,
 *   B = 4 × (6 × 1 л) × 3 900 ₸ + явно бесплатная доставка = 15 600 ₸, перепокупка 4 л в обоих;
 * - an unknown delivery stays `needs_clarification`, it is never 0 or «бесплатно»;
 * - a request contains only one supplier's lines; statuses after `prepared` are the user's marks.
 *
 * KNOWN LIMITS of the fixture (to align when the real calculation lands):
 * - the calculation snapshot is static: it is NOT recomputed from the live demo cart;
 * - in the snapshot supplier C also offers «Сироп ванильный» (the catalog mock has no such offer):
 *   it keeps all three cart positions covered while the T-06 pair stays exact.
 */
import type { MoneyValue, QuantityUnit } from '~/utils/format'
import { isKnownAmount } from '~/utils/format'
import {
  buildRequestText,
  summarizeParts,
  type ComparisonOption,
  type DeliveryCost,
  type HistoryEntry,
  type InfeasibleReason,
  type KnownTotal,
  type PurchaseLine,
  type SupplierChannels,
  type SupplierPart,
  type UnconfirmedCondition,
} from '~/utils/purchase-view'
import type { RequestStatus } from '~/utils/status'
import type { DemoCartItem, useDemoCart } from './cart'
import { demoBranches, type DemoBranch } from './session'
import { supplierById } from './catalog'

export const DEMO_USER = 'Айгерим Демо'
export const DEMO_CAFE_NAME = 'Кофейня «Пример»'
/** «Today» of the mockups: demo dates are fixed so the screens do not drift. */
export const DEMO_TODAY = '2026-11-03'
export const DEMO_PURCHASE_ID = 'p-demo-1'

const kzt = (amount: number): MoneyValue => ({ amount: String(amount), currency: 'KZT' })

/* ---------------------------------------------------------------- needs (what the cafe asked for) */

/** One position of the need, as it was at calculation / purchase time. */
export type DemoNeed = {
  id: string
  /** `null` for a custom position that is not in the catalog (C-03). */
  productId: string | null
  name: string
  quantity: number
  unit: QuantityUnit
  requiredBrand?: string | null
  custom?: boolean
}

const NEED_MILK: DemoNeed = { id: 'it-milk', productId: 'milk', name: 'Молоко 3,2%', quantity: 20, unit: 'l', requiredBrand: 'Daily' }
const NEED_SYRUP: DemoNeed = { id: 'it-syrup', productId: 'syrup', name: 'Сироп ванильный', quantity: 2, unit: 'l' }
const NEED_CUPS: DemoNeed = { id: 'it-cups', productId: 'cups', name: 'Стаканы бумажные', quantity: 500, unit: 'pcs' }
const NEED_CUSTOM: DemoNeed = { id: 'it-custom-container', productId: null, name: 'Контейнер для салатов 500 мл', quantity: 50, unit: 'pcs', custom: true }

/* ---------------------------------------------------------------- lines and parts */

const line = (
  id: string,
  product: string,
  unit: QuantityUnit,
  packLabel: string,
  packSize: number,
  packs: number,
  packPrice: number | null,
  needed: number,
): PurchaseLine => ({ id, product, unit, packLabel, packSize, packs, packPrice: packPrice === null ? null : kzt(packPrice), needed })

const supplierName = (supplierId: string): string => supplierById(supplierId)?.name ?? supplierId

const part = (supplierId: string, lines: PurchaseLine[], delivery: DeliveryCost, unconfirmed?: UnconfirmedCondition[]): SupplierPart => ({
  supplierId,
  supplierName: supplierName(supplierId),
  lines,
  delivery,
  ...(unconfirmed ? { unconfirmed } : {}),
})

/** Contacts of the supplier profile → channels. A missing channel is simply absent. */
export const channelsOf = (supplierId: string): SupplierChannels => {
  const contacts = supplierById(supplierId)?.contacts ?? []
  const pick = (channel: 'whatsapp' | 'phone' | 'email') => contacts.find(contact => contact.channel === channel)?.value ?? null
  return { whatsapp: pick('whatsapp'), phone: pick('phone'), email: pick('email') }
}

// T-06 milk lines: the exact numbers of the synthetic QA example.
const milkA = () => line('l-milk-a', 'Молоко 3,2%', 'l', '12 × 1 л', 12, 2, 7200, 20)
const milkB = () => line('l-milk-b', 'Молоко 3,2%', 'l', '6 × 1 л', 6, 4, 3900, 20)
// The rest of the cart is bought from C in both variants, so the difference between them stays the milk.
const syrupC = () => line('l-syrup-c', 'Сироп ванильный', 'l', '1 л', 1, 2, 4300, 2)
const cupsC = () => line('l-cups-c', 'Стаканы бумажные', 'pcs', '50 шт', 50, 10, 2385, 500)

const FREE: DeliveryCost = { status: 'free_confirmed' }
const UNKNOWN_DELIVERY: DeliveryCost = { status: 'needs_clarification' }

/* ---------------------------------------------------------------- calculation (C-07, C-08, T-02, T-06) */

export type CalcOutcome = 'complete' | 'partial' | 'none'
export const CALC_OUTCOMES: CalcOutcome[] = ['complete', 'partial', 'none']

/** What the user may change after `no_feasible_option`; the page turns it into a button (never automatic). */
export type CalcSuggestion = {
  code: 'ALLOW_OVERBUY' | 'ALLOW_ANALOGS' | 'RAISE_MAX_SUPPLIERS' | 'CHANGE_DATE' | 'CHANGE_SUPPLIERS'
  /** Cart item the suggestion is about (ALLOW_OVERBUY / ALLOW_ANALOGS). */
  itemId?: string
}

export type DemoCalculation = {
  outcome: CalcOutcome
  /** ISO time of the calculation. */
  calculatedAt: string
  /** Positions the calculation was made for. */
  needs: DemoNeed[]
  /** Positions without any suitable offer (C-03); they are NOT part of any total. */
  uncovered: DemoNeed[]
  variants: ComparisonOption[]
  reasons: InfeasibleReason[]
  suggestions: CalcSuggestion[]
}

export const demoCalculation = (outcome: CalcOutcome): DemoCalculation => {
  const calculatedAt = '2026-11-03T08:45:00Z'
  if (outcome === 'none') {
    // T-06, change 2: overbuy is forbidden, so exactly 20 л cannot be assembled from 12 л and 6 л packs.
    return {
      outcome,
      calculatedAt,
      needs: [NEED_MILK],
      uncovered: [],
      variants: [],
      reasons: [
        {
          id: 'overbuy-packs',
          text: 'Перепокупка запрещена, а молоко продаётся упаковками 12 × 1 л (A, C) и 6 × 1 л (B): ровно 20 л из них не набрать.',
          constraint: { key: 'overbuy', label: 'лишний объём' },
        },
        {
          id: 'overbuy-nearest',
          text: 'Ближайший объём, который можно купить, — 24 л. Это на 4 л больше потребности, а лишний объём вы не разрешали.',
          constraint: { key: 'overbuy', label: 'лишний объём' },
        },
      ],
      suggestions: [{ code: 'ALLOW_OVERBUY', itemId: NEED_MILK.id }],
    }
  }
  if (outcome === 'partial') {
    // T-02: B's delivery is unknown → its total is not confirmed; one custom position has no offer.
    return {
      outcome,
      calculatedAt,
      needs: [NEED_MILK, NEED_SYRUP, NEED_CUPS, NEED_CUSTOM],
      uncovered: [NEED_CUSTOM],
      variants: [
        {
          id: 'v1', name: '1', strategy: 'selected_suppliers_only', completeness: 'partial',
          parts: [
            part('sup-a', [milkA()], { status: 'known', amount: kzt(2500) }),
            part('sup-c', [syrupC(), cupsC()], FREE, ['delivery_date']),
          ],
        },
        {
          id: 'v2', name: '2', strategy: 'lowest_confirmed_cost', completeness: 'partial',
          parts: [
            part('sup-b', [milkB()], UNKNOWN_DELIVERY),
            part('sup-c', [syrupC(), cupsC()], FREE),
          ],
        },
      ],
      reasons: [],
      suggestions: [],
    }
  }
  return {
    outcome,
    calculatedAt,
    needs: [NEED_MILK, NEED_SYRUP, NEED_CUPS],
    uncovered: [],
    variants: [
      {
        // The user's own suppliers only (A and C are «Мои поставщики»).
        id: 'v1', name: '1', strategy: 'selected_suppliers_only', completeness: 'complete',
        parts: [
          part('sup-a', [milkA()], { status: 'known', amount: kzt(2500) }),
          part('sup-c', [syrupC(), cupsC()], FREE),
        ],
      },
      {
        // Lowest confirmed total: B's delivery is explicitly free (T-06), so it beats A on the full total.
        id: 'v2', name: '2', strategy: 'lowest_confirmed_cost', completeness: 'complete',
        parts: [
          part('sup-b', [milkB()], FREE),
          part('sup-c', [syrupC(), cupsC()], FREE),
        ],
      },
    ],
    reasons: [],
    suggestions: [],
  }
}

export const variantSupplierNames = (option: ComparisonOption): string[] => option.parts.map(item => item.supplierName)

/* ---------------------------------------------------------------- purchases (C-10, C-11, C-12) */

export type MarkType = 'sent' | 'confirmed' | 'changed' | 'declined'

/** docs/api/04-procurement.md → «Допустимые переходы». */
export const ALLOWED_MARKS: Record<RequestStatus, MarkType[]> = {
  prepared: ['sent'],
  awaiting_confirmation: ['confirmed', 'changed', 'declined'],
  changed_by_user: ['confirmed', 'changed', 'declined'],
  confirmed_by_user: ['changed', 'declined'],
  declined_by_user: [],
}

const STATUS_AFTER_MARK: Record<MarkType, RequestStatus> = {
  sent: 'awaiting_confirmation',
  confirmed: 'confirmed_by_user',
  changed: 'changed_by_user',
  declined: 'declined_by_user',
}

export const REQUEST_STATUS_ORDER: RequestStatus[] = ['prepared', 'awaiting_confirmation', 'confirmed_by_user', 'changed_by_user', 'declined_by_user']

/** Terms of a request that can change after the supplier answered (T-04). */
export type TermsView = {
  delivery?: DeliveryCost
  /** ISO date; `null` = date is no longer confirmed. */
  deliveryDate?: string | null
  /** New price of ONE pack per line; `null` = unknown (never 0). */
  prices?: { lineId: string, product: string, packPrice: MoneyValue | null }[]
}

export type SubOrderEventType = 'created' | 'text_edited' | 'marked_sent' | 'marked_confirmed' | 'marked_changed' | 'marked_declined'

export type SubOrderEvent = {
  id: string
  type: SubOrderEventType
  at: string
  by: string
  comment: string | null
  previousTerms?: TermsView | null
  newTerms?: TermsView | null
}

export type DemoSubOrder = {
  id: string
  supplierId: string
  /** The part at the moment of calculation: this snapshot is never rewritten by a new price list. */
  part: SupplierPart
  channels: SupplierChannels
  status: RequestStatus
  requestText: string
  generatedText: string
  requestTextEdited: boolean
  /** Unknown conditions moved into the questions of the request (T-02). */
  openQuestions: string[]
  minimumOrder: { amount: MoneyValue | null, met: 'yes' | 'no' | 'unknown' }
  /** A «changed» mark exists: the terms differ from the calculation. */
  termsChanged: boolean
  events: SubOrderEvent[]
  version: number
}

export type DemoPurchase = {
  id: string
  cartId: string
  title: string
  branch: { id: string, name: string, address: string }
  desiredDeliveryDate: string | null
  createdAt: string
  createdBy: string
  calculatedAt: string
  variant: { name: string, strategy?: ComparisonOption['strategy'], preliminary: boolean }
  needs: DemoNeed[]
  subOrders: DemoSubOrder[]
}

/* -- derived values -- */

export const statusCounts = (purchase: DemoPurchase): Record<RequestStatus, number> => {
  const counts: Record<RequestStatus, number> = { prepared: 0, awaiting_confirmation: 0, confirmed_by_user: 0, changed_by_user: 0, declined_by_user: 0 }
  purchase.subOrders.forEach((sub) => {
    counts[sub.status] += 1
  })
  return counts
}

/** At least one supplier changed the terms: the calculation is outdated (C-11, T-04). */
export const needsRecalculation = (purchase: DemoPurchase): boolean => purchase.subOrders.some(sub => sub.termsChanged)

/** Known totals of the purchase at calculation time. */
export const purchaseTotals = (purchase: DemoPurchase) => summarizeParts(purchase.subOrders.map(sub => sub.part))

export const subOrderTotals = (sub: DemoSubOrder) => summarizeParts([sub.part])

/** The calculation terms with every `changed` mark applied (what the user reported later). */
export const currentPart = (sub: DemoSubOrder): SupplierPart => {
  let delivery = sub.part.delivery
  const prices = new Map<string, MoneyValue | null>()
  sub.events.forEach((event) => {
    if (event.type !== 'marked_changed' || !event.newTerms) {
      return
    }
    if (event.newTerms.delivery) {
      delivery = event.newTerms.delivery
    }
    event.newTerms.prices?.forEach(price => prices.set(price.lineId, price.packPrice))
  })
  return {
    ...sub.part,
    delivery,
    lines: sub.part.lines.map(item => (prices.has(item.id) ? { ...item, packPrice: prices.get(item.id) ?? null } : item)),
  }
}

export const currentDeliveryDate = (purchase: DemoPurchase, sub: DemoSubOrder): string | null => {
  let date = purchase.desiredDeliveryDate
  sub.events.forEach((event) => {
    if (event.type === 'marked_changed' && event.newTerms && 'deliveryDate' in event.newTerms) {
      date = event.newTerms.deliveryDate ?? null
    }
  })
  return date
}

const openQuestionsFor = (item: SupplierPart): string[] => {
  const questions: string[] = []
  if (item.delivery.status === 'needs_clarification') {
    questions.push('Стоимость доставки не уточнена')
  }
  item.lines.filter(entry => entry.packPrice === null).forEach(entry => questions.push(`Цена за упаковку не указана: ${entry.product}`))
  const conditions = item.unconfirmed ?? []
  if (conditions.includes('availability')) {
    questions.push('Наличие не подтверждено')
  }
  if (conditions.includes('minimum_order')) {
    questions.push('Минимальная сумма заказа не подтверждена')
  }
  if (conditions.includes('delivery_date')) {
    questions.push('Доставка к желаемой дате не подтверждена')
  }
  return questions
}

const minimumOrderFor = (item: SupplierPart): DemoSubOrder['minimumOrder'] => {
  const amount = supplierById(item.supplierId)?.minOrder ?? null
  const goods = summarizeParts([item]).goods
  if (!isKnownAmount(amount) || !goods) {
    return { amount: amount ?? null, met: 'unknown' }
  }
  return { amount, met: Number(goods.amount) >= Number(amount.amount) ? 'yes' : 'no' }
}

/* -- builders -- */

export type PurchaseBuildContext = {
  id: string
  cartId: string
  title: string
  branch: DemoBranch
  desiredDeliveryDate: string | null
  createdAt: string
  calculatedAt: string
  by: string
  needs: DemoNeed[]
  variant: { name: string, strategy?: ComparisonOption['strategy'], preliminary: boolean }
}

const subOrderFrom = (item: SupplierPart, ctx: PurchaseBuildContext): DemoSubOrder => {
  const text = buildRequestText(item, {
    cafeName: DEMO_CAFE_NAME,
    deliveryAddress: ctx.branch.address,
    desiredDate: ctx.desiredDeliveryDate ? `${ctx.desiredDeliveryDate}T12:00:00` : undefined,
  })
  return {
    id: `so-${ctx.id}-${item.supplierId.replace('sup-', '')}`,
    supplierId: item.supplierId,
    part: item,
    channels: channelsOf(item.supplierId),
    status: 'prepared',
    requestText: text,
    generatedText: text,
    requestTextEdited: false,
    openQuestions: openQuestionsFor(item),
    minimumOrder: minimumOrderFor(item),
    termsChanged: false,
    events: [{ id: `ev-${ctx.id}-${item.supplierId}-0`, type: 'created', at: ctx.createdAt, by: ctx.by, comment: null }],
    version: 1,
  }
}

/** Checkout: a chosen variant → a purchase with a SEPARATE request for every supplier. Nothing is sent. */
export const buildPurchase = (option: ComparisonOption, ctx: PurchaseBuildContext): DemoPurchase => ({
  id: ctx.id,
  cartId: ctx.cartId,
  title: ctx.title,
  branch: { id: ctx.branch.id, name: ctx.branch.name, address: ctx.branch.address },
  desiredDeliveryDate: ctx.desiredDeliveryDate,
  createdAt: ctx.createdAt,
  createdBy: ctx.by,
  calculatedAt: ctx.calculatedAt,
  variant: ctx.variant,
  needs: ctx.needs,
  subOrders: option.parts.map(item => subOrderFrom(item, ctx)),
})

/* -- seeds -- */

const branchById = (id: string): DemoBranch => demoBranches.find(branch => branch.id === id) ?? demoBranches[0]!

let seedEventCounter = 0
const seedMark = (sub: DemoSubOrder, type: MarkType, at: string, extra: { comment?: string, previousTerms?: TermsView, newTerms?: TermsView } = {}): void => {
  seedEventCounter += 1
  sub.events.push({
    id: `ev-seed-${seedEventCounter}`,
    type: `marked_${type}` as SubOrderEventType,
    at,
    by: DEMO_USER,
    comment: extra.comment ?? null,
    previousTerms: extra.previousTerms ?? null,
    newTerms: extra.newTerms ?? null,
  })
  sub.status = STATUS_AFTER_MARK[type]
  if (type === 'changed') {
    sub.termsChanged = true
  }
  sub.version += 1
}

const seedPurchases = (): DemoPurchase[] => {
  const calc = demoCalculation('complete')
  const v2 = calc.variants[1]!

  // p-demo-1: the purchase created from this cart (variant 2). Nothing marked yet.
  const first = buildPurchase(v2, {
    id: DEMO_PURCHASE_ID,
    cartId: 'cart-next-shift',
    title: 'Закупка на следующую смену',
    branch: branchById('br-abay'),
    desiredDeliveryDate: '2026-11-05',
    createdAt: '2026-11-03T09:10:00Z',
    calculatedAt: calc.calculatedAt,
    by: DEMO_USER,
    needs: calc.needs,
    variant: { name: v2.name, strategy: v2.strategy, preliminary: false },
  })

  // p-demo-2: A confirmed (by the user's mark), B waits; B's delivery was never clarified → total not confirmed.
  const secondParts = [
    part('sup-a', [line('l2-milk', 'Молоко 3,2%', 'l', '12 × 1 л', 12, 2, 7200, 20), line('l2-coffee', 'Кофе в зёрнах', 'kg', '1 кг', 1, 2, 8900, 2)], { status: 'known', amount: kzt(2500) }),
    part('sup-b', [line('l2-pastry', 'Круассан сливочный', 'pcs', '6 шт', 6, 2, 2520, 12), line('l2-cream', 'Сливки 10%', 'l', '6 × 1 л', 6, 1, 7632, 6)], UNKNOWN_DELIVERY),
  ]
  const second = buildPurchase({ id: 'v1', name: '1', strategy: 'lowest_confirmed_cost', completeness: 'partial', parts: secondParts }, {
    id: 'p-demo-2',
    cartId: 'cart-weekly',
    title: 'Закупка на неделю',
    branch: branchById('br-abay'),
    desiredDeliveryDate: '2026-10-30',
    createdAt: '2026-10-28T12:00:00Z',
    calculatedAt: '2026-10-28T11:50:00Z',
    by: DEMO_USER,
    needs: [
      { id: 'n2-milk', productId: 'milk', name: 'Молоко 3,2%', quantity: 20, unit: 'l', requiredBrand: 'Daily' },
      { id: 'n2-coffee', productId: 'coffee', name: 'Кофе в зёрнах', quantity: 2, unit: 'kg' },
      { id: 'n2-pastry', productId: 'pastry', name: 'Круассан сливочный', quantity: 12, unit: 'pcs' },
      { id: 'n2-cream', productId: 'cream', name: 'Сливки 10%', quantity: 6, unit: 'l' },
    ],
    variant: { name: '1', strategy: 'lowest_confirmed_cost', preliminary: true },
  })
  seedMark(second.subOrders[0]!, 'sent', '2026-10-28T12:20:00Z')
  seedMark(second.subOrders[0]!, 'confirmed', '2026-10-28T15:05:00Z', { comment: 'Подтвердили по телефону, привезут 30 октября.' })
  seedMark(second.subOrders[1]!, 'sent', '2026-10-28T12:25:00Z')

  // p-demo-3: C reported a new delivery price → old terms kept, the purchase needs recalculation (T-04).
  const thirdParts = [
    part('sup-c', [
      line('l3-cups', 'Стаканы бумажные', 'pcs', '50 шт', 50, 10, 2385, 500),
      line('l3-lids', 'Крышки для стаканов', 'pcs', '100 шт', 100, 2, 2120, 200),
      line('l3-cleaner', 'Средство для посуды', 'l', '5 л', 5, 1, 3200, 5),
    ], FREE),
  ]
  const third = buildPurchase({ id: 'v1', name: '1', strategy: 'lowest_confirmed_cost', completeness: 'complete', parts: thirdParts }, {
    id: 'p-demo-3',
    cartId: 'cart-packaging',
    title: 'Упаковка и чистота',
    branch: branchById('br-dostyk'),
    desiredDeliveryDate: '2026-10-23',
    createdAt: '2026-10-21T12:00:00Z',
    calculatedAt: '2026-10-21T11:40:00Z',
    by: DEMO_USER,
    needs: [
      { id: 'n3-cups', productId: 'cups', name: 'Стаканы бумажные', quantity: 500, unit: 'pcs' },
      { id: 'n3-lids', productId: 'lids', name: 'Крышки для стаканов', quantity: 200, unit: 'pcs' },
      { id: 'n3-cleaner', productId: 'cleaner', name: 'Средство для посуды', quantity: 5, unit: 'l' },
    ],
    variant: { name: '1', strategy: 'lowest_confirmed_cost', preliminary: false },
  })
  seedMark(third.subOrders[0]!, 'sent', '2026-10-21T12:30:00Z')
  seedMark(third.subOrders[0]!, 'changed', '2026-10-21T16:10:00Z', {
    comment: 'Доставка теперь платная, по телефону назвали 1 500 ₸.',
    previousTerms: { delivery: FREE },
    newTerms: { delivery: { status: 'known', amount: kzt(1500) } },
  })

  // p-demo-4: A confirmed, C declined — one answer does not decide the whole purchase.
  const fourthParts = [
    part('sup-a', [line('l4-coffee', 'Кофе в зёрнах', 'kg', '1 кг', 1, 2, 8900, 2), line('l4-sugar', 'Сахар белый', 'kg', '10 × 1 кг', 10, 1, 4800, 5)], { status: 'known', amount: kzt(2500) }),
    part('sup-c', [line('l4-milk', 'Молоко 3,2%', 'l', '12 × 1 л', 12, 2, 7560, 20)], FREE),
  ]
  const fourth = buildPurchase({ id: 'v1', name: '1', strategy: 'lowest_confirmed_cost', completeness: 'complete', parts: fourthParts }, {
    id: 'p-demo-4',
    cartId: 'cart-coffee',
    title: 'Молочка и кофе',
    branch: branchById('br-dostyk'),
    desiredDeliveryDate: '2026-10-16',
    createdAt: '2026-10-14T12:00:00Z',
    calculatedAt: '2026-10-14T11:30:00Z',
    by: DEMO_USER,
    needs: [
      { id: 'n4-coffee', productId: 'coffee', name: 'Кофе в зёрнах', quantity: 2, unit: 'kg' },
      { id: 'n4-sugar', productId: 'sugar', name: 'Сахар белый', quantity: 5, unit: 'kg' },
      { id: 'n4-milk', productId: 'milk', name: 'Молоко 3,2%', quantity: 20, unit: 'l', requiredBrand: 'Daily' },
    ],
    variant: { name: '1', strategy: 'lowest_confirmed_cost', preliminary: false },
  })
  seedMark(fourth.subOrders[0]!, 'sent', '2026-10-14T12:30:00Z')
  seedMark(fourth.subOrders[0]!, 'confirmed', '2026-10-14T14:00:00Z')
  seedMark(fourth.subOrders[1]!, 'sent', '2026-10-14T12:35:00Z')
  seedMark(fourth.subOrders[1]!, 'declined', '2026-10-14T13:20:00Z', { comment: 'Нет молока этого бренда на эту неделю.' })

  return [first, second, third, fourth]
}

/* ---------------------------------------------------------------- state */

export type MarkInput = {
  type: MarkType
  comment?: string
  by?: string
  newTerms?: TermsView
}

/** Who and what changed, for the UI (the mock cannot talk to a server). */
export type MarkResult = { ok: true } | { ok: false, reason: 'not_found' | 'invalid_transition' }

export const usePurchases = () => {
  const purchases = useState<DemoPurchase[]>('demo-purchases', seedPurchases)

  const byId = (id: string): DemoPurchase | undefined => purchases.value.find(purchase => purchase.id === id)
  const subOrderOf = (purchaseId: string, subId: string): DemoSubOrder | undefined =>
    byId(purchaseId)?.subOrders.find(sub => sub.id === subId)

  let eventCounter = 0
  const nextEventId = (): string => {
    eventCounter += 1
    return `ev-${Date.now()}-${eventCounter}`
  }

  /** Terms before the change, restricted to what the new terms touch (T-04: the old terms stay visible). */
  const previousTermsFor = (sub: DemoSubOrder, purchase: DemoPurchase, newTerms: TermsView): TermsView => {
    const now = currentPart(sub)
    const previous: TermsView = {}
    if (newTerms.delivery) {
      previous.delivery = now.delivery
    }
    if ('deliveryDate' in newTerms) {
      previous.deliveryDate = currentDeliveryDate(purchase, sub)
    }
    if (newTerms.prices) {
      previous.prices = newTerms.prices.map((price) => {
        const original = now.lines.find(item => item.id === price.lineId)
        return { lineId: price.lineId, product: price.product, packPrice: original?.packPrice ?? null }
      })
    }
    return previous
  }

  /** A mark is the USER's action (C-11); only transitions from the contract table are accepted. */
  const mark = (purchaseId: string, subId: string, input: MarkInput): MarkResult => {
    const purchase = byId(purchaseId)
    const sub = purchase?.subOrders.find(item => item.id === subId)
    if (!purchase || !sub) {
      return { ok: false, reason: 'not_found' }
    }
    if (!ALLOWED_MARKS[sub.status].includes(input.type)) {
      return { ok: false, reason: 'invalid_transition' }
    }
    sub.events.push({
      id: nextEventId(),
      type: `marked_${input.type}` as SubOrderEventType,
      at: new Date().toISOString(),
      by: input.by ?? DEMO_USER,
      comment: input.comment?.trim() ? input.comment.trim() : null,
      previousTerms: input.type === 'changed' && input.newTerms ? previousTermsFor(sub, purchase, input.newTerms) : null,
      newTerms: input.type === 'changed' ? input.newTerms ?? null : null,
    })
    sub.status = STATUS_AFTER_MARK[input.type]
    if (input.type === 'changed') {
      sub.termsChanged = true
    }
    sub.version += 1
    return { ok: true }
  }

  const setRequestText = (purchaseId: string, subId: string, text: string, by: string = DEMO_USER): void => {
    const sub = subOrderOf(purchaseId, subId)
    if (!sub || sub.requestText === text) {
      return
    }
    sub.requestText = text
    sub.requestTextEdited = text !== sub.generatedText
    sub.version += 1
    sub.events.push({ id: nextEventId(), type: 'text_edited', at: new Date().toISOString(), by, comment: null })
  }

  const resetRequestText = (purchaseId: string, subId: string): void => {
    const sub = subOrderOf(purchaseId, subId)
    if (!sub) {
      return
    }
    sub.requestText = sub.generatedText
    sub.requestTextEdited = false
    sub.version += 1
  }

  /** Checkout (F-REQ-01): replaces the demo purchase `p-demo-1` with the one built from the chosen variant. */
  const checkout = (option: ComparisonOption, calculation: DemoCalculation, ctx: { title: string, branch: DemoBranch, desiredDeliveryDate: string | null, by: string }): DemoPurchase => {
    const purchase = buildPurchase(option, {
      id: DEMO_PURCHASE_ID,
      cartId: 'cart-next-shift',
      title: ctx.title,
      branch: ctx.branch,
      desiredDeliveryDate: ctx.desiredDeliveryDate,
      createdAt: new Date().toISOString(),
      calculatedAt: calculation.calculatedAt,
      by: ctx.by,
      needs: calculation.needs,
      variant: { name: option.name, strategy: option.strategy, preliminary: option.completeness === 'partial' || !summarizeParts(option.parts).total.confirmed },
    })
    purchases.value = [purchase, ...purchases.value.filter(item => item.id !== DEMO_PURCHASE_ID)]
    return purchase
  }

  const reset = (): void => {
    purchases.value = seedPurchases()
  }

  return { purchases, byId, subOrderOf, mark, setRequestText, resetRequestText, checkout, reset }
}

/* ---------------------------------------------------------------- view-model mapping */

/** A purchase as a row of the history list (OHistoryItem). */
export const toHistoryEntry = (purchase: DemoPurchase): HistoryEntry => {
  const totals = purchaseTotals(purchase)
  const total: KnownTotal = totals.total
  return {
    id: purchase.id,
    title: purchase.title,
    date: purchase.createdAt,
    status: needsRecalculation(purchase) ? 'recalculation_required' : 'calculated',
    summary: purchase.needs.map(need => need.name).join(', '),
    requests: purchase.subOrders.map(sub => ({ supplierName: sub.part.supplierName, status: sub.status })),
    total,
    calculatedAt: purchase.calculatedAt,
  }
}

/** Needs → items of a NEW draft. Old prices, confirmations and the delivery date are not carried over (C-04, T-03). */
export const needsToCartItems = (needs: DemoNeed[]): DemoCartItem[] =>
  needs.map((need, index) => ({
    id: need.productId ? `it-${need.productId}` : `it-custom-${index}`,
    productId: need.productId,
    name: need.name,
    quantity: need.quantity,
    unit: need.unit,
    requiredBrand: need.requiredBrand ?? null,
    allowAnalogs: false,
    allowOverbuy: false,
    note: null,
  }))

/**
 * «Повторить закупку» / «Пересчитать» (C-04, F-HIS-03, F-REQ-06): turns the need of a purchase into a NEW
 * draft. Old prices, availability, confirmations and the delivery date are NOT carried over (T-03).
 * MOCKUP: there is only one demo draft, so it is replaced; the real API creates a second cart.
 */
export const startDraftFromPurchase = (cartApi: ReturnType<typeof useDemoCart>, purchase: DemoPurchase, title: string): void => {
  const { cart } = cartApi
  cart.value = {
    ...cart.value,
    title,
    status: 'draft',
    items: needsToCartItems(purchase.needs),
    constraints: { deliveryDate: null, supplierMode: 'any', selectedSupplierIds: [], maxSuppliers: null },
    updatedAt: new Date().toISOString(),
  }
}
