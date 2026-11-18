/**
 * Types of the supplier cabinet API (docs/api/06-supplier.md) and of the operator price import
 * (docs/api/08-admin.md). Unknown values stay `null` / `UNKNOWN`: an unknown price is never 0,
 * unknown delivery is never free (docs/api/README.md, AGENTS.md).
 */
import type {
  Availability,
  Contact,
  DeliveryCostRule,
  Instant,
  LocalDate,
  MinimumOrder,
  Money,
  Offer,
  OfferMatchStatus,
  OfferPackSpec,
  Price,
  Weekday,
} from './api-types-catalog'
import type { Uuid } from './api-types'

export type { Page } from './api-types-catalog'

export type LocalizedText = { ru: string, kk: string | null }
export type FileRef = {
  id: Uuid
  name: string
  contentType: string
  size: number
  purpose: string
  status: string
  uploadedAt: Instant
}
export type UserRef = { id: Uuid, displayName: string }

/* ------------------------------------------------------------------ profile */

export type SupplierProfile = {
  organizationId: Uuid
  description: LocalizedText | null
  categoryIds: Uuid[]
  contacts: Contact[]
  logo: FileRef | null
  publishedAt: Instant | null
  updatedAt: Instant
  version: number
}

/** PATCH body: a field that is not sent stays; `description: null` clears the text. Logo upload is deferred. */
export type SupplierProfilePatch = {
  description?: LocalizedText | null
  categoryIds?: Uuid[]
  contacts?: Contact[]
}

/* ------------------------------------------------------------------ offers */

export type OfferStatus = 'DRAFT' | 'PUBLISHED' | 'ARCHIVED'
export type MatchReview = 'AUTO' | 'PENDING_REVIEW' | 'CONFIRMED'
export type PublishRejectCode = 'PRICE_BASIS_MISSING' | 'PACK_INVALID' | 'CATEGORY_REQUIRED' | 'NOT_VERIFIED'

export type SupplierOffer = Omit<Offer, 'supplier' | 'zoneCoverage' | 'visibility'> & {
  status: OfferStatus
  sku: string | null
  categoryId: Uuid | null
  matchReview: MatchReview
  missingDocuments: string[]
  version: number
}

export type OfferInput = {
  title: string
  sku: string | null
  brand: string | null
  categoryId: Uuid | null
  productId?: Uuid | null
  pack: OfferPackSpec
  price: Price
  priceValidUntil: LocalDate | null
  availability: Availability
}

export type OfferListQuery = {
  q?: string
  status?: OfferStatus
  categoryId?: string
  needsUpdate?: boolean
  unmatched?: boolean
  page?: number
  size?: number
  sort?: 'title' | 'priceUpdatedAt' | 'status'
}

export type PublishResult = { published: Uuid[], rejected: { offerId: Uuid, code: PublishRejectCode | string }[] }
export type ArchiveResult = { archived: Uuid[] }
export type ConfirmResult = { confirmed: Uuid[] }
export type ConfirmActuality = { availability?: Availability, priceValidUntil?: LocalDate }

/* ------------------------------------------------------------------ delivery */

export type SupplierZoneTerms = {
  zoneId: Uuid
  zoneName?: string
  cost: DeliveryCostRule
  leadTimeDays: number | null
  deliveryDays: Weekday[] | null
  cutoffTime: string | null
}

export type SupplierDeliveryTerms = {
  zones: SupplierZoneTerms[]
  minimumOrder: MinimumOrder
  notes: LocalizedText | null
  updatedAt: Instant | null
  version: number
}

export type DeliveryTermsInput = {
  zones: SupplierZoneTerms[]
  minimumOrder: MinimumOrder
  notes: LocalizedText | null
}

/* ------------------------------------------------------------------ price import */

export type ImportStatus = 'UPLOADED' | 'PARSING' | 'NEEDS_MAPPING' | 'READY_FOR_REVIEW' | 'PUBLISHING' | 'PUBLISHED' | 'FAILED' | 'CANCELLED'
export type ColumnMapping = {
  title: number
  sku?: number
  brand?: number
  category?: number
  packText?: number
  packKind?: number
  innerCount?: number
  contentValue?: number
  contentUnit?: number
  price: number
  pricePer?: number | { fixed: string }
  availability?: number
  attributes?: { key: string, column: number }[]
}
export type ImportColumn = { index: number, header: string, samples: string[] }
export type ImportStats = { total: number, valid: number, warnings: number, errors: number, excluded: number, published: number }

export type PriceImport = {
  id: Uuid
  target: 'SUPPLIER_PUBLIC' | 'CAFE_PRIVATE'
  status: ImportStatus
  file: FileRef
  sheets: string[]
  sheet: string | null
  headerRow: number | null
  columns: ImportColumn[]
  mapping: ColumnMapping | null
  stats: ImportStats
  failure: { code: string, message: string } | null
  createdBy: UserRef
  createdAt: Instant
  publishedAt: Instant | null
  version: number
}

export type RowIssueCode
  = | 'PRICE_MISSING' | 'PRICE_NOT_NUMBER' | 'PRICE_BASIS_AMBIGUOUS'
    | 'PACK_UNPARSED' | 'UNIT_UNKNOWN' | 'CATEGORY_UNKNOWN'
    | 'DUPLICATE_ROW' | 'MATCH_UNCERTAIN' | 'VALUE_SUSPICIOUS'
export type RowStatus = 'VALID' | 'WARNING' | 'ERROR' | 'EXCLUDED'

export type ImportRow = {
  id: Uuid
  rowNumber: number
  raw: Record<string, string>
  parsed: {
    title: string | null
    brand: string | null
    categoryId: Uuid | null
    pack: OfferPackSpec | null
    price: { amount: Money | null, per: string } | null
    availability: Availability
  }
  status: RowStatus
  issues: { code: RowIssueCode, field: string | null, message: string }[]
  match: { productId: Uuid | null, productName: string | null, status: OfferMatchStatus, candidates: { productId: Uuid, name: string }[] }
  action: 'CREATE' | 'UPDATE' | 'SKIP'
  existingOfferId: Uuid | null
  acknowledged: boolean
  version: number
}

export type RowPatch = {
  parsed?: Partial<{ title: string, brand: string | null, categoryId: Uuid | null, pack: OfferPackSpec, price: Price, availability: Availability }>
  productId?: Uuid | null
  action?: 'CREATE' | 'UPDATE' | 'SKIP'
  acknowledged?: boolean
}

export type RowsQuery = { status?: RowStatus[], issue?: RowIssueCode, page?: number, size?: number }
export type BulkOperation = 'EXCLUDE' | 'INCLUDE' | 'ACKNOWLEDGE'
