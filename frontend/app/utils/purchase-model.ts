/**
 * Pure helpers of the purchase screens on the real API (F-04): which marks the transitions table allows,
 * channel links built from `contacts`, the terms a supplier changed, and the mapping of API objects to the
 * display helpers of `purchase-view.ts`.
 *
 * Invariants (AGENTS.md, C-10, C-11): opening a link never sets a mark; a status is the user's own mark;
 * an unknown price or delivery stays `null`/`needs_clarification` and is never shown as 0.
 */
import type { LinePrice, MarkType, Purchase, SubOrderStatus, SubOrder, SubOrderEvent, SubOrderLine, SubOrderLineLegacy, SubOrderLineV2, TermsChange } from './api-types-purchases'
import type { Address } from './api-types'
import type { Availability, Contact } from './api-types-catalog'
import type { MinimumOrderRule, ProcDeliveryCost, Money } from './api-types-procurement'
import type { MoneyValue, QuantityUnit } from './format'
import { toMoneyValue } from './cart-view'
import { quantityToApi, quantityWithUnit } from './quantity'
import type { DeliveryCost, PurchaseLine, SupplierPart } from './purchase-view'
import type { RequestStatus as ViewStatus } from './status'
import { productDisplayName } from './product-name'

// ---------------------------------------------------------------------------------------------
// Statuses and the transitions table (docs/api/04-procurement.md → «Допустимые переходы»)
// ---------------------------------------------------------------------------------------------

export const REQUEST_STATUS_ORDER: SubOrderStatus[] = ['PREPARED', 'AWAITING_CONFIRMATION', 'CONFIRMED_BY_USER', 'CHANGED_BY_USER', 'DECLINED_BY_USER']

/** The only marks a user may set from a status; anything else is `409 INVALID_TRANSITION`. */
export const ALLOWED_MARKS: Record<SubOrderStatus, MarkType[]> = {
  PREPARED: ['SENT'],
  AWAITING_CONFIRMATION: ['CONFIRMED', 'CHANGED', 'DECLINED'],
  CHANGED_BY_USER: ['CONFIRMED', 'CHANGED', 'DECLINED'],
  CONFIRMED_BY_USER: ['CHANGED', 'DECLINED'],
  DECLINED_BY_USER: [],
}

export const allowedMarks = (status: SubOrderStatus): MarkType[] => ALLOWED_MARKS[status] ?? []

/** The status vocabulary of the UI kit is lowercase. */
export const toViewStatus = (status: SubOrderStatus): ViewStatus => status.toLowerCase() as ViewStatus

export const markKey = (type: MarkType): 'sent' | 'confirmed' | 'changed' | 'declined' => type.toLowerCase() as 'sent'

/** How many suppliers the user marked as confirmed, out of all requests. One supplier never means the whole purchase. */
export const confirmedOf = (counts: Record<SubOrderStatus, number>): { confirmed: number, total: number } => ({
  confirmed: counts.CONFIRMED_BY_USER ?? 0,
  total: REQUEST_STATUS_ORDER.reduce((sum, status) => sum + (counts[status] ?? 0), 0),
})

// ---------------------------------------------------------------------------------------------
// Channel links (C-10): built here from `contacts`, opening one never calls `marks`
// ---------------------------------------------------------------------------------------------

export type ChannelKind = 'whatsapp' | 'phone' | 'email' | 'telegram'
export type ChannelLink = { kind: ChannelKind, href: string, label: string | null }

// Shortest international numbers have 7 digits; anything shorter cannot be dialled.
const MIN_PHONE_DIGITS = 7
const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+$/
const TELEGRAM_USER = /^[A-Za-z0-9_]{4,32}$/

const digitsOf = (value: string): string => value.replace(/\D/g, '')

/** `@user`, `user`, `t.me/user` or `https://t.me/user` → `user`; anything else → `null`. */
export const telegramUser = (value: string): string | null => {
  const trimmed = value.trim().replace(/^(?:https?:\/\/)?(?:www\.)?(?:t\.me|telegram\.me)\//i, '').replace(/^@/, '')
  const user = trimmed.split(/[/?#]/)[0] ?? ''
  return TELEGRAM_USER.test(user) ? user : null
}

/**
 * Links for the channels really present in the contacts. A missing or malformed channel gives no link and is
 * never invented; a WhatsApp number is reduced to digits and the text is URL-encoded.
 */
export const contactLinks = (contacts: readonly Contact[], text: string, subject: string): ChannelLink[] => {
  const links: ChannelLink[] = []
  const seen = new Set<string>()
  const push = (link: ChannelLink): void => {
    if (!seen.has(link.href)) {
      seen.add(link.href)
      links.push(link)
    }
  }
  // Preferred contacts first, so the main channel is the first button.
  const ordered = [...contacts].sort((a, b) => Number(b.preferred) - Number(a.preferred))
  ordered.forEach((contact) => {
    if (contact.kind === 'WHATSAPP') {
      const digits = digitsOf(contact.value)
      if (digits.length >= MIN_PHONE_DIGITS) {
        push({ kind: 'whatsapp', href: `https://wa.me/${digits}?text=${encodeURIComponent(text)}`, label: contact.label })
      }
    }
    else if (contact.kind === 'PHONE') {
      const phone = contact.value.trim()
      const digits = digitsOf(phone)
      if (digits.length >= MIN_PHONE_DIGITS) {
        push({ kind: 'phone', href: `tel:${phone.startsWith('+') ? '+' : ''}${digits}`, label: contact.label })
      }
    }
    else if (contact.kind === 'EMAIL') {
      const email = contact.value.trim()
      if (EMAIL_PATTERN.test(email)) {
        push({ kind: 'email', href: `mailto:${email}?subject=${encodeURIComponent(subject)}&body=${encodeURIComponent(text)}`, label: contact.label })
      }
    }
    else if (contact.kind === 'TELEGRAM') {
      const user = telegramUser(contact.value)
      if (user) {
        push({ kind: 'telegram', href: `https://t.me/${user}`, label: contact.label })
      }
    }
  })
  return links
}

// ---------------------------------------------------------------------------------------------
// API objects → display helpers of purchase-view.ts
// ---------------------------------------------------------------------------------------------

export const toDeliveryCost = (delivery: ProcDeliveryCost): DeliveryCost => {
  if (delivery.kind === 'KNOWN') {
    return { status: 'known', amount: toMoneyValue(delivery.cost)! }
  }
  if (delivery.kind === 'PICKUP') {
    return { status: 'pickup' }
  }
  return delivery.kind === 'FREE' ? { status: 'free_confirmed' } : { status: 'needs_clarification' }
}

const toQuantityUnit = (unit: string): QuantityUnit => unit.toLowerCase() as QuantityUnit

/** `legacy: true` per the contract; a line without a sale unit can only be the old shape, so it is read as legacy too. */
export const isLegacyLine = (line: SubOrderLine): line is SubOrderLineLegacy => ('legacy' in line && line.legacy === true) || !('saleUnit' in line)

const packLabelOf = (line: SubOrderLineLegacy): string =>
  line.pack.label ?? `${line.pack.innerCount > 1 ? `${line.pack.innerCount} × ` : ''}${Number(line.pack.content.value)} ${toQuantityUnit(line.pack.content.unit)}`

/** Price of ONE pack: as stated, or derived from the line total when the price is per kg/l. */
const packPriceOf = (line: SubOrderLineLegacy): MoneyValue | null => {
  if (!line.price.amount) {
    return null
  }
  if (line.price.per === 'PACK') {
    return toMoneyValue(line.price.amount)
  }
  return line.lineTotal && line.packs > 0
    ? { amount: (Number(line.lineTotal.amount) / line.packs).toFixed(2), currency: line.lineTotal.currency }
    : null
}

const toLegacyLine = (line: SubOrderLineLegacy): PurchaseLine => ({
  id: line.id,
  product: line.name,
  packLabel: packLabelOf(line),
  packSize: line.packs > 0 ? Number(line.purchasedQuantity.value) / line.packs : 0,
  unit: toQuantityUnit(line.neededQuantity.unit),
  packs: line.packs,
  packPrice: packPriceOf(line),
  needed: Number(line.neededQuantity.value),
  legacy: true,
})

/** D-33: the quantity is already in sale units, so «bought» equals «needed» and there is no overbuy. */
const toSaleLine = (line: SubOrderLineV2): PurchaseLine => {
  const quantity = Number(line.quantity)
  return {
    id: line.id,
    product: line.name,
    brand: line.brand,
    packLabel: line.saleUnit.label,
    packSize: 1,
    unit: 'pcs',
    packs: quantity,
    packPrice: toMoneyValue(line.unitPrice),
    needed: quantity,
    display: quantityWithUnit(line.quantity, line.saleUnit),
    saleUnit: line.saleUnit,
  }
}

/** Both shapes (D-33 and the legacy one) end in the same view-model; legacy lines keep their pack wording. */
export const toPurchaseLine = (line: SubOrderLine): PurchaseLine => (isLegacyLine(line) ? toLegacyLine(line) : toSaleLine(line))

/** D-34: «Название «Бренд»» for a line. */
export const lineTitle = (line: Pick<PurchaseLine, 'product' | 'brand'>): string => productDisplayName(line.product, line.brand)

export const toSupplierPart = (sub: SubOrder): SupplierPart => ({
  supplierId: sub.supplier.id,
  supplierName: sub.supplier.name,
  lines: sub.lines.map(toPurchaseLine),
  delivery: toDeliveryCost(sub.delivery),
})

export type FulfillmentView
  = | { kind: 'pickup', address: string | null }
    | { kind: 'delivery', address: Address | null, changed: boolean }

/**
 * D-38/D-39: how the sub-order is handed over — pickup (the supplier's address as saved at checkout) or delivery to
 * `deliveryAddress` (a snapshot; «изменён» when it differs from the branch's). A purchase made before D-38 has none of
 * these fields: it is a delivery to an address nobody recorded, shown as such without inventing one.
 */
export const fulfillmentView = (sub: Pick<SubOrder, 'fulfillment' | 'pickupAddress' | 'deliveryAddress' | 'deliveryAddressChanged'>): FulfillmentView =>
  sub.fulfillment === 'PICKUP'
    ? { kind: 'pickup', address: sub.pickupAddress ?? null }
    : { kind: 'delivery', address: sub.deliveryAddress ?? null, changed: sub.deliveryAddressChanged === true }

export type MinimumView = { amount: MoneyValue | null, met: 'yes' | 'no' | 'unknown' }

export const toMinimumView = (minimum: SubOrder['minimumOrder']): MinimumView => ({
  amount: minimum.rule.kind === 'AMOUNT' ? toMoneyValue(minimum.rule.amount) : null,
  met: minimum.met === 'YES' ? 'yes' : minimum.met === 'NO' ? 'no' : 'unknown',
})

// ---------------------------------------------------------------------------------------------
// Terms the user reported after the supplier answered (T-04)
// ---------------------------------------------------------------------------------------------

export type TermsView = {
  delivery?: DeliveryCost
  deliveryDate?: string | null
  prices?: { lineId: string, product: string, packPrice: MoneyValue | null }[]
  /** D-33 lines: the new quantity in sale units (decimal for WEIGHT lines). */
  quantities?: { lineId: string, product: string, quantity: number }[]
  packs?: { lineId: string, product: string, packs: number }[]
  availability?: { lineId: string, product: string, availability: Availability }[]
  minimum?: MinimumView & { none: boolean }
}

export const toTermsView = (terms: TermsChange | null, lines: readonly SubOrderLine[]): TermsView | null => {
  if (!terms) {
    return null
  }
  const nameOf = (lineId: string): string => lines.find(line => line.id === lineId)?.name ?? ''
  const view: TermsView = {}
  const prices = terms.lines.flatMap((item) => {
    const price = item.unitPrice ?? item.price?.amount
    return price ? [{ lineId: item.lineId, product: nameOf(item.lineId), packPrice: toMoneyValue(price) }] : []
  })
  const quantities = terms.lines.flatMap(item => (item.quantity !== undefined ? [{ lineId: item.lineId, product: nameOf(item.lineId), quantity: Number(item.quantity) }] : []))
  const packs = terms.lines.flatMap(item => (item.packs !== undefined ? [{ lineId: item.lineId, product: nameOf(item.lineId), packs: item.packs }] : []))
  const availability = terms.lines.flatMap(item => (item.availability ? [{ lineId: item.lineId, product: nameOf(item.lineId), availability: item.availability }] : []))
  if (prices.length > 0) {
    view.prices = prices
  }
  if (packs.length > 0) {
    view.packs = packs
  }
  if (quantities.length > 0) {
    view.quantities = quantities
  }
  if (availability.length > 0) {
    view.availability = availability
  }
  if (terms.delivery) {
    view.delivery = toDeliveryCost(terms.delivery)
  }
  if ('deliveryDate' in terms) {
    view.deliveryDate = terms.deliveryDate ?? null
  }
  if (terms.minimumOrder) {
    view.minimum = { amount: terms.minimumOrder.kind === 'AMOUNT' ? toMoneyValue(terms.minimumOrder.amount) : null, met: 'unknown', none: terms.minimumOrder.kind === 'NONE' }
  }
  return view
}

/**
 * The calculation terms with every `CHANGED` mark applied: what the user reported later.
 * The calculation snapshot itself (`sub.lines`) is never rewritten.
 */
export const currentTerms = (sub: SubOrder, desiredDate: string | null): { part: SupplierPart, date: string | null, availability: Map<string, Availability> } => {
  let delivery: ProcDeliveryCost = sub.delivery
  let date = desiredDate
  const prices = new Map<string, LinePrice>()
  const unitPrices = new Map<string, Money>()
  const packs = new Map<string, number>()
  const availability = new Map<string, Availability>()
  sub.events.forEach((event) => {
    if (event.type !== 'MARKED_CHANGED' || !event.newTerms) {
      return
    }
    const next = event.newTerms
    if (next.delivery) {
      delivery = next.delivery
    }
    if ('deliveryDate' in next) {
      date = next.deliveryDate ?? null
    }
    next.lines.forEach((item) => {
      if (item.price) {
        prices.set(item.lineId, item.price)
      }
      if (item.unitPrice) {
        unitPrices.set(item.lineId, item.unitPrice)
      }
      if (item.packs !== undefined) {
        packs.set(item.lineId, item.packs)
      }
      if (item.quantity !== undefined) {
        packs.set(item.lineId, Number(item.quantity))
      }
      if (item.availability) {
        availability.set(item.lineId, item.availability)
      }
    })
  })
  const base = toSupplierPart(sub)
  return {
    date,
    availability,
    part: {
      ...base,
      delivery: toDeliveryCost(delivery),
      lines: sub.lines.map((line, index) => {
        const view = base.lines[index]!
        const price = prices.get(line.id)
        const unitPrice = unitPrices.get(line.id)
        const newQuantity = packs.get(line.id)
        return {
          ...view,
          packs: newQuantity ?? view.packs,
          // a D-33 line: the quantity is what is bought, there is no pack arithmetic
          needed: !view.legacy && newQuantity !== undefined ? newQuantity : view.needed,
          display: !view.legacy && newQuantity !== undefined && view.saleUnit ? quantityWithUnit(newQuantity, view.saleUnit) : view.display,
          packPrice: unitPrice ? toMoneyValue(unitPrice) : price ? (price.per === 'PACK' ? toMoneyValue(price.amount) : null) : view.packPrice,
        }
      }),
    },
  }
}

// ---------------------------------------------------------------------------------------------
// CHANGED form → `TermsChange` body
// ---------------------------------------------------------------------------------------------

export type DeliveryKind = 'same' | 'amount' | 'free' | 'unknown'
export type MinimumKind = 'same' | 'amount' | 'none' | 'unknown'
export type AvailabilityChoice = 'same' | Availability

export type TermsFormValues = {
  /**
   * `sale: true` — a D-33 line: `price` is the price of one sale unit and `packs` is the quantity in sale units
   * (decimal for WEIGHT). Without it the line is a legacy one: the price of one pack and a whole number of packs.
   */
  lines: { lineId: string, price: number | null, packs: number | null, availability: AvailabilityChoice, sale?: boolean }[]
  deliveryKind: DeliveryKind
  deliveryAmount: number | null
  deliveryDate: string
  minimumKind: MinimumKind
  minimumAmount: number | null
}

const kzt = (amount: number): Money => ({ amount: amount.toFixed(2), currency: 'KZT' })

/** True when the form changes nothing (the server requires `newTerms` to differ in something). */
export const isEmptyTerms = (terms: TermsChange): boolean =>
  terms.lines.length === 0 && terms.delivery === undefined && terms.deliveryDate === undefined && terms.minimumOrder === undefined

/**
 * Only the fields the user filled in are sent; an empty field means "unchanged", never 0. A price is the
 * price of one pack. The date is optional: an empty one is not sent.
 */
export const buildTermsChange = (values: TermsFormValues): TermsChange => {
  const terms: TermsChange = { lines: [] }
  values.lines.forEach((line) => {
    const entry: TermsChange['lines'][number] = { lineId: line.lineId }
    if (line.price !== null && line.price > 0) {
      if (line.sale) {
        entry.unitPrice = kzt(line.price)
      }
      else {
        entry.price = { amount: kzt(line.price), per: 'PACK' }
      }
    }
    if (line.packs !== null && line.packs > 0) {
      if (line.sale) {
        // a weighed quantity is never rounded to a whole number; the server checks the step
        entry.quantity = quantityToApi(line.packs)
      }
      else {
        entry.packs = Math.round(line.packs)
      }
    }
    if (line.availability !== 'same') {
      entry.availability = line.availability
    }
    if (Object.keys(entry).length > 1) {
      terms.lines.push(entry)
    }
  })
  if (values.deliveryKind === 'amount' && values.deliveryAmount !== null) {
    terms.delivery = { kind: 'KNOWN', cost: kzt(values.deliveryAmount) }
  }
  else if (values.deliveryKind === 'free') {
    terms.delivery = { kind: 'FREE' }
  }
  else if (values.deliveryKind === 'unknown') {
    terms.delivery = { kind: 'UNKNOWN', reason: 'BY_AGREEMENT' }
  }
  if (values.deliveryDate !== '') {
    terms.deliveryDate = values.deliveryDate
  }
  const minimum: MinimumOrderRule | null
    = values.minimumKind === 'amount' && values.minimumAmount !== null
      ? { kind: 'AMOUNT', amount: kzt(values.minimumAmount), includesDelivery: 'UNKNOWN' }
      : values.minimumKind === 'none' ? { kind: 'NONE' } : values.minimumKind === 'unknown' ? { kind: 'UNKNOWN' } : null
  if (minimum) {
    terms.minimumOrder = minimum
  }
  return terms
}

export const lastMarkAt = (events: readonly SubOrderEvent[]): string | null =>
  events.filter(event => event.type.startsWith('MARKED_')).at(-1)?.at ?? null

/** The summary of a purchase follows its requests, so the page never shows counts that disagree with them. */
export const withSubOrder = (purchase: Purchase, next: SubOrder): Purchase => {
  const subOrders = purchase.subOrders.map(sub => (sub.id === next.id ? next : sub))
  const statusCounts = Object.fromEntries(REQUEST_STATUS_ORDER.map(status => [status, subOrders.filter(sub => sub.status === status).length])) as Purchase['statusCounts']
  return { ...purchase, subOrders, statusCounts, needsRecalculation: subOrders.some(sub => sub.termsChanged) }
}
