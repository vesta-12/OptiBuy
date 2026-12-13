/**
 * Calls of the D-32 flow without Nuxt (the composables are thin wrappers, so the bodies and queries
 * are unit-tested): product search and creation by the supplier (docs/api/06-supplier.md), the photo
 * upload (docs/api/07-files.md) and the operator moderation queue (docs/api/08-admin.md).
 */
import type { RequestOptions } from './api-client'
import type { AdminProduct, AdminProductsQuery, ProductMergeResult } from './api-types-admin'
import type { FileRef, Page, SupplierProductPick, SupplierProductPickQuery, SupplierProductInput } from './api-types-supplier'
import type { ProductDetail } from './api-types-catalog'

export type Requester = <T>(url: string, options?: RequestOptions) => Promise<T>

export const SEARCH_MIN_CHARS = 2
export const SEARCH_SIZE = 8

const search = (params: [string, string | number | boolean | undefined | null][]): string => {
  const query = new URLSearchParams()
  for (const [key, value] of params) {
    if (value !== undefined && value !== null && value !== '' && value !== false) {
      query.append(key, String(value))
    }
  }
  const text = query.toString()
  return text ? `?${text}` : ''
}

export const productSearchQuery = (query: SupplierProductPickQuery): string => search([
  ['q', query.q.trim()],
  ['categoryId', query.categoryId],
  ['size', query.size ?? SEARCH_SIZE],
])

export const adminProductsQuery = (query: AdminProductsQuery): string => search([
  ['q', query.q?.trim()],
  ['categoryId', query.categoryId],
  ['reviewStatus', query.reviewStatus],
  ['originKind', query.originKind],
  ['archived', query.archived],
  ['page', query.page ?? 0],
  ['size', query.size ?? 20],
  ['sort', query.sort],
])

/** Search, creation and photo upload of a supplier organization. */
export const createSupplierProductApi = (request: Requester, organizationId: () => string) => {
  const org = (): string => `/api/organizations/${organizationId()}`

  return {
    search: (query: SupplierProductPickQuery): Promise<SupplierProductPick[]> =>
      request<SupplierProductPick[]>(`${org()}/supplier/products/search${productSearchQuery(query)}`),
    create: (input: SupplierProductInput): Promise<ProductDetail> =>
      request<ProductDetail>(`${org()}/supplier/products`, { method: 'POST', body: input }),
    /** Multipart: `file` and `purpose`. The CSRF header is added by the client; the browser sets the boundary. */
    uploadProductImage: (file: File): Promise<FileRef> => {
      const body = new FormData()
      body.append('file', file)
      body.append('purpose', 'PRODUCT_IMAGE')
      return request<FileRef>(`${org()}/files`, { method: 'POST', body })
    },
  }
}

export type SupplierProductApi = ReturnType<typeof createSupplierProductApi>

/** The new product as the picker shows it. */
export const pickFromDetail = (product: ProductDetail): SupplierProductPick => ({
  id: product.id,
  name: product.name,
  displayName: product.displayName,
  brand: product.brand,
  categoryId: product.categoryId,
  baseUnit: product.baseUnit,
  imageUrl: product.imageUrl,
  reviewStatus: product.reviewStatus,
})

/** The operator moderation of products (`/api/admin/products`). */
export const createAdminProductApi = (request: Requester) => ({
  list: (query: AdminProductsQuery = {}): Promise<Page<AdminProduct>> =>
    request<Page<AdminProduct>>(`/api/admin/products${adminProductsQuery(query)}`),
  verify: (productId: string): Promise<AdminProduct> =>
    request<AdminProduct>(`/api/admin/products/${productId}/verify`, { method: 'POST' }),
  /** `version` is the version of the SOURCE product (the one that disappears). */
  merge: (productId: string, intoProductId: string, version: number, allowBrandMismatch = false): Promise<ProductMergeResult> =>
    request<ProductMergeResult>(`/api/admin/products/${productId}/merge`, {
      method: 'POST',
      body: allowBrandMismatch ? { intoProductId, version, allowBrandMismatch: true } : { intoProductId, version },
    }),
})

export type AdminProductApi = ReturnType<typeof createAdminProductApi>
