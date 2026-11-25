/**
 * Types of docs/api/11-analytics.md (D-40): supplier statistics, cafe year insights, product analytics, app rating.
 * Money is a decimal string; a count below the k-anonymity threshold (3) arrives as `null`, never as 0.
 */
import type { LocalDate, Money } from './api-types-catalog'
import type { Uuid } from './api-types'

export type AnalyticsPeriod = { from: LocalDate, to: LocalDate }

/** Number of cafes; `null` means fewer than 3 (a small number would reveal the cafe). */
export type CafeCount = number | null

export type SupplierAnalytics = {
  period: AnalyticsPeriod
  funnel: {
    profileViews: number
    offerViews: number
    cartAdds: number
    orders: number
    confirmedOrders: number
  }
  cafes: {
    viewed: CafeCount
    ordered: CafeCount
    new: CafeCount
    returning: CafeCount
  }
  revenueKnown: Money
  averageOrderKnown: Money | null
  daily: { date: LocalDate, profileViews: number, offerViews: number, cartAdds: number, orders: number }[]
  topOffers: {
    offerId: Uuid
    name: string
    brand: string | null
    orders: number
    quantity: string
    saleUnitName: string
    revenueKnown: Money
  }[]
  pairs: { a: { offerId: Uuid, name: string }, b: { offerId: Uuid, name: string }, together: number }[]
  updatedAt: string
}

export const ACTIVITY_AREAS = ['CATALOG', 'PRODUCT', 'SUPPLIERS', 'CART', 'CHECKOUT', 'PURCHASES', 'SOURCING'] as const
export type ActivityArea = (typeof ACTIVITY_AREAS)[number]

export type CafeYearInsights = {
  year: number
  purchases: number
  subOrders: number
  suppliersUsed: number
  spentKnown: Money
  medianPurchaseMinutes: number | null
  activeMinutes: number
  activeMinutesByArea: { area: ActivityArea, minutes: number }[]
  averageActiveMinutesPerPurchase: number | null
  topProducts: { productId: Uuid | null, name: string, brand: string | null, times: number }[]
  topSuppliers: { supplierId: Uuid, name: string, subOrders: number, spentKnown: Money }[]
  byMonth: { month: number, purchases: number, spentKnown: Money }[]
  pickupShare: number | null
}

export type ActivitySeconds = Partial<Record<ActivityArea, number>>

export type AnalyticsEventName = 'PAGE_VIEW' | 'FUNNEL_STEP' | 'ACTION' | 'TIMING' | 'CLIENT_ERROR'
export type FunnelStep
  = | 'CATALOG_SEARCH' | 'PRODUCT_OPEN' | 'ADD_TO_CART' | 'CART_OPEN' | 'CHECKOUT_OPEN' | 'PLAN_CHOSEN'
    | 'CHECKOUT_DONE' | 'REQUEST_OPENED' | 'REQUEST_MARKED' | 'SOURCING_SEARCH' | 'SOURCING_WRITE'
export type AnalyticsRole = 'CAFE' | 'SUPPLIER' | 'OPERATOR' | 'GUEST'

export type AnalyticsEvent = {
  name: AnalyticsEventName
  at: string
  page: string
  role: AnalyticsRole
  step?: FunnelStep
  key?: string
  durationMs?: number
  value?: number
}

export type AppRating = 'BAD' | 'OK' | 'GOOD'
export type RatingRequest = { rating: AppRating, comment?: string, context: 'CHECKOUT' }
export type BatchResult = { accepted: number, rejected: number }
