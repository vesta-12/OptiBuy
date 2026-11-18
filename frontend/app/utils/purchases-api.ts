/**
 * Calls of the purchase API (docs/api/04-procurement.md, «Закупка и запросы поставщикам») without Nuxt:
 * the composables are thin wrappers, so the URLs, bodies and version rules are unit-tested with fixtures.
 * None of these calls sends anything to a supplier: marks are the user's own notes (C-11).
 */
import type { RequestOptions } from './api-client'
import type { Cart, Page } from './api-types-procurement'
import type {
  MarkBody,
  OpenItemRequest,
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
      params.set('sort', 'createdAt,desc')
      return request<Page<PurchaseSummary>>(`${base()}/purchases?${params.toString()}`)
    },
    get: (purchaseId: string): Promise<Purchase> => request<Purchase>(purchaseUrl(purchaseId)),

    putRequestText: (purchaseId: string, subOrderId: string, text: string, version: number): Promise<SubOrder> =>
      request<SubOrder>(`${subOrderUrl(purchaseId, subOrderId)}/request-text`, { method: 'PUT', body: { text, version } }),
    resetRequestText: (purchaseId: string, subOrderId: string): Promise<SubOrder> =>
      request<SubOrder>(`${subOrderUrl(purchaseId, subOrderId)}/request-text/reset`, { method: 'POST' }),

    mark: (purchaseId: string, subOrderId: string, body: MarkBody): Promise<SubOrder> =>
      request<SubOrder>(`${subOrderUrl(purchaseId, subOrderId)}/marks`, { method: 'POST', body }),

    /** A NEW draft: the need and the constraints, never the old prices or confirmations. */
    repeat: (purchaseId: string, branchId?: string | null): Promise<Cart> =>
      request<Cart>(`${purchaseUrl(purchaseId)}/repeat`, { method: 'POST', body: branchId ? { branchId } : {} }),
    /** A NEW draft with the terms the user reported, for a recalculation. */
    revise: (purchaseId: string): Promise<Cart> =>
      request<Cart>(`${purchaseUrl(purchaseId)}/revise`, { method: 'POST' }),

    openItemRequest: (cartId: string, itemId: string, supplierId: string): Promise<OpenItemRequest> =>
      request<OpenItemRequest>(`${base()}/carts/${cartId}/items/${itemId}/request-text`, { query: { supplierId } }),
  }
}

export type PurchasesApi = ReturnType<typeof createPurchasesApi>
