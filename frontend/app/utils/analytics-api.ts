/**
 * Calls of docs/api/11-analytics.md without Nuxt (unit-tested). The batch of product events is sent by the
 * client queue itself (`~/utils/analytics-queue`, keepalive); here are the screens' reads and the rating.
 */
import type { RequestOptions } from './api-client'
import type {
  ActivitySeconds,
  AnalyticsPeriod,
  BatchResult,
  AnalyticsEvent,
  CafeYearInsights,
  RatingRequest,
  SupplierAnalytics,
} from './api-types-analytics'

export type AnalyticsRequester = <T>(url: string, options?: RequestOptions) => Promise<T>

export const createAnalyticsApi = (request: AnalyticsRequester) => ({
  supplierAnalytics: (orgId: string, period?: AnalyticsPeriod): Promise<SupplierAnalytics> =>
    request<SupplierAnalytics>(`/api/organizations/${orgId}/supplier/analytics`, {
      query: period ? { from: period.from, to: period.to } : undefined,
    }),
  cafeInsights: (orgId: string, year?: number): Promise<CafeYearInsights> =>
    request<CafeYearInsights>(`/api/organizations/${orgId}/insights`, { query: year === undefined ? undefined : { year } }),
  sendActivity: async (orgId: string, seconds: ActivitySeconds): Promise<void> => {
    await request<unknown>(`/api/organizations/${orgId}/insights/activity`, { method: 'POST', body: { seconds } })
  },
  sendEvents: (events: AnalyticsEvent[]): Promise<BatchResult> =>
    request<BatchResult>('/api/analytics/batch', { method: 'POST', body: { events } }),
  sendRating: async (body: RatingRequest): Promise<void> => {
    await request<unknown>('/api/analytics/rating', { method: 'POST', body })
  },
})

export type AnalyticsApi = ReturnType<typeof createAnalyticsApi>
