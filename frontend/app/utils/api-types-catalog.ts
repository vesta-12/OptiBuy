/**
 * Types of the café catalog API (docs/api/03-catalog.md) and the reference categories
 * (docs/api/02-reference.md). Unknown values are `null` / `UNKNOWN` — never 0 (docs/api/README.md).
 */
import type { Uuid } from './api-types'
import type { SaleUnit } from './api-types-procurement'

export type Instant = string
export type LocalDate = string
export type Money = { amount: string, currency: string }
export type MeasureUnit = 'L' | 'ML' | 'KG' | 'G' | 'PCS' | 'BUNCH' | 'BUNDLE'
export type Quantity = { value: string, unit: MeasureUnit }
export type PackKind = 'PIECE' | 'PACK' | 'BOX' | 'CRATE' | 'BAG' | 'BOTTLE' | 'CAN' | 'JAR' | 'BUNCH' | 'BUNDLE'
export type OfferPackSpec = { kind: PackKind, innerCount: number, content: Quantity, label: string | null }
export type Price = { amount: Money | null, per: 'PACK' | MeasureUnit }
export type DataSource = {
  kind: 'SUPPLIER' | 'OPERATOR' | 'IMPORT' | 'CAFE_PRIVATE' | 'USER_MARK' | 'DEMO'
  label: string | null
  url: string | null
}
export type Page<T> = { items: T[], page: number, size: number, totalElements: number, totalPages: number }
export type Tri = 'YES' | 'NO' | 'UNKNOWN'

/* ------------------------------------------------------------------ reference */

export type AttributeDef = {
  key: string
  name: string
  type: 'TEXT' | 'NUMBER' | 'ENUM' | 'BOOLEAN'
  unit: string | null
  options: { value: string, label: string }[] | null
  filterable: boolean
  matchRelevant: boolean
}

export type Category = {
  id: Uuid
  parentId: Uuid | null
  name: string
  slug: string
  sortOrder: number
  attributeDefs: AttributeDef[]
}

/* ------------------------------------------------------------------ catalog */

export type AttributeValue = { key: string, name: string, value: string, display: string }
export type VerificationStatus = 'UNVERIFIED' | 'PENDING' | 'VERIFIED' | 'REJECTED'

export type SupplierRef = {
  id: Uuid
  name: string
  verificationStatus: VerificationStatus
  managed: boolean
  isMySupplier: boolean
  isPrivateRecord: boolean
}

/** D-37: the supplier's warehouse or office for cafes. `line` is built by the server in the request language; `null` location — the map searches by `line`. */
export type SupplierAddressView = {
  line: string
  comment: string | null
  location: { lat: number, lng: number } | null
}

export type OfferMatchStatus = 'EXACT' | 'ALLOWED_ANALOG' | 'NEEDS_CONFIRMATION' | 'UNSUITABLE'
export type MatchDifference = { key: string, name: string, expected: string | null, actual: string | null }
export type OfferPriceStatus = 'CONFIRMED_BY_SUPPLIER' | 'FROM_SOURCE' | 'NEEDS_UPDATE' | 'UNKNOWN'
export type Availability = 'CONFIRMED' | 'UNKNOWN' | 'ABSENT'

export type Offer = {
  id: Uuid
  supplier: SupplierRef
  productId: Uuid | null
  title: string
  /** D-34: with a matched product — the brand of the product (the supplier does not set it). */
  brand: string | null
  /** Image of the catalog product; null without a product or a picture. */
  imageUrl: string | null
  attributes: AttributeValue[]
  match: { status: OfferMatchStatus, differences: MatchDifference[] } | null
  pack: OfferPackSpec
  price: Price
  unitPrice: { amount: Money, per: MeasureUnit } | null
  priceStatus: OfferPriceStatus
  priceUpdatedAt: Instant | null
  priceValidUntil: LocalDate | null
  availability: Availability
  availabilityUpdatedAt: Instant | null
  zoneCoverage: Tri | null
  visibility: 'PUBLIC' | 'PRIVATE'
  source: DataSource
  isDemo: boolean
  /** D-33: how the offer is sold (whole packs or by weight) and the price of ONE sale unit. */
  saleUnit: SaleUnit
  saleUnitPrice: Money | null
  /** D-37: the supplier's address; null — not specified (never invented). */
  supplierAddress: SupplierAddressView | null
  /** D-38: the supplier allows pickup. */
  pickupAvailable: boolean
}

export type ProductReviewStatus = 'VERIFIED' | 'UNREVIEWED'

export type ProductSummary = {
  id: Uuid
  name: string
  /** D-34: name + « «Brand»» (the name alone without a brand or when it already has it); shown wherever the product is. */
  displayName: string
  categoryId: Uuid
  categoryName: string
  brand: string | null
  attributes: AttributeValue[]
  baseUnit: MeasureUnit
  imageUrl: string | null
  reviewStatus: ProductReviewStatus
  isDemo: boolean
  offers: {
    count: number
    inZoneCount: number | null
    priceFrom: { amount: Money, per: MeasureUnit, offerId: Uuid } | null
    hasPrivate: boolean
  }
}
export type ProductDetail = ProductSummary & { description: string | null, attributeDefs: AttributeDef[] }

/* ------------------------------------------------------------------ suppliers */

export type ContactKind = 'WHATSAPP' | 'PHONE' | 'EMAIL' | 'TELEGRAM' | 'WEBSITE' | 'INSTAGRAM'
export type Contact = { kind: ContactKind, value: string, label: string | null, preferred: boolean }

export type DeliveryCostRule
  = | { kind: 'FIXED', cost: Money }
    | { kind: 'FREE' }
    | { kind: 'FREE_FROM', threshold: Money, otherwise: Money | null }
    | { kind: 'BY_AGREEMENT' }
    | { kind: 'UNKNOWN' }
export type Weekday = 'MON' | 'TUE' | 'WED' | 'THU' | 'FRI' | 'SAT' | 'SUN'
export type ZoneTerms = {
  zoneId: Uuid
  zoneName: string
  cost: DeliveryCostRule
  leadTimeDays: number | null
  deliveryDays: Weekday[] | null
  cutoffTime: string | null
}
export type MinimumOrder
  = | { kind: 'NONE' }
    | { kind: 'AMOUNT', amount: Money, includesDelivery: Tri }
    | { kind: 'UNKNOWN' }
export type DeliveryTermsView = {
  zones: ZoneTerms[]
  minimumOrder: MinimumOrder
  /** D-38: pickup; the address is `SupplierProfileView.address`. */
  pickup: { available: boolean, note: string | null }
  notes: string | null
  updatedAt: Instant | null
  source: DataSource
  forBranch: { coverage: Tri, terms: ZoneTerms | null } | null
}

export type CatalogSupplierSummary = {
  supplier: SupplierRef
  categories: { id: Uuid, name: string }[]
  logoUrl: string | null
  offersCount: number
  zoneCoverage: Tri | null
  updatedAt: Instant | null
  isDemo: boolean
  /** D-35: the supplier is in the cafe's «Мои поставщики». */
  mine: boolean
}

export type SupplierDataFacts = {
  priceListUpdatedAt: Instant | null
  offersTotal: number
  offersWithKnownPrice: number
  offersNeedingUpdate: number
  deliveryTermsUpdatedAt: Instant | null
  documentsProvided: number
  documentsVerified: number
}

export type SupplierProfileView = {
  supplier: SupplierRef
  legalName: string | null
  bin: string | null
  description: string | null
  categories: { id: Uuid, name: string }[]
  logoUrl: string | null
  contacts: Contact[]
  /** D-37: as text and on the map; null — not specified. */
  address: SupplierAddressView | null
  deliveryTerms: DeliveryTermsView
  dataFacts: SupplierDataFacts | null
  source: DataSource
  updatedAt: Instant | null
  isDemo: boolean
}

export type SupplierDocument = {
  id: Uuid
  title: string
  type: string
  typeName: string
  categories: { id: Uuid, name: string }[]
  offerIds: Uuid[]
  issuedAt: LocalDate | null
  validUntil: LocalDate | null
  status: 'PROVIDED' | 'VERIFIED' | 'EXPIRED'
  verification: { checkedAt: Instant, registry: string } | null
  visibility: 'PUBLIC' | 'ON_REQUEST'
  file: unknown | null
}
