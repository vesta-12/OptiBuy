/**
 * Display formatting for money, quantities and dates (ru-RU, KZT pilot).
 *
 * Contract rules encoded here (MVP_USER_STORIES §7.3, §8):
 * - an unknown amount is `null`/`undefined` and is NEVER rendered as 0 — callers show an
 *   explicit "unknown" state instead;
 * - money arrives from the API as a decimal string (BigDecimal) and is not re-rounded here.
 */

export type MoneyValue = {
  amount: string | number
  currency: string
}

export type QuantityUnit = 'l' | 'ml' | 'kg' | 'g' | 'pcs' | 'pack' | 'box' | 'bunch' | 'bundle'

const LOCALE = 'ru-RU'

const UNIT_LABELS: Record<QuantityUnit, string> = {
  l: 'л',
  ml: 'мл',
  kg: 'кг',
  g: 'г',
  pcs: 'шт',
  pack: 'уп',
  box: 'кор',
  bunch: 'пуч',
  bundle: 'связ',
}

export const isKnownAmount = (value: MoneyValue | null | undefined): value is MoneyValue =>
  value !== null && value !== undefined && value.amount !== '' && Number.isFinite(Number(value.amount))

/** Returns `null` for unknown money so the caller must render the unknown state itself. */
export const formatMoney = (value: MoneyValue | null | undefined): string | null => {
  if (!isKnownAmount(value)) {
    return null
  }
  const amount = Number(value.amount)
  return new Intl.NumberFormat(LOCALE, {
    style: 'currency',
    currency: value.currency,
    // ru-RU renders KZT as the code «KZT» unless the narrow symbol (₸) is requested.
    currencyDisplay: 'narrowSymbol',
    minimumFractionDigits: Number.isInteger(amount) ? 0 : 2,
    maximumFractionDigits: 2,
  }).format(amount)
}

export const unitLabel = (unit: QuantityUnit): string => UNIT_LABELS[unit]

export const formatQuantity = (value: number, unit: QuantityUnit): string =>
  `${new Intl.NumberFormat(LOCALE, { maximumFractionDigits: 3 }).format(value)} ${unitLabel(unit)}`

export const formatDate = (iso: string): string =>
  new Intl.DateTimeFormat(LOCALE, { day: 'numeric', month: 'long', year: 'numeric' }).format(new Date(iso))

export const formatDateTime = (iso: string): string =>
  new Intl.DateTimeFormat(LOCALE, { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }).format(new Date(iso))
