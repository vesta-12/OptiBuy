/**
 * Pure helpers of the checkout screen (D-35): the conditions of the calculation, when a calculation is
 * stale (the conditions or the cart changed after it, or the server said so), which plan is selected, and
 * the rows a plan card shows — replacements, overbuy, reasons. The calculation itself is the server's
 * (optimizer); nothing here prices or replaces anything.
 */
import type { Cart, CheckoutOptions, CheckoutPlan, CheckoutPreview, PlanChange, PlanKind } from './api-types-procurement'
import { quantityText } from './catalog-api'
import { isDeliveryDateValid } from './cart-view'
import { productDisplayName } from './product-name'

/** The order of the cards: the contract returns the plans in this order. */
export const PLAN_KINDS: readonly PlanKind[] = ['AS_IS', 'CHEAPEST', 'FEWER_DELIVERIES', 'MY_SUPPLIERS']

export type OptionSwitches = { allowAlternatives: boolean, allowOverbuy: boolean }

/** Conditions for the request; an invalid or empty date is not sent (the server then ignores lead times). */
export const buildOptions = (switches: OptionSwitches, date: string, now: Date = new Date()): CheckoutOptions => ({
  allowAlternatives: switches.allowAlternatives,
  allowOverbuy: switches.allowOverbuy,
  desiredDeliveryDate: isDeliveryDateValid(date, now) ? date : null,
})

export const sameOptions = (a: CheckoutOptions, b: CheckoutOptions): boolean =>
  a.allowAlternatives === b.allowAlternatives && a.allowOverbuy === b.allowOverbuy && a.desiredDeliveryDate === b.desiredDeliveryDate

export type StaleReason = 'OPTIONS' | 'CART' | 'SERVER'

/**
 * Why the shown calculation must not be used, `null` when it is current. `forced` is set after the server
 * refused the checkout (`OFFERS_CHANGED`, `PLAN_NOT_AVAILABLE`): the prices or the offers moved under the screen.
 */
export const staleReason = (input: {
  preview: CheckoutPreview | null
  options: CheckoutOptions
  cartUpdatedAt: string | null
  forced?: boolean
}): StaleReason | null => {
  const { preview } = input
  if (!preview) {
    return null
  }
  if (input.forced) {
    return 'SERVER'
  }
  if (!sameOptions(preview.options, input.options)) {
    return 'OPTIONS'
  }
  const cartTime = input.cartUpdatedAt ? Date.parse(input.cartUpdatedAt) : Number.NaN
  const calculatedFor = Date.parse(preview.cartUpdatedAt)
  return Number.isFinite(cartTime) && Number.isFinite(calculatedFor) && cartTime > calculatedFor ? 'CART' : null
}

/** The plan to show as chosen after a calculation: the user's choice if it is still admissible, else the recommended one, else the first admissible. */
export const pickPlan = (preview: CheckoutPreview | null, current: PlanKind | null): PlanKind | null => {
  if (!preview) {
    return null
  }
  const feasible = (kind: PlanKind | null): kind is PlanKind =>
    kind !== null && preview.plans.some(plan => plan.kind === kind && plan.feasible)
  if (feasible(current)) {
    return current
  }
  if (feasible(preview.recommended)) {
    return preview.recommended
  }
  return preview.plans.find(plan => plan.feasible)?.kind ?? null
}

// ---------------------------------------------------------------------------------------------
// Rows of a plan card
// ---------------------------------------------------------------------------------------------

export type ChangeRow = {
  kind: PlanChange
  /** Display name of the line as the plan buys it. */
  name: string
  /** What it was in the cart: a supplier, a pack label or a product name, by `kind`. */
  from: string | null
  /** What the plan buys: a supplier, a pack label or a product name, by `kind`. */
  to: string
}

/** Lines the plan changed against the cart: another supplier, another pack, an alternative product. */
export const changeRows = (plan: CheckoutPlan, cart: Cart | null): ChangeRow[] => {
  const rows: ChangeRow[] = []
  for (const part of plan.parts) {
    for (const line of part.lines) {
      if (!line.change) {
        continue
      }
      const original = cart?.lines.find(item => item.offerId === line.cartOfferId) ?? null
      const name = productDisplayName(line.name, line.brand)
      if (line.change === 'ALTERNATIVE') {
        rows.push({ kind: 'ALTERNATIVE', name, from: original ? productDisplayName(original.product.name, original.product.brand) : null, to: name })
      }
      else if (line.change === 'PACK') {
        rows.push({ kind: 'PACK', name, from: original?.saleUnit.label ?? null, to: line.saleUnit.label })
      }
      else {
        rows.push({ kind: 'SUPPLIER', name, from: original?.supplier.name ?? null, to: part.supplier.name })
      }
    }
  }
  return rows
}

export type OverbuyRow = { name: string, purchased: string, need: string | null, extra: string }

/** «куплено 24 л, нужно 20 л, лишние 4 л»: every line that buys more than it needs. */
export const overbuyRows = (plan: CheckoutPlan): OverbuyRow[] =>
  plan.parts.flatMap(part => part.lines.flatMap((line) => {
    if (!line.overbuy || !line.purchased) {
      return []
    }
    return [{
      name: productDisplayName(line.name, line.brand),
      purchased: quantityText(line.purchased),
      need: line.need ? quantityText(line.need) : null,
      extra: quantityText(line.overbuy),
    }]
  }))

/** Distinct reasons, in the order the server gave them. */
export const uniqueReasons = <T>(reasons: readonly T[]): T[] => [...new Set(reasons)]

/** A plan the user can choose and submit. */
export const isChoosable = (plan: CheckoutPlan | null): plan is CheckoutPlan => plan !== null && plan.feasible

export const planKey = (kind: PlanKind): string => ({
  AS_IS: 'asIs',
  CHEAPEST: 'cheapest',
  FEWER_DELIVERIES: 'fewer',
  MY_SUPPLIERS: 'mine',
} satisfies Record<PlanKind, string>)[kind]
