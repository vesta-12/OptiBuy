import { describe, expect, it } from 'vitest'
import type { CafeYearInsights, SupplierAnalytics } from '../../app/utils/api-types-analytics'
import {
  areaRows,
  customPeriodProblem,
  funnelRows,
  isQuietPeriod,
  knownRevenue,
  knownSpent,
  periodDays,
  periodForPreset,
  pickupPercent,
  splitMinutes,
  stepConversion,
  newestOpenYear,
} from '../../app/utils/analytics-view'

const analytics = (patch: Partial<SupplierAnalytics> = {}): SupplierAnalytics => ({
  period: { from: '2026-11-01', to: '2026-11-30' },
  funnel: { profileViews: 200, offerViews: 100, cartAdds: 20, orders: 5, confirmedOrders: 0 },
  cafes: { viewed: 12, ordered: null, new: null, returning: null },
  revenueKnown: { amount: 0, currency: 'KZT' },
  averageOrderKnown: null,
  daily: [{ date: '2026-11-01', profileViews: 1, offerViews: 0, cartAdds: 0, orders: 0 }],
  topOffers: [],
  pairs: [],
  updatedAt: '2026-11-24T10:00:00Z',
  ...patch,
} as SupplierAnalytics)

describe('supplier analytics view', () => {
  it('conversion is a percent of the step before; nothing to divide by is null, never 0 % or ∞', () => {
    expect(stepConversion(200, 100)).toBe(50)
    expect(stepConversion(3, 1)).toBe(33.3)
    expect(stepConversion(0, 0)).toBeNull()
    const rows = funnelRows(analytics().funnel)
    expect(rows.map(row => row.conversion)).toEqual([null, 50, 20, 25, 0])
  })

  it('a zero known revenue next to real orders means unknown prices', () => {
    expect(knownRevenue(analytics())).toBeNull()
    expect(knownRevenue(analytics({ funnel: { profileViews: 0, offerViews: 0, cartAdds: 0, orders: 0, confirmedOrders: 0 } })))
      .toEqual({ amount: 0, currency: 'KZT' })
  })

  it('a period without any activity is quiet', () => {
    const quiet = analytics({
      funnel: { profileViews: 0, offerViews: 0, cartAdds: 0, orders: 0, confirmedOrders: 0 },
      daily: [{ date: '2026-11-01', profileViews: 0, offerViews: 0, cartAdds: 0, orders: 0 }],
    })
    expect(isQuietPeriod(quiet)).toBe(true)
    expect(isQuietPeriod(analytics())).toBe(false)
  })

  it('periods: presets end today, custom periods are checked like the server does', () => {
    const period = periodForPreset('30', '2026-11-24')
    expect(period).toEqual({ from: '2026-10-26', to: '2026-11-24' })
    expect(periodDays(period!)).toBe(30)
    expect(customPeriodProblem('2026-11-10', '2026-11-01', '2026-11-24')).toBe('order')
    expect(customPeriodProblem('2025-01-01', '2026-11-01', '2026-11-24')).toBe('tooLong')
    expect(customPeriodProblem('', '2026-11-01', '2026-11-24')).toBe('empty')
    expect(customPeriodProblem('2026-11-01', '2026-11-20', '2026-11-24')).toBeNull()
  })
})

describe('cafe year view', () => {
  const insights = (patch: Partial<CafeYearInsights> = {}): CafeYearInsights => ({
    year: 2026,
    purchases: 3,
    subOrders: 4,
    suppliersUsed: 2,
    spentKnown: { amount: 0, currency: 'KZT' },
    medianPurchaseMinutes: null,
    activeMinutes: 0,
    activeMinutesByArea: [],
    averageActiveMinutesPerPurchase: null,
    topProducts: [],
    topSuppliers: [],
    byMonth: [],
    pickupShare: null,
    ...patch,
  } as CafeYearInsights)

  it('unknown stays unknown: null minutes, null share, zero spend beside requests', () => {
    expect(splitMinutes(null)).toBeNull()
    expect(splitMinutes(135)).toEqual({ hours: 2, minutes: 15 })
    expect(pickupPercent(null)).toBeNull()
    expect(pickupPercent(0.256)).toBe(26)
    expect(knownSpent(insights())).toBeNull()
  })

  it('time by area: biggest first, empty areas left out, shares in percent', () => {
    expect(areaRows([
      { area: 'CART', minutes: 30 },
      { area: 'CATALOG', minutes: 90 },
      { area: 'SOURCING', minutes: 0 },
    ])).toEqual([
      { area: 'CATALOG', minutes: 90, share: 75 },
      { area: 'CART', minutes: 30, share: 25 },
    ])
  })
})

describe('the year opens on 1 December', () => {
  it('before 1 December the newest open year is the previous one', () => {
    expect(newestOpenYear('2026-01-01')).toBe(2025)
    expect(newestOpenYear('2026-11-30')).toBe(2025)
  })
  it('from 1 December the current year is open', () => {
    expect(newestOpenYear('2026-12-01')).toBe(2026)
    expect(newestOpenYear('2026-12-31')).toBe(2026)
  })
})
