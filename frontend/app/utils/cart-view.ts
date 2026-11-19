/**
 * Pure helpers of the cart and checkout screens (D-33): how delivery, minimum order and totals are
 * worded (unknown is never 0 / free / met), the difference of the plans, the list of replacements
 * of «Меньше доставок», and the dates of the checkout form.
 */
import type { Cart, CheckoutPlan, CheckoutPreview, Money, MinimumOrderState, PlanLine, ProcDeliveryCost, SupplierRef } from './api-types-procurement'
import { formatMoney, type MoneyValue } from './format'

export const toMoneyValue = (money: Money | null | undefined): MoneyValue | null =>
  money ? { amount: money.amount, currency: money.currency } : null

export const formatApiMoney = (money: Money | null | undefined): string | null => formatMoney(toMoneyValue(money))

const toMinor = (money: Money): number => Math.round(Number(money.amount) * 100)

// ---------------------------------------------------------------------------------------------
// Delivery and minimum order
// ---------------------------------------------------------------------------------------------

export type DeliveryView
  = | { kind: 'known', amount: Money }
    | { kind: 'free' }
    | { kind: 'unknown' }

/** FREE only when the server says FREE; anything unclear is «уточняется», never 0. */
export const deliveryView = (delivery: ProcDeliveryCost): DeliveryView =>
  delivery.kind === 'KNOWN' ? { kind: 'known', amount: delivery.cost } : delivery.kind === 'FREE' ? { kind: 'free' } : { kind: 'unknown' }

export type MinimumState
  = | { kind: 'none' }
    | { kind: 'met', amount: Money | null }
    | { kind: 'short', shortfall: Money | null, amount: Money | null }
    | { kind: 'unknown' }

export const minimumView = (minimum: MinimumOrderState): MinimumState => {
  const amount = minimum.rule.kind === 'AMOUNT' ? minimum.rule.amount : null
  if (minimum.rule.kind === 'NONE') {
    return { kind: 'none' }
  }
  if (minimum.met === 'YES') {
    return { kind: 'met', amount }
  }
  if (minimum.met === 'NO') {
    return { kind: 'short', shortfall: minimum.shortfall, amount }
  }
  return { kind: 'unknown' }
}

// ---------------------------------------------------------------------------------------------
// Cart
// ---------------------------------------------------------------------------------------------

export const unavailableLines = (cart: Cart | null): Cart['lines'] => cart?.lines.filter(line => line.problem === 'UNAVAILABLE') ?? []

export const hasUnavailable = (cart: Cart | null): boolean => unavailableLines(cart).length > 0

export const canCheckout = (cart: Cart | null): boolean =>
  cart !== null && cart.groups.length > 0 && !hasUnavailable(cart)

/** Groups where the minimum order is known to be not met. */
export const shortGroups = (cart: Cart | null): Cart['groups'] =>
  cart?.groups.filter(group => group.minimumOrder.met === 'NO') ?? []

/** Quantity of the offer in the cart as the server has it (0 when absent). */
export const cartQuantity = (cart: Cart | null, offerId: string): number => {
  const line = cart?.lines.find(item => item.offerId === offerId)
  return line ? Number(line.quantity) : 0
}

// ---------------------------------------------------------------------------------------------
// Plans
// ---------------------------------------------------------------------------------------------

export type PlanDifference = { direction: 'higher' | 'lower' | 'same', amount: Money }

/** Difference vs «Как в корзине»: `null` when the server could not compute it (unknown total). Never called «экономия». */
export const planDifference = (plan: CheckoutPlan): PlanDifference | null => {
  const diff = plan.differenceFromAsIs
  if (plan.kind === 'AS_IS' || !diff) {
    return null
  }
  const minor = toMinor(diff)
  return {
    direction: minor === 0 ? 'same' : minor > 0 ? 'higher' : 'lower',
    amount: { amount: (Math.abs(minor) / 100).toFixed(2), currency: diff.currency },
  }
}

export type Replacement = {
  name: string
  brand: string | null
  from: string | null
  to: string
  unitPrice: Money | null
}

/**
 * «Товар: Поставщик А → Поставщик Б, цена»: the lines the plan moved to another supplier. The old supplier
 * is found by `fromOfferId` among the cart lines.
 */
export const planReplacements = (plan: CheckoutPlan, cart: Cart | null): Replacement[] => {
  const rows: Replacement[] = []
  plan.parts.forEach((part) => {
    part.lines.forEach((line: PlanLine) => {
      if (!line.fromOfferId) {
        return
      }
      const original = cart?.lines.find(item => item.offerId === line.fromOfferId)
      rows.push({ name: line.name, brand: line.brand, from: original?.supplier.name ?? null, to: part.supplier.name, unitPrice: line.unitPrice })
    })
  })
  return rows
}

export const asIsPlan = (preview: CheckoutPreview | null): CheckoutPlan | null => preview?.plans.find(plan => plan.kind === 'AS_IS') ?? null

export const planByKind = (preview: CheckoutPreview | null, kind: CheckoutPlan['kind']): CheckoutPlan | null =>
  preview?.plans.find(plan => plan.kind === kind) ?? null

export const supplierNames = (suppliers: readonly SupplierRef[]): string => suppliers.map(supplier => supplier.name).join(', ')

// ---------------------------------------------------------------------------------------------
// Dates (Almaty, the only delivery point)
// ---------------------------------------------------------------------------------------------

const ALMATY = 'Asia/Almaty'

/** `YYYY-MM-DD` of the day in Almaty, `offsetDays` from now. */
export const almatyDate = (offsetDays = 0, now: Date = new Date()): string => {
  const shifted = new Date(now.getTime() + offsetDays * 24 * 60 * 60 * 1000)
  return new Intl.DateTimeFormat('en-CA', { timeZone: ALMATY, year: 'numeric', month: '2-digit', day: '2-digit' }).format(shifted)
}

export const defaultDeliveryDate = (now: Date = new Date()): string => almatyDate(1, now)
export const minDeliveryDate = (now: Date = new Date()): string => almatyDate(0, now)

export const isDeliveryDateValid = (value: string, now: Date = new Date()): boolean =>
  /^\d{4}-\d{2}-\d{2}$/.test(value) && value >= minDeliveryDate(now)

/** «19 ноября» / «19 қараша»: the day and month for the default title of a saved cart. */
export const formatDayMonth = (iso: string, locale: string): string =>
  new Intl.DateTimeFormat(locale === 'kk' ? 'kk-KZ' : 'ru-RU', { day: 'numeric', month: 'long' }).format(new Date(`${iso.slice(0, 10)}T12:00:00`))
