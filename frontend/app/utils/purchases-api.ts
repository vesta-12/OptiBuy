/**
 * Calls of the purchase API (docs/api/04-procurement.md, «Закупка и запросы поставщикам») without Nuxt:
 * the composables are thin wrappers, so the URLs, bodies and version rules are unit-tested with fixtures.
 * None of these calls sends anything to a supplier: marks are the user's own notes (C-11).
 */
import type { RequestOptions } from './api-client'
import type { Page, RepeatResult } from './api-types-procurement'
import type {
  MarkBody,
  Purchase,
  PurchaseSummary,
  SubOrderStatus,
  SubOrder,
} from './api-types-purchases'

export type PurchasesRequester = <T>(url: string, options?: RequestOptions) => Promise<T>

export type PurchaseListQuery = {
  branchId?: string
  supplierId?: string
  status?: SubOrderStatus[]
  /** ISO dates (`YYYY-MM-DD`). */
  from?: string
  to?: string
  /** Only saved carts («Сохранённые»). */
  saved?: boolean
  /** Search in the title of a saved cart. */
  q?: string
  sort?: 'createdAt,desc' | 'savedAt,desc'
  page?: number
  size?: number
}

export const createPurchasesApi = (request: PurchasesRequester, organizationId: () => string) => {
  const base = (): string => `/api/organizations/${organizationId()}`
  const purchaseUrl = (purchaseId: string): string => `${base()}/purchases/${purchaseId}`
  const subOrderUrl = (purchaseId: string, subOrderId: string): string => `${purchaseUrl(purchaseId)}/sub-orders/${subOrderId}`

  return {
    list: (query: PurchaseListQuery = {}): Promise<Page<PurchaseSummary>> => {
      // `status` is repeatable: the query string is built here because the fetcher takes a flat record.
      const params = new URLSearchParams()
      if (query.branchId) {
        params.set('branchId', query.branchId)
      }
      if (query.supplierId) {
        params.set('supplierId', query.supplierId)
      }
      query.status?.forEach(status => params.append('status', status))
      if (query.from) {
        params.set('from', query.from)
      }
      if (query.to) {
        params.set('to', query.to)
      }
      params.set('page', String(query.page ?? 0))
      params.set('size', String(query.size ?? 20))
      if (query.saved) {
        params.set('saved', 'true')
      }
      if (query.q) {
        params.set('q', query.q)
      }
      params.set('sort', query.sort ?? 'createdAt,desc')
      return request<Page<PurchaseSummary>>(`${base()}/purchases?${params.toString()}`)
    },
    get: (purchaseId: string): Promise<Purchase> => request<Purchase>(purchaseUrl(purchaseId)),

    putRequestText: (purchaseId: string, subOrderId: string, text: string, version: number): Promise<SubOrder> =>
      request<SubOrder>(`${subOrderUrl(purchaseId, subOrderId)}/request-text`, { method: 'PUT', body: { text, version } }),
    resetRequestText: (purchaseId: string, subOrderId: string): Promise<SubOrder> =>
      request<SubOrder>(`${subOrderUrl(purchaseId, subOrderId)}/request-text/reset`, { method: 'POST' }),

    mark: (purchaseId: string, subOrderId: string, body: MarkBody): Promise<SubOrder> =>
      request<SubOrder>(`${subOrderUrl(purchaseId, subOrderId)}/marks`, { method: 'POST', body }),

    /** Puts the lines of the purchase into the active cart of the branch at CURRENT prices (D-33). */
    repeat: (purchaseId: string, branchId?: string | null): Promise<RepeatResult> =>
      request<RepeatResult>(`${purchaseUrl(purchaseId)}/repeat`, { method: 'POST', body: branchId ? { branchId } : {} }),
    /** Saves the purchase under a title, or renames the saved one (1–80 characters). */
    save: (purchaseId: string, title: string): Promise<Purchase> =>
      request<Purchase>(`${purchaseUrl(purchaseId)}/saved`, { method: 'PUT', body: { title } }),
    unsave: (purchaseId: string): Promise<Purchase> =>
      request<Purchase>(`${purchaseUrl(purchaseId)}/saved`, { method: 'DELETE' }),
  }
}

export type PurchasesApi = ReturnType<typeof createPurchasesApi>
