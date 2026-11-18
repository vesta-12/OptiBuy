/**
 * «Добавить в потребность» (F-PRC-02, C-02): the logic without Nuxt so it is unit-tested with a fake `api`.
 * The need is a DRAFT cart of the café: take the most recent draft of the branch or create one,
 * then add the catalog product with a quantity in the product's base unit. The cart API is
 * docs/api/04-procurement.md; only the few fields used here are typed (the full types belong to F-03).
 * Adding saves a need — it is not an order and picks no supplier.
 */
import { isApiError } from './api-client'
import { buildQuery } from './catalog-api'
import type { MeasureUnit } from './api-types-catalog'

export type ApiCall = <T>(url: string, options?: { method?: string, body?: unknown }) => Promise<T>

type CartLite = { id: string, version: number }
type CartListPage = { items: { id: string }[] }

export type AddToNeedInput = {
  organizationId: string
  branchId: string | null
  productId: string
  /** Quantity in the base unit of the product (the need, not a pack count). */
  quantity: number
  unit: MeasureUnit
}

export type AddToNeedResult
  = | { status: 'ADDED', cartId: string }
  /** The product is already in the need (`409 ITEM_ALREADY_IN_CART`): the user opens the need and changes the quantity there. */
    | { status: 'ALREADY_IN_CART', cartId: string, itemId: string | null }

const cartsUrl = (organizationId: string): string => `/api/organizations/${organizationId}/carts`

/** The newest DRAFT of the branch, or `null`. `GET …/carts?status=DRAFT&sort=updatedAt,desc`. */
export const findLatestDraft = async (api: ApiCall, organizationId: string, branchId: string | null): Promise<string | null> => {
  const query = buildQuery({ status: ['DRAFT'], branchId, sort: 'updatedAt,desc', size: 1 })
  const page = await api<CartListPage>(`${cartsUrl(organizationId)}${query}`)
  return page.items[0]?.id ?? null
}

const itemIdOf = (error: unknown): string | null => {
  if (!isApiError(error)) {
    return null
  }
  const problem = error.problem as unknown as { itemId?: unknown } | null
  return typeof problem?.itemId === 'string' ? problem.itemId : null
}

export const addCatalogProductToNeed = async (api: ApiCall, input: AddToNeedInput): Promise<AddToNeedResult> => {
  const base = cartsUrl(input.organizationId)

  const draftId = await findLatestDraft(api, input.organizationId, input.branchId)
  let cart: CartLite = draftId
    ? await api<CartLite>(`${base}/${draftId}`)
    : await api<CartLite>(base, { method: 'POST', body: input.branchId ? { branchId: input.branchId } : {} })

  const add = (version: number) => api<CartLite>(`${base}/${cart.id}/items`, {
    method: 'POST',
    body: {
      kind: 'CATALOG',
      productId: input.productId,
      quantity: { value: String(input.quantity), unit: input.unit },
      cartVersion: version,
    },
  })

  try {
    try {
      await add(cart.version)
    }
    catch (error) {
      // Somebody changed the need in between: take the fresh version and repeat once.
      if (isApiError(error) && error.status === 409 && error.code === 'CONCURRENT_MODIFICATION') {
        cart = await api<CartLite>(`${base}/${cart.id}`)
        await add(cart.version)
      }
      else {
        throw error
      }
    }
  }
  catch (error) {
    if (isApiError(error) && error.status === 409 && error.code === 'ITEM_ALREADY_IN_CART') {
      return { status: 'ALREADY_IN_CART', cartId: cart.id, itemId: itemIdOf(error) }
    }
    throw error
  }
  return { status: 'ADDED', cartId: cart.id }
}
