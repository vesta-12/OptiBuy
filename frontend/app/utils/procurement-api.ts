/**
 * Calls of the procurement API (docs/api/04-procurement.md) without Nuxt: the composables
 * (`useCarts`, `useCart`, `useCalculation`, `useCheckout`) are thin wrappers, so the version
 * handling, the 409 reaction and the `Idempotency-Key` rules are unit-tested with fixtures.
 */
import { isApiError, newIdempotencyKey, type RequestOptions } from './api-client'
import type {
  Calculation,
  Cart,
  CartConstraints,
  CartItemPatch,
  CartPatch,
  CartStatus,
  CartSummary,
  CheckoutRequest,
  NewCart,
  NewCartItem,
  Page,
  ProductPick,
  PurchaseRef,
  SupplierPick,
} from './api-types-procurement'

export type Requester = <T>(url: string, options?: RequestOptions) => Promise<T>

export type CartListQuery = {
  status?: CartStatus[]
  branchId?: string
  page?: number
  size?: number
  sort?: 'updatedAt,desc' | 'createdAt'
}

export const createProcurementApi = (request: Requester, organizationId: () => string) => {
  const base = (): string => `/api/organizations/${organizationId()}`
  const cartUrl = (cartId: string): string => `${base()}/carts/${cartId}`

  return {
    listCarts: (query: CartListQuery = {}): Promise<Page<CartSummary>> => {
      // `status` is repeatable: the query string is built here because the fetcher takes a flat record.
      const params = new URLSearchParams()
      query.status?.forEach(status => params.append('status', status))
      if (query.branchId) {
        params.set('branchId', query.branchId)
      }
      params.set('page', String(query.page ?? 0))
      params.set('size', String(query.size ?? 20))
      params.set('sort', query.sort ?? 'updatedAt,desc')
      return request<Page<CartSummary>>(`${base()}/carts?${params.toString()}`)
    },
    createCart: (body: NewCart): Promise<Cart> => request<Cart>(`${base()}/carts`, { method: 'POST', body }),
    getCart: (cartId: string): Promise<Cart> => request<Cart>(cartUrl(cartId)),
    patchCart: (cartId: string, patch: CartPatch, version: number): Promise<Cart> =>
      request<Cart>(cartUrl(cartId), { method: 'PATCH', body: { ...patch, version } }),
    putConstraints: (cartId: string, constraints: CartConstraints, version: number): Promise<Cart> =>
      request<Cart>(`${cartUrl(cartId)}/constraints`, { method: 'PUT', body: { ...constraints, version } }),
    deleteCart: async (cartId: string): Promise<void> => {
      await request<unknown>(cartUrl(cartId), { method: 'DELETE' })
    },
    addItem: (cartId: string, item: NewCartItem, cartVersion: number): Promise<Cart> =>
      request<Cart>(`${cartUrl(cartId)}/items`, { method: 'POST', body: { ...item, cartVersion } }),
    patchItem: (cartId: string, itemId: string, patch: CartItemPatch, cartVersion: number): Promise<Cart> =>
      request<Cart>(`${cartUrl(cartId)}/items/${itemId}`, { method: 'PATCH', body: { ...patch, cartVersion } }),
    removeItem: (cartId: string, itemId: string, cartVersion: number): Promise<Cart> =>
      request<Cart>(`${cartUrl(cartId)}/items/${itemId}`, { method: 'DELETE', query: { cartVersion } }),

    runCalculation: (cartId: string, cartVersion: number): Promise<Calculation> =>
      request<Calculation>(`${cartUrl(cartId)}/calculations`, { method: 'POST', body: { cartVersion } }),
    /** `null` when the cart was never calculated (the API answers 404). */
    latestCalculation: async (cartId: string): Promise<Calculation | null> => {
      try {
        return await request<Calculation>(`${cartUrl(cartId)}/calculations/latest`)
      }
      catch (error) {
        if (isApiError(error) && error.status === 404) {
          return null
        }
        throw error
      }
    },
    getCalculation: (cartId: string, calculationId: string): Promise<Calculation> =>
      request<Calculation>(`${cartUrl(cartId)}/calculations/${calculationId}`),

    checkout: (cartId: string, body: CheckoutRequest, idempotencyKey: string): Promise<PurchaseRef> =>
      request<PurchaseRef>(`${cartUrl(cartId)}/checkout`, { method: 'POST', body, idempotencyKey }),

    searchProducts: (q: string, size = 8): Promise<Page<ProductPick>> =>
      request<Page<ProductPick>>(`${base()}/catalog/products`, { query: { q, size } }),
    listSuppliers: (): Promise<Page<SupplierPick>> =>
      request<Page<SupplierPick>>(`${base()}/catalog/suppliers`, { query: { size: 100, sort: 'name' } }),
  }
}

export type ProcurementApi = ReturnType<typeof createProcurementApi>

// ---------------------------------------------------------------------------------------------
// Version handling
// ---------------------------------------------------------------------------------------------

export type CartMutatorDeps = {
  getCart: () => Cart | null
  setCart: (cart: Cart) => void
  /** Re-reads the cart from the server after a conflict. */
  reload: () => Promise<void>
  /** Tells the user that somebody changed the need in the meantime. */
  onConflict: () => void
}

/**
 * Every change of the need carries the version the client saw, and the answer is the whole new `Cart`
 * (the single source of truth). Changes go through one queue and read the version at send time, so two
 * quick edits do not conflict with each other. `409 CONCURRENT_MODIFICATION` means somebody else changed
 * the need: reload it, tell the user and resolve with `null`; the edit is not retried silently.
 */
export const createCartMutator = ({ getCart, setCart, reload, onConflict }: CartMutatorDeps) => {
  let tail: Promise<unknown> = Promise.resolve()

  const mutate = (call: (cart: Cart) => Promise<Cart>): Promise<Cart | null> => {
    const run = async (): Promise<Cart | null> => {
      const current = getCart()
      if (!current) {
        return null
      }
      try {
        const next = await call(current)
        setCart(next)
        return next
      }
      catch (error) {
        if (isApiError(error) && error.code === 'CONCURRENT_MODIFICATION') {
          await reload()
          onConflict()
          return null
        }
        throw error
      }
    }
    const result = tail.then(run, run)
    tail = result.catch(() => undefined)
    return result
  }

  /** Resolves when every queued change has been answered; a calculation must wait for it. */
  const settle = (): Promise<unknown> => tail

  return { mutate, settle }
}

// ---------------------------------------------------------------------------------------------
// Checkout: one Idempotency-Key per attempt
// ---------------------------------------------------------------------------------------------

/** Outcomes after which the same attempt can be repeated with the same key (the server stored nothing or the answer). */
const isRetryable = (error: unknown): boolean =>
  isApiError(error) && (error.status === 0 || error.status >= 500 || error.code === 'CONCURRENT_MODIFICATION')

/**
 * The key is generated once per attempt and reused only when the very same request is repeated after a
 * network failure or a 5xx (the server then returns the stored answer instead of a second purchase).
 * After a success or a definite refusal (RECALCULATION_REQUIRED, OFFERS_CHANGED, …) the next click is a new attempt.
 */
export const createCheckoutAttempt = (generateKey: () => string = newIdempotencyKey) => {
  let pending: { key: string, signature: string } | null = null

  const submit = async (api: Pick<ProcurementApi, 'checkout'>, cartId: string, body: CheckoutRequest): Promise<PurchaseRef> => {
    const signature = `${cartId}|${JSON.stringify(body)}`
    if (!pending || pending.signature !== signature) {
      pending = { key: generateKey(), signature }
    }
    const { key } = pending
    try {
      const purchase = await api.checkout(cartId, body, key)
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
