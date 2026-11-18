/**
 * Calls of the supplier cabinet API (docs/api/06-supplier.md) and of the operator price import
 * (docs/api/08-admin.md) without Nuxt: the composables are thin wrappers, so the bodies, versions
 * and the `Idempotency-Key` rule are unit-tested with the contract fixtures.
 * The operator import upload is synchronous on the backend: the `201` already holds the parse
 * result (NEEDS_MAPPING / READY_FOR_REVIEW / FAILED), so there is no polling here.
 */
import { newIdempotencyKey, type RequestOptions } from './api-client'
import type {
  ArchiveResult,
  BulkOperation,
  ColumnMapping,
  ConfirmActuality,
  ConfirmResult,
  DeliveryTermsInput,
  ImportRow,
  OfferInput,
  OfferListQuery,
  Page,
  PriceImport,
  PublishResult,
  RowPatch,
  RowsQuery,
  SupplierDeliveryTerms,
  SupplierOffer,
  SupplierProfile,
  SupplierProfilePatch,
} from './api-types-supplier'

export type Requester = <T>(url: string, options?: RequestOptions) => Promise<T>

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

export const supplierOffersQuery = (query: OfferListQuery): string => search([
  ['q', query.q?.trim()],
  ['status', query.status],
  ['categoryId', query.categoryId],
  ['needsUpdate', query.needsUpdate],
  ['unmatched', query.unmatched],
  ['page', query.page ?? 0],
  ['size', query.size ?? 20],
  ['sort', query.sort],
])

/** `status` is repeatable on the rows list. */
export const rowsQuery = (query: RowsQuery): string => search([
  ...(query.status ?? []).map((status): [string, string] => ['status', status]),
  ['issue', query.issue],
  ['page', query.page ?? 0],
  ['size', query.size ?? 50],
])

export const createSupplierApi = (request: Requester, organizationId: () => string) => {
  const base = (): string => `/api/organizations/${organizationId()}/supplier`

  return {
    getProfile: (): Promise<SupplierProfile> => request<SupplierProfile>(`${base()}/profile`),
    patchProfile: (patch: SupplierProfilePatch, version: number): Promise<SupplierProfile> =>
      request<SupplierProfile>(`${base()}/profile`, { method: 'PATCH', body: { ...patch, version } }),

    listOffers: (query: OfferListQuery = {}): Promise<Page<SupplierOffer>> =>
      request<Page<SupplierOffer>>(`${base()}/offers${supplierOffersQuery(query)}`),
    getOffer: (offerId: string): Promise<SupplierOffer> => request<SupplierOffer>(`${base()}/offers/${offerId}`),
    createOffer: (input: OfferInput): Promise<SupplierOffer> =>
      request<SupplierOffer>(`${base()}/offers`, { method: 'POST', body: input }),
    patchOffer: (offerId: string, input: Partial<OfferInput>, version: number): Promise<SupplierOffer> =>
      request<SupplierOffer>(`${base()}/offers/${offerId}`, { method: 'PATCH', body: { ...input, version } }),
    publishOffers: (offerIds: string[]): Promise<PublishResult> =>
      request<PublishResult>(`${base()}/offers/publish`, { method: 'POST', body: { offerIds } }),
    archiveOffers: (offerIds: string[]): Promise<ArchiveResult> =>
      request<ArchiveResult>(`${base()}/offers/archive`, { method: 'POST', body: { offerIds } }),
    confirmActuality: (offerIds: string[], confirm: ConfirmActuality = {}): Promise<ConfirmResult> =>
      request<ConfirmResult>(`${base()}/offers/confirm-actuality`, { method: 'POST', body: { offerIds, ...confirm } }),

    getDeliveryTerms: (): Promise<SupplierDeliveryTerms> => request<SupplierDeliveryTerms>(`${base()}/delivery-terms`),
    putDeliveryTerms: (terms: DeliveryTermsInput, version: number): Promise<SupplierDeliveryTerms> =>
      request<SupplierDeliveryTerms>(`${base()}/delivery-terms`, { method: 'PUT', body: { ...terms, version } }),
  }
}

export type SupplierApi = ReturnType<typeof createSupplierApi>

/** Price imports of one supplier for the operator (`/api/admin/suppliers/{supplierId}/price-imports`). */
export const createAdminImportApi = (request: Requester, supplierId: () => string) => {
  const base = (): string => `/api/admin/suppliers/${supplierId()}/price-imports`
  const one = (importId: string): string => `${base()}/${importId}`

  return {
    list: (page = 0, size = 20): Promise<Page<PriceImport>> =>
      request<Page<PriceImport>>(`${base()}${search([['page', page], ['size', size]])}`),
    upload: (file: File): Promise<PriceImport> => {
      const body = new FormData()
      body.append('file', file)
      return request<PriceImport>(base(), { method: 'POST', body })
    },
    get: (importId: string): Promise<PriceImport> => request<PriceImport>(one(importId)),
    putMapping: (importId: string, mapping: ColumnMapping, version: number, sheet?: string | null, headerRow?: number | null): Promise<PriceImport> =>
      request<PriceImport>(`${one(importId)}/mapping`, {
        method: 'PUT',
        body: {
          ...(sheet ? { sheet } : {}),
          ...(headerRow !== null && headerRow !== undefined ? { headerRow } : {}),
          mapping,
          version,
        },
      }),
    rows: (importId: string, query: RowsQuery = {}): Promise<Page<ImportRow>> =>
      request<Page<ImportRow>>(`${one(importId)}/rows${rowsQuery(query)}`),
    patchRow: (importId: string, rowId: string, patch: RowPatch, version: number): Promise<ImportRow> =>
      request<ImportRow>(`${one(importId)}/rows/${rowId}`, { method: 'PATCH', body: { ...patch, version } }),
    bulk: (importId: string, rowIds: string[], operation: BulkOperation): Promise<{ updated: number }> =>
      request<{ updated: number }>(`${one(importId)}/rows/bulk`, { method: 'POST', body: { rowIds, operation } }),
    /**
     * Publishing needs an `Idempotency-Key`. The caller keeps ONE key per publish attempt, so a
     * double click or a retry after a network failure repeats the same request, not a new one.
     */
    publish: (importId: string, version: number, idempotencyKey: string = newIdempotencyKey()): Promise<PriceImport> =>
      request<PriceImport>(`${one(importId)}/publish`, { method: 'POST', body: { version }, idempotencyKey }),
    cancel: async (importId: string): Promise<void> => {
      await request<unknown>(one(importId), { method: 'DELETE' })
    },
  }
}

export type AdminImportApi = ReturnType<typeof createAdminImportApi>
