/**
 * Quantities in SALE UNITS (D-33): whole packs (bottles, blocks, packs of 250 g) or, for offers the
 * supplier marked «на развес», kg / l with the supplier's step and minimum. All arithmetic runs on
 * integer thousandths so 0,1 + 0,2 never drifts; the server re-checks everything (docs/api/04-procurement.md).
 */
import type { SaleUnit } from './api-types-procurement'

export const QUANTITY_MAX = 9999
const MILLI = 1000

export type QuantityRule = { integer: boolean, min: number, step: number, max: number }

const toMilli = (value: number): number => Math.round(value * MILLI)
const fromMilli = (milli: number): number => milli / MILLI

const numberOf = (text: string, fallback: number): number => {
  const value = Number(text)
  return Number.isFinite(value) && value > 0 ? value : fallback
}

export const isWeightUnit = (unit: SaleUnit): unit is Extract<SaleUnit, { kind: 'WEIGHT' }> => unit.kind === 'WEIGHT'

/** PACK: integer 1…9999. WEIGHT: multiples of `step`, not below `min`, up to 9999. */
export const quantityRule = (unit: SaleUnit): QuantityRule =>
  unit.kind === 'PACK'
    ? { integer: true, min: 1, step: 1, max: QUANTITY_MAX }
    : { integer: false, min: numberOf(unit.min, 0.1), step: numberOf(unit.step, 0.1), max: QUANTITY_MAX }

/** `1,5`, `1.5`, ` 2 `, `1 500,5` → number; empty, text, zero and negatives → `null`. */
export const parseQuantity = (text: string): number | null => {
  const cleaned = text.replace(/\s/g, '').replace(',', '.')
  if (cleaned === '' || !/^\d*\.?\d+$|^\d+\.$/.test(cleaned)) {
    return null
  }
  const value = Number(cleaned)
  return Number.isFinite(value) && value > 0 ? value : null
}

/**
 * Brings a typed number to a value the server accepts: PACK → whole number ≥ 1; WEIGHT → the nearest
 * multiple of the step, at least the minimum. Never above 9999.
 */
export const normalizeQuantity = (value: number, unit: SaleUnit): number => {
  const rule = quantityRule(unit)
  if (rule.integer) {
    return Math.min(rule.max, Math.max(rule.min, Math.round(value)))
  }
  const stepMilli = toMilli(rule.step)
  const snapped = Math.round(toMilli(value) / stepMilli) * stepMilli
  const clamped = Math.max(toMilli(rule.min), snapped)
  // The maximum itself may not be a multiple of the step: stay on the last multiple below it.
  const top = Math.floor(toMilli(rule.max) / stepMilli) * stepMilli
  return fromMilli(Math.min(clamped, top))
}

export const isValidQuantity = (value: number, unit: SaleUnit): boolean => {
  const rule = quantityRule(unit)
  if (!Number.isFinite(value) || value < rule.min || value > rule.max) {
    return false
  }
  return rule.integer ? Number.isInteger(value) : toMilli(value) % toMilli(rule.step) === 0
}

/**
 * One press of − or +. `+` from nothing starts at the minimum; `−` below the minimum returns 0,
 * which the screens treat as «remove from the cart».
 */
export const stepQuantity = (value: number, unit: SaleUnit, direction: 1 | -1): number => {
  const rule = quantityRule(unit)
  if (direction === 1) {
    if (value < rule.min) {
      return rule.min
    }
    return normalizeQuantity(fromMilli(toMilli(value) + toMilli(rule.step)), unit)
  }
  const next = fromMilli(toMilli(value) - toMilli(rule.step))
  return next < rule.min ? 0 : next
}

/** True when − would remove the line (the quantity is at the minimum). */
export const isAtMinimum = (value: number, unit: SaleUnit): boolean => stepQuantity(value, unit, -1) === 0

/** Decimal comma, up to three digits, no trailing zeros: `1,5`, `2`, `0,125`. */
export const formatQuantityNumber = (value: number | string): string =>
  new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 3 }).format(Number(value))

/** The wire form: `3` for PACK, `2.5` for WEIGHT (no locale, no trailing zeros). */
export const quantityToApi = (value: number): string => {
  const text = fromMilli(toMilli(value)).toFixed(3)
  return text.replace(/\.?0+$/, '')
}

/** `3 × Бутылка 1,5 л` for packs, `2,5 кг` for weight. */
export const quantityWithUnit = (quantity: number | string, unit: SaleUnit): string =>
  unit.kind === 'PACK'
    ? `${formatQuantityNumber(quantity)} × ${unit.label}`
    : `${formatQuantityNumber(quantity)} ${unit.label}`

/** Hint under the stepper of a weight offer: «шаг 0,5 кг, от 1 кг». */
export const weightRuleText = (unit: Extract<SaleUnit, { kind: 'WEIGHT' }>): { step: string, min: string, unit: string } => ({
  step: formatQuantityNumber(unit.step),
  min: formatQuantityNumber(unit.min),
  unit: unit.label,
})

/** Two sale units are «the same» for a replacement: same kind, and for weight the same measure. */
export const sameSaleUnit = (a: SaleUnit, b: SaleUnit): boolean =>
  a.kind === b.kind && (a.kind === 'PACK' ? a.label === (b as typeof a).label : a.unit === (b as typeof a).unit)

/** Decimal field of the supplier form («0,5»): same parsing as the stepper. */
export const parseDecimalField = (text: string): number | null => parseQuantity(text)
