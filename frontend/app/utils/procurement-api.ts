/**
 * Calls of the procurement API (docs/api/04-procurement.md, D-33) without Nuxt: the branch cart,
 * the checkout preview and checkout. The composables are thin wrappers, so URLs, bodies and the
 * `Idempotency-Key` rules are unit-tested with fixtures.
 */
import { isApiError, newIdempotencyKey, type RequestOptions } from './api-client'
import type {
  Cart,
  CheckoutOptions,
  CheckoutPreview,
  CheckoutRequest,
  Page,
  PurchaseRef,
  SupplierPick,
} from './api-types-procurement'

export type Requester = <T>(url: string, options?: RequestOptions) => Promise<T>

export const createProcurementApi = (request: Requester, organizationId: () => string) => {
  const base = (): string => `/api/organizations/${organizationId()}`
  const cartUrl = (): string => `${base()}/cart`

  return {
    getCart: (branchId: string): Promise<Cart> => request<Cart>(cartUrl(), { query: { branchId } }),
    /**
     * Adds the offer or sets its quantity; `0` removes the line. `locked` («Только этот товар», D-35) is sent
     * only when given — the server keeps the current value otherwise. The answer is the whole cart.
     */
    setLine: (branchId: string, offerId: string, quantity: string, locked?: boolean): Promise<Cart> =>
      request<Cart>(`${cartUrl()}/lines/${offerId}`, {
        method: 'PUT',
        query: { branchId },
        body: locked === undefined ? { quantity } : { quantity, locked },
      }),
    removeLine: (branchId: string, offerId: string): Promise<Cart> =>
      request<Cart>(`${cartUrl()}/lines/${offerId}`, { method: 'DELETE', query: { branchId } }),
    /** D-38: the «Самовывоз» switch of one supplier group; the answer is the whole cart (409 `PICKUP_NOT_AVAILABLE`). */
    setPickup: (branchId: string, supplierId: string, pickup: boolean): Promise<Cart> =>
      request<Cart>(`${cartUrl()}/suppliers/${supplierId}/pickup`, { method: 'PUT', query: { branchId }, body: { pickup } }),
    clearCart: (branchId: string): Promise<Cart> => request<Cart>(cartUrl(), { method: 'DELETE', query: { branchId } }),

    /** The calculation runs on the server (D-35) with the given conditions; no body = all conditions off. */
    checkoutPreview: (branchId: string, options?: CheckoutOptions): Promise<CheckoutPreview> =>
      request<CheckoutPreview>(`${cartUrl()}/checkout-preview`, options
        ? { method: 'POST', query: { branchId }, body: options }
        : { method: 'POST', query: { branchId } }),
    checkout: (branchId: string, body: CheckoutRequest, idempotencyKey: string): Promise<PurchaseRef> =>
      request<PurchaseRef>(`${cartUrl()}/checkout`, { method: 'POST', query: { branchId }, body, idempotencyKey }),

    listSuppliers: (): Promise<Page<SupplierPick>> =>
      request<Page<SupplierPick>>(`${base()}/catalog/suppliers`, { query: { size: 100, sort: 'name' } }),
  }
}

export type ProcurementApi = ReturnType<typeof createProcurementApi>

// ---------------------------------------------------------------------------------------------
// Checkout: one Idempotency-Key per attempt
// ---------------------------------------------------------------------------------------------

/** Outcomes after which the same attempt can be repeated with the same key (the server stored nothing or the answer). */
const isRetryable = (error: unknown): boolean =>
  isApiError(error) && (error.status === 0 || error.status >= 500)

/**
 * The key is generated once per attempt and reused only when the very same request is repeated after a
 * network failure or a 5xx (the server then returns the stored answer instead of a second purchase).
 * After a success or a definite refusal (OFFERS_CHANGED, …) the next click is a new attempt.
 */
export const createCheckoutAttempt = (generateKey: () => string = newIdempotencyKey) => {
  let pending: { key: string, signature: string } | null = null

  const submit = async (api: Pick<ProcurementApi, 'checkout'>, branchId: string, body: CheckoutRequest): Promise<PurchaseRef> => {
    const signature = `${branchId}|${JSON.stringify(body)}`
    if (!pending || pending.signature !== signature) {
      pending = { key: generateKey(), signature }
    }
    const { key } = pending
    try {
      const purchase = await api.checkout(branchId, body, key)
      pending = null
      return purchase
    }
    catch (error) {
      if (!isRetryable(error)) {
        pending = null
      }
      throw error
    }
  }

  const reset = (): void => {
    pending = null
  }

  return { submit, reset }
}
