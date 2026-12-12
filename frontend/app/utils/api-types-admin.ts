/**
 * Types of the operator product moderation (docs/api/08-admin.md, «Товары», D-32).
 * Only what the moderation screen reads is typed.
 */
import type { MeasureUnit, ProductReviewStatus } from './api-types-catalog'
import type { LocalizedText, UserRef } from './api-types-supplier'
import type { Uuid } from './api-types'

/** Who created the product; the service API only, a cafe never sees the origin. */
export type ProductOrigin = { kind: 'OPERATOR' } | { kind: 'SUPPLIER', supplierOrganizationId: Uuid }

export type AdminProduct = {
  id: Uuid
  name: LocalizedText
  categoryId: Uuid
  brand: string | null
  /** D-34: the name of the product with the brand, when the server sends it. */
  displayName?: string
  baseUnit: MeasureUnit
  imageUrl: string | null
  isDemo: boolean
  reviewStatus: ProductReviewStatus
  origin: ProductOrigin
  reviewedAt: string | null
  reviewedBy: UserRef | null
  mergedIntoProductId: Uuid | null
  offersCount: number
  /** docs/api/08-admin.md: the attribute values of the category, synonyms and the description (the card editor). */
  attributes?: { key: string, value: string }[]
  synonyms?: { ru: string[], kk: string[] }
  description?: LocalizedText | null
  createdAt: string
  updatedAt: string
  version: number
}

export type ProductMergeResult = { source: AdminProduct, target: AdminProduct, movedOffers: number }

export type AdminProductsQuery = {
  q?: string
  categoryId?: string
  reviewStatus?: ProductReviewStatus
  originKind?: 'OPERATOR' | 'SUPPLIER'
  archived?: boolean
  page?: number
  size?: number
  sort?: 'name' | 'createdAt' | 'updatedAt' | 'offersCount'
}
