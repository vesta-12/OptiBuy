/**
 * View helpers of the statistics screens (D-40): period of the supplier page, conversion between funnel steps,
 * and the year of the cafe's insights. Framework-free. An unknown number is `null` and never becomes 0.
 */
import type { ActivityArea, AnalyticsPeriod, CafeYearInsights, SupplierAnalytics } from './api-types-analytics'
import type { LocalDate } from './api-types-catalog'
import type { MoneyValue } from './format'

export const MAX_PERIOD_DAYS = 366
const DAY_MS = 24 * 60 * 60 * 1000

export type PeriodPreset = '7' | '30' | '90' | '365' | 'custom'
export const PERIOD_PRESETS: readonly PeriodPreset[] = ['7', '30', '90', '365', 'custom']

/** Today's date in Almaty (`YYYY-MM-DD`): periods and years of the server are counted there. */
export const almatyToday = (now: Date = new Date()): LocalDate =>
  new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Almaty', year: 'numeric', month: '2-digit', day: '2-digit' }).format(now)

const toUtc = (date: LocalDate): number => Date.parse(`${date}T00:00:00Z`)

export const addDays = (date: LocalDate, days: number): LocalDate =>
  new Date(toUtc(date) + days * DAY_MS).toISOString().slice(0, 10)

/** Days in the period, both ends included. */
export const periodDays = (period: AnalyticsPeriod): number => Math.round((toUtc(period.to) - toUtc(period.from)) / DAY_MS) + 1

/** The period ending today; `custom` has no period of its own. «Год» is the last 365 days. */
export const periodForPreset = (preset: PeriodPreset, today: LocalDate): AnalyticsPeriod | null => {
  if (preset === 'custom') {
    return null
  }
  return { from: addDays(today, -(Number(preset) - 1)), to: today }
}

export type PeriodProblem = 'empty' | 'order' | 'tooLong' | 'future'

/** What the server would refuse (`400`) is caught before the request. */
export const customPeriodProblem = (from: string, to: string, today: LocalDate): PeriodProblem | null => {
  const valid = /^\d{4}-\d{2}-\d{2}$/
  if (!valid.test(from) || !valid.test(to) || Number.isNaN(toUtc(from)) || Number.isNaN(toUtc(to))) {
    return 'empty'
  }
  if (from > to) {
    return 'order'
  }
  if (to > today) {
    return 'future'
  }
  return periodDays({ from, to }) > MAX_PERIOD_DAYS ? 'tooLong' : null
}

/* ---------------------------------------------------------------- supplier funnel */

export const FUNNEL_KEYS = ['profileViews', 'offerViews', 'cartAdds', 'orders', 'confirmedOrders'] as const
export type FunnelKey = (typeof FUNNEL_KEYS)[number]

/** Percent (one decimal) of `next` in `previous`; `null` when there is nothing to divide by — never 0 % or ∞. */
export const stepConversion = (previous: number, next: number): number | null => {
  if (!(previous > 0) || next < 0) {
    return null
  }
  return Math.round((next / previous) * 1000) / 10
}

export type FunnelRow = { key: FunnelKey, value: number, conversion: number | null }

/** Steps in the order of the buyer's way, each with the conversion from the step before it. */
export const funnelRows = (funnel: SupplierAnalytics['funnel']): FunnelRow[] =>
  FUNNEL_KEYS.map((key, index) => ({
    key,
    value: funnel[key],
    conversion: index === 0 ? null : stepConversion(funnel[FUNNEL_KEYS[index - 1]!], funnel[key]),
  }))

/** No activity at all in the period: the page shows an empty state instead of rows of zeros. */
export const isQuietPeriod = (analytics: SupplierAnalytics): boolean =>
  FUNNEL_KEYS.every(key => analytics.funnel[key] === 0) && analytics.daily.every(day => day.profileViews + day.offerViews + day.cartAdds + day.orders === 0)

/**
 * Known revenue is the sum of lines with a known price. With orders but a zero sum the prices were unknown:
 * showing 0 would read as «заработали ноль», so the page shows «нет данных».
 */
export const knownRevenue = (analytics: SupplierAnalytics): MoneyValue | null => {
  const amount = Number(analytics.revenueKnown.amount)
  if (!Number.isFinite(amount) || (amount === 0 && analytics.funnel.orders > 0)) {
    return null
  }
  return analytics.revenueKnown
}

export type DailyMetric = 'profileViews' | 'offerViews' | 'cartAdds' | 'orders'
export const DAILY_METRICS: readonly DailyMetric[] = ['profileViews', 'offerViews', 'cartAdds', 'orders']

/** `2026-11-03` → `03.11`: a short label under a bar. */
export const shortDate = (date: LocalDate): string => `${date.slice(8, 10)}.${date.slice(5, 7)}`

export const dailySeries = (daily: SupplierAnalytics['daily'], metric: DailyMetric): { label: string, value: number }[] =>
  daily.map(day => ({ label: shortDate(day.date), value: day[metric] }))

/** Pairs are shown only from 3 joint requests (the server already filters; this keeps the rule visible on the screen). */
export const MIN_PAIR_TOGETHER = 3

/* ---------------------------------------------------------------- cafe insights */

/** Selectable years: the current one and the two before it. */
export const yearOptions = (currentYear: number, count = 3): number[] =>
  Array.from({ length: count }, (_value, index) => currentYear - index)

export const currentYearOf = (today: LocalDate): number => Number(today.slice(0, 4))

/** D-40: the current year opens on 1 December (Almaty), as on the server (`optibuy.analytics.year-opens`). */
export const YEAR_OPENS = '12-01'

/** The newest year whose insights can be read on that day: the current one from 1 December, else the one before. */
export const newestOpenYear = (today: LocalDate): number =>
  today.slice(5) >= YEAR_OPENS ? currentYearOf(today) : currentYearOf(today) - 1

/** Share 0…1 → whole percent; `null` (no requests) stays `null`. */
export const pickupPercent = (share: number | null): number | null =>
  share === null || !Number.isFinite(share) ? null : Math.round(Math.min(1, Math.max(0, share)) * 100)

export type MinutesParts = { hours: number, minutes: number }

/** Minutes → hours and minutes for the text; `null` (no data) stays `null`. */
export const splitMinutes = (value: number | null): MinutesParts | null => {
  if (value === null || !Number.isFinite(value) || value < 0) {
    return null
  }
  const total = Math.round(value)
  return { hours: Math.floor(total / 60), minutes: total % 60 }
}

export type AreaRow = { area: ActivityArea, minutes: number, share: number }

/** Time per screen area: biggest first, empty areas left out, share of the total in whole percent. */
export const areaRows = (areas: CafeYearInsights['activeMinutesByArea']): AreaRow[] => {
  const positive = areas.filter(item => item.minutes > 0)
  const total = positive.reduce((sum, item) => sum + item.minutes, 0)
  return positive
    .map(item => ({ area: item.area, minutes: item.minutes, share: total > 0 ? Math.round((item.minutes / total) * 100) : 0 }))
    .sort((a, b) => b.minutes - a.minutes)
}

/** No purchase in the year: the page says so instead of showing a year of zeros. */
export const isEmptyYear = (insights: CafeYearInsights): boolean => insights.purchases === 0 && insights.subOrders === 0

/** Known spend with the same rule as the supplier revenue: a zero beside real requests means «prices unknown». */
export const knownSpent = (insights: CafeYearInsights): MoneyValue | null => {
  const amount = Number(insights.spentKnown.amount)
  if (!Number.isFinite(amount) || (amount === 0 && insights.subOrders > 0)) {
    return null
  }
  return insights.spentKnown
}
