/**
 * Pure helpers of the need and comparison screens on the real API: units, money and quantity
 * display, the «difference to a chosen baseline», and what a calculation `suggestion` button
 * changes. The server never relaxes a constraint by itself — a suggestion only tells the page which
 * constraint the USER may change; the page applies it on a click and recalculates.
 */
import type {
  Cart,
  CartConstraints,
  CartItem,
  CartItemPatch,
  CartStatus,
  InfeasibilityReason,
  MeasureUnit,
  Money,
  Quantity,
  Variant,
} from './api-types-procurement'
import { formatMoney, unitLabel, type MoneyValue, type QuantityUnit } from './format'

// ---------------------------------------------------------------------------------------------
// Units: L↔ML and KG↔G convert, L↔KG never (§8.4)
// ---------------------------------------------------------------------------------------------

const DIMENSIONS: MeasureUnit[][] = [['L', 'ML'], ['KG', 'G'], ['PCS'], ['BUNCH'], ['BUNDLE']]

export const ALL_MEASURE_UNITS: MeasureUnit[] = ['L', 'ML', 'KG', 'G', 'PCS', 'BUNCH', 'BUNDLE']

/** Units a quantity may be entered in: only those of its own dimension. */
export const unitsOfDimension = (unit: MeasureUnit): MeasureUnit[] =>
  DIMENSIONS.find(group => group.includes(unit)) ?? [unit]

/** The display helpers take the lowercase unit of the UI kit; the API writes `UPPER_SNAKE`. */
export const toQuantityUnit = (unit: MeasureUnit): QuantityUnit => unit.toLowerCase() as QuantityUnit

export const measureUnitLabel = (unit: MeasureUnit): string => unitLabel(toQuantityUnit(unit))

const NUMBER_FORMAT = new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 3 })

export const formatApiQuantity = (quantity: Quantity | null | undefined): string =>
  quantity ? `${NUMBER_FORMAT.format(Number(quantity.value))} ${measureUnitLabel(quantity.unit)}` : ''

/** `null` for an empty or non-positive field: an empty quantity is never 0. */
export const parseQuantityValue = (value: number | null): string | null =>
  value !== null && Number.isFinite(value) && value > 0 ? String(value) : null

export const quantityStep = (unit: MeasureUnit): number => (unit === 'PCS' ? 10 : unit === 'ML' || unit === 'G' ? 50 : 1)

export const quantityFractionDigits = (unit: MeasureUnit): number => (unit === 'PCS' || unit === 'BUNCH' || unit === 'BUNDLE' ? 0 : 2)

// ---------------------------------------------------------------------------------------------
// Money
// ---------------------------------------------------------------------------------------------

export const toMoneyValue = (money: Money | null | undefined): MoneyValue | null =>
  money ? { amount: money.amount, currency: money.currency } : null

export const formatApiMoney = (money: Money | null | undefined): string | null => formatMoney(toMoneyValue(money))

const toMinor = (money: Money): number => Math.round(Number(money.amount) * 100)

export type VariantDifference = { direction: 'higher' | 'lower' | 'same', amount: Money }

/**
 * Difference of two variants by their CONFIRMED full totals against an explicitly chosen baseline.
 * `null` when either total is unknown (the sum would be a guess) or the currencies differ.
 * It is never called «экономия» (C-07, §8.9).
 */
export const compareVariantTotals = (option: Variant, baseline: Variant): VariantDifference | null => {
  const own = option.totals.total
  const other = baseline.totals.total
  if (option.id === baseline.id || !own || !other || own.currency !== other.currency) {
    return null
  }
  const delta = toMinor(own) - toMinor(other)
  return {
    direction: delta === 0 ? 'same' : delta > 0 ? 'higher' : 'lower',
    amount: { amount: (Math.abs(delta) / 100).toFixed(2), currency: own.currency },
  }
}

/** «A», «B», «C»… — the short name of a variant in sentences. */
export const variantName = (index: number): string => String.fromCharCode(65 + (index % 26))

// ---------------------------------------------------------------------------------------------
// Cart state
// ---------------------------------------------------------------------------------------------

export const cartStatusMeta: Record<CartStatus, { tone: 'neutral' | 'info' | 'warn' | 'success', icon: 'clipboard' | 'compare' | 'refresh' | 'checkcircle' }> = {
  DRAFT: { tone: 'neutral', icon: 'clipboard' },
  CALCULATED: { tone: 'info', icon: 'compare' },
  RECALCULATION_REQUIRED: { tone: 'warn', icon: 'refresh' },
  CHECKED_OUT: { tone: 'success', icon: 'checkcircle' },
}

/** The needs a user can still work with: everything that is not checked out. */
export const OPEN_CART_STATUSES: CartStatus[] = ['DRAFT', 'CALCULATED', 'RECALCULATION_REQUIRED']

/** Local rules the server does not list in `missingForCalculation`. */
export type LocalMissing = 'SUPPLIERS'

export const localMissing = (cart: Cart): LocalMissing[] =>
  cart.constraints.supplierMode === 'SELECTED_ONLY' && cart.constraints.selectedSupplierIds.length === 0 ? ['SUPPLIERS'] : []

export const canCalculate = (cart: Cart): boolean =>
  cart.status !== 'CHECKED_OUT' && cart.missingForCalculation.length === 0 && localMissing(cart).length === 0

/** Brands are edited as «Daily, Lactel»: split on commas and semicolons, trim, drop empties and repeats. */
export const parseBrands = (text: string): string[] =>
  [...new Set(text.split(/[,;]/).map(part => part.trim()).filter(part => part !== ''))]

export const brandsToText = (brands: readonly string[]): string => brands.join(', ')

// ---------------------------------------------------------------------------------------------
// Suggestions → what changes (never automatic)
// ---------------------------------------------------------------------------------------------

export type SuggestionPlan
  = | { kind: 'items', changes: { itemId: string, patch: CartItemPatch }[], recalculate: true }
    | { kind: 'constraints', constraints: CartConstraints, recalculate: true }
    /** The user has to choose a new value (a date, other suppliers): open the need at that control. */
    | { kind: 'edit', target: 'date' | 'suppliers' }
    /** Nothing to change from here (e.g. no supplier limit is set): the button stays hidden. */
    | { kind: 'none' }

const itemsOf = (cart: Cart, ids: readonly string[]): CartItem[] =>
  ids.flatMap(id => cart.items.find(item => item.id === id) ?? [])

/**
 * `ALLOW_OVERBUY` switches overbuy on for the affected items; when it is already on and the limit is
 * what blocked the result, the limit is removed (`maxOverbuy: null`). `ALLOW_ANALOGS` switches analogs on.
 * `RAISE_MAX_SUPPLIERS` raises the limit by one. A date and the supplier list need the user's own choice.
 */
export const planSuggestion = (reason: InfeasibilityReason, cart: Cart): SuggestionPlan => {
  switch (reason.suggestion) {
    case 'ALLOW_OVERBUY': {
      const changes = itemsOf(cart, reason.itemIds).map(item => ({
        itemId: item.id,
        patch: item.allowOverbuy ? { maxOverbuy: null } : { allowOverbuy: true },
      }))
      return changes.length > 0 ? { kind: 'items', changes, recalculate: true } : { kind: 'none' }
    }
    case 'ALLOW_ANALOGS': {
      const changes = itemsOf(cart, reason.itemIds)
        .filter(item => !item.allowAnalogs)
        .map(item => ({ itemId: item.id, patch: { allowAnalogs: true } }))
      return changes.length > 0 ? { kind: 'items', changes, recalculate: true } : { kind: 'none' }
    }
    case 'RAISE_MAX_SUPPLIERS': {
      const current = cart.constraints.maxSuppliers
      return current === null
        ? { kind: 'none' }
        : { kind: 'constraints', constraints: { ...cart.constraints, maxSuppliers: current + 1 }, recalculate: true }
    }
    case 'CHANGE_DATE':
      return { kind: 'edit', target: 'date' }
    case 'CHANGE_SUPPLIERS':
      return { kind: 'edit', target: 'suppliers' }
    default:
      return { kind: 'none' }
  }
}

/** Which of the two ALLOW_OVERBUY variants the button performs — the label says it. */
export const overbuyAction = (reason: InfeasibilityReason, cart: Cart): 'allow' | 'removeLimit' =>
  itemsOf(cart, reason.itemIds).every(item => item.allowOverbuy) ? 'removeLimit' : 'allow'

export const itemNames = (cart: Cart, ids: readonly string[]): string =>
  itemsOf(cart, ids).map(item => item.name).join(', ')

/** Quantity of the same dimension is shown as typed; a custom item keeps its own unit. */
export const itemUnits = (item: CartItem): MeasureUnit[] =>
  item.kind === 'CUSTOM' ? ALL_MEASURE_UNITS : unitsOfDimension(item.quantity.unit)
