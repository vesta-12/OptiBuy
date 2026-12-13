/**
 * Calls of the admin panel (docs/api/12-platform-admin.md, D-42) without Nuxt: applications, accounts, suppliers,
 * products, offers, settings and the journal. The composable `useAdminApi` is a thin wrapper, so the URLs, bodies
 * and queries are unit-tested.
 */
import type {
  AccountPatch, AdminAccount, AdminAccountDetails, AdminAccountsQuery, AdminApplication, AdminApplicationsQuery,
  AdminAuditQuery, AdminOffer, AdminOffersQuery, AdminOrganization, AdminProductInput, AdminProductPatch,
  AdminSettings, AdminSupplier, AdminSuppliersQuery, ApproveApplicationInput, AuditEntry, CreateAccountInput,
  CreatedAccount, OfferPatch, SupplierPatch,
} from './api-types-admin-platform'
import type { AdminProduct, AdminProductsQuery } from './api-types-admin'
import type { Page } from './api-types-supplier'
import { adminProductsQuery, createAdminProductApi, type Requester } from './product-api'

type Param = [string, string | number | boolean | undefined | null]

/** `false` is a real filter value here (`blocked=false`), so only empty values are dropped. */
export const queryString = (params: Param[]): string => {
  const query = new URLSearchParams()
  for (const [key, value] of params) {
    if (value !== undefined && value !== null && value !== '') {
      query.append(key, String(value))
    }
  }
  const text = query.toString()
  return text ? `?${text}` : ''
}

const paging = (query: { page?: number, size?: number }): Param[] => [['page', query.page ?? 0], ['size', query.size ?? 20]]

export const adminApplicationsQuery = (q: AdminApplicationsQuery): string =>
  queryString([['status', q.status], ['clientType', q.clientType], ['q', q.q?.trim()], ...paging(q)])
export const adminAccountsQuery = (q: AdminAccountsQuery): string =>
  queryString([['q', q.q?.trim()], ['kind', q.kind], ['blocked', q.blocked], ['sort', q.sort], ...paging(q)])
export const adminSuppliersQuery = (q: AdminSuppliersQuery): string =>
  queryString([['q', q.q?.trim()], ['published', q.published], ['demo', q.demo], ['organizationId', q.organizationId], ['sort', q.sort], ...paging(q)])
export const adminOffersQuery = (q: AdminOffersQuery): string =>
  queryString([['q', q.q?.trim()], ['supplierId', q.supplierId], ['productId', q.productId], ['status', q.status], ['problem', q.problem], ['sort', q.sort], ...paging(q)])
export const adminAuditQuery = (q: AdminAuditQuery): string =>
  queryString([['entityType', q.entityType], ['entityId', q.entityId], ['actorId', q.actorId], ...paging(q)])

const post = <T>(request: Requester, url: string, body?: unknown): Promise<T> =>
  request<T>(url, body === undefined ? { method: 'POST' } : { method: 'POST', body })

export const createAdminApi = (request: Requester) => {
  const moderation = createAdminProductApi(request)
  return {
    applications: {
      list: (q: AdminApplicationsQuery = {}) => request<Page<AdminApplication>>(`/api/admin/applications${adminApplicationsQuery(q)}`),
      get: (id: string) => request<AdminApplication>(`/api/admin/applications/${id}`),
      approve: (id: string, input: ApproveApplicationInput) => post<CreatedAccount>(request, `/api/admin/applications/${id}/approve`, input),
      reject: (id: string, reason: string | undefined, version: number) =>
        post<AdminApplication>(request, `/api/admin/applications/${id}/reject`, reason ? { reason, version } : { version }),
      reopen: (id: string, version: number) => post<AdminApplication>(request, `/api/admin/applications/${id}/reopen`, { version }),
    },
    accounts: {
      list: (q: AdminAccountsQuery = {}) => request<Page<AdminAccount>>(`/api/admin/accounts${adminAccountsQuery(q)}`),
      get: (id: string) => request<AdminAccountDetails>(`/api/admin/accounts/${id}`),
      create: (input: CreateAccountInput) => post<CreatedAccount>(request, '/api/admin/accounts', input),
      update: (id: string, patch: AccountPatch) => request<AdminAccount>(`/api/admin/accounts/${id}`, { method: 'PATCH', body: patch }),
      block: (id: string, reason?: string) => post<AdminAccount>(request, `/api/admin/accounts/${id}/block`, reason ? { reason } : {}),
      unblock: (id: string) => post<AdminAccount>(request, `/api/admin/accounts/${id}/unblock`),
      resetPassword: (id: string) => post<{ temporaryPassword: string }>(request, `/api/admin/accounts/${id}/reset-password`),
    },
    organizations: {
      rename: (id: string, name: string, version: number) =>
        request<AdminOrganization>(`/api/admin/organizations/${id}`, { method: 'PATCH', body: { name, version } }),
    },
    suppliers: {
      list: (q: AdminSuppliersQuery = {}) => request<Page<AdminSupplier>>(`/api/admin/suppliers${adminSuppliersQuery(q)}`),
      get: (id: string) => request<AdminSupplier>(`/api/admin/suppliers/${id}`),
      update: (id: string, patch: SupplierPatch) => request<AdminSupplier>(`/api/admin/suppliers/${id}`, { method: 'PATCH', body: patch }),
      publish: (id: string) => post<AdminSupplier>(request, `/api/admin/suppliers/${id}/publish`),
      hide: (id: string) => post<AdminSupplier>(request, `/api/admin/suppliers/${id}/hide`),
    },
    products: {
      ...moderation,
      list: (q: AdminProductsQuery = {}) => request<Page<AdminProduct>>(`/api/admin/products${adminProductsQuery(q)}`),
      get: (id: string) => request<AdminProduct>(`/api/admin/products/${id}`),
      create: (input: AdminProductInput) => post<AdminProduct>(request, '/api/admin/products', input),
      update: (id: string, patch: AdminProductPatch) => request<AdminProduct>(`/api/admin/products/${id}`, { method: 'PATCH', body: patch }),
      uploadImage: (id: string, file: File) => {
        const body = new FormData()
        body.append('file', file)
        return request<AdminProduct>(`/api/admin/products/${id}/image`, { method: 'POST', body })
      },
      archive: (id: string) => post<AdminProduct>(request, `/api/admin/products/${id}/archive`),
      restore: (id: string) => post<AdminProduct>(request, `/api/admin/products/${id}/restore`),
    },
    offers: {
      list: (q: AdminOffersQuery = {}) => request<Page<AdminOffer>>(`/api/admin/offers${adminOffersQuery(q)}`),
      get: (id: string) => request<AdminOffer>(`/api/admin/offers/${id}`),
      update: (id: string, patch: OfferPatch) => request<AdminOffer>(`/api/admin/offers/${id}`, { method: 'PATCH', body: patch }),
      archive: (id: string) => post<AdminOffer>(request, `/api/admin/offers/${id}/archive`),
      publish: (id: string) => post<AdminOffer>(request, `/api/admin/offers/${id}/publish`),
    },
    settings: {
      get: () => request<AdminSettings>('/api/admin/settings'),
      update: (showDemoData: boolean, version: number) =>
        request<AdminSettings>('/api/admin/settings', { method: 'PUT', body: { showDemoData, version } }),
    },
    audit: {
      list: (q: AdminAuditQuery = {}) => request<Page<AuditEntry>>(`/api/admin/audit-log${adminAuditQuery(q)}`),
    },
  }
}

export type AdminApi = ReturnType<typeof createAdminApi>

/** The sign-in address and the message the operator sends to the client together with the one-time password. */
export const credentialsMessage = (input: { siteUrl: string, login: string, password: string, template: (vars: { url: string, login: string, password: string }) => string }): string =>
  input.template({ url: `${input.siteUrl.replace(/\/+$/, '')}/auth/login`, login: input.login, password: input.password })

/** `https://tel/WhatsApp` links of a phone like `+77011234567`. */
export const telHref = (phone: string): string => `tel:${phone.replace(/[^\d+]/g, '')}`
export const whatsappHref = (phone: string): string => `https://wa.me/${phone.replace(/\D/g, '')}`

/* ------------------------------------------------------------------ merge several products into one */

export type MergeItemResult
  = | { productId: string, ok: true, movedOffers: number }
    | { productId: string, ok: false, code: string, status: number }

type MergeFn = (productId: string, intoProductId: string, version: number, allowBrandMismatch?: boolean) => Promise<{ movedOffers: number }>

/**
 * Merges the selected products into the chosen one, one request at a time (each carries the version of its own source).
 * A failed item does not stop the rest: the operator sees the result per product. Brands: `allowBrandMismatch` is
 * sent only when the operator confirmed it.
 */
export const mergeProducts = async (
  merge: MergeFn,
  target: { id: string },
  sources: { id: string, version: number }[],
  options: { allowBrandMismatch: boolean, onProgress?: (done: number, total: number) => void },
  toError: (error: unknown) => { code: string, status: number },
): Promise<MergeItemResult[]> => {
  const results: MergeItemResult[] = []
  for (const source of sources.filter(item => item.id !== target.id)) {
    try {
      const done = await merge(source.id, target.id, source.version, options.allowBrandMismatch)
      results.push({ productId: source.id, ok: true, movedOffers: done.movedOffers })
    }
    catch (raised) {
      const { code, status } = toError(raised)
      results.push({ productId: source.id, ok: false, code, status })
    }
    options.onProgress?.(results.length, sources.length)
  }
  return results
}

/** Brands of the selection differ (D-34 comparison): the operator must confirm explicitly. */
export const brandsDiffer = (
  products: { brand: string | null }[],
  same: (left?: string | null, right?: string | null) => boolean,
): boolean => products.some(item => !same(item.brand, products[0]?.brand))

export const unitsDiffer = (products: { baseUnit: string }[]): boolean =>
  products.some(item => item.baseUnit !== products[0]?.baseUnit)
