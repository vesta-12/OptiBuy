/**
 * Types of the closed registration and the admin panel (docs/api/12-platform-admin.md, D-42): applications,
 * accounts, suppliers, offers, settings and the journal. Products reuse `AdminProduct` (api-types-admin.ts).
 */
import type { Address, Uuid } from './api-types'
import type { Contact, Instant, OfferPackSpec, Price } from './api-types-catalog'
import type { LocalizedText, UserRef } from './api-types-supplier'

export type ClientType = 'CAFE' | 'SUPPLIER'
export type ApplicationStatus = 'NEW' | 'APPROVED' | 'REJECTED'

export type AdminApplication = {
  id: Uuid
  phone: string
  email: string
  organizationName: string
  clientType: ClientType
  status: ApplicationStatus
  rejectionReason: string | null
  /** An account with this e-mail already exists: approving fails with `EMAIL_TAKEN` unless the e-mail is changed. */
  emailTaken: boolean
  createdAt: Instant
  handledAt: Instant | null
  handledBy: UserRef | null
  createdUserId: Uuid | null
  version: number
}

export type ApproveApplicationInput = {
  email: string
  displayName: string
  organizationName: string
  phone: string
  version: number
}

export type AdminApplicationsQuery = {
  status?: ApplicationStatus
  clientType?: ClientType
  q?: string
  page?: number
  size?: number
}

export type AdminAccountKind = 'CAFE' | 'SUPPLIER' | 'STAFF' | 'NONE'

export type AdminAccountOrganization = {
  id: Uuid
  name: string
  type: ClientType
  role: 'OWNER' | 'MEMBER'
  version: number
}

export type AdminAccount = {
  id: Uuid
  email: string
  displayName: string
  phone: string | null
  kind: AdminAccountKind
  organizations: AdminAccountOrganization[]
  blocked: boolean
  blockedAt: Instant | null
  blockedReason: string | null
  mustChangePassword: boolean
  lastLoginAt: Instant | null
  createdAt: Instant
  version: number
}

export type AdminAccountDetails = AdminAccount & {
  organizationDetails: {
    id: Uuid
    members: { userId: Uuid, email: string, displayName: string, role: string }[]
    branches: { id: Uuid, name: string, address: string, archived: boolean }[]
  }[]
}

/** The password is shown once (`Cache-Control: no-store`); never keep it after the dialog is closed. */
export type CreatedAccount = { account: AdminAccount, temporaryPassword: string }

export type AdminAccountsQuery = {
  q?: string
  kind?: AdminAccountKind
  blocked?: boolean
  page?: number
  size?: number
  sort?: 'createdAt' | 'email' | 'displayName' | 'lastLoginAt'
}

export type CreateAccountInput = {
  email: string
  displayName: string
  phone?: string | null
  kind: 'CAFE' | 'SUPPLIER' | 'STAFF'
  organizationName?: string
}

export type AccountPatch = { email?: string, displayName?: string, phone?: string | null, version: number }

export type AdminOrganization = { id: Uuid, name: string, type: ClientType, version: number }

export type AdminSettings = {
  showDemoData: boolean
  updatedAt: Instant | null
  updatedBy: UserRef | null
  version: number
}

export type AuditEntry = {
  id: Uuid
  at: Instant
  actor: UserRef | null
  action: string
  entityType: string
  entityId: Uuid | null
  entityLabel: string | null
  details: Record<string, unknown>
}

export type AdminAuditQuery = {
  entityType?: string
  entityId?: string
  actorId?: string
  page?: number
  size?: number
}

export type SupplierVerification = 'UNVERIFIED' | 'PENDING' | 'VERIFIED' | 'REJECTED'

export type AdminSupplier = {
  id: Uuid
  organizationId: Uuid | null
  name: string
  legalName: string | null
  bin: string | null
  description: LocalizedText | null
  contacts: Contact[]
  address: Address | null
  categoryIds: Uuid[]
  verificationStatus: SupplierVerification
  publishedAt: Instant | null
  isDemo: boolean
  createdAt: Instant
  updatedAt: Instant
  version: number
}

export type AdminSuppliersQuery = {
  q?: string
  published?: boolean
  demo?: boolean
  organizationId?: string
  page?: number
  size?: number
  sort?: 'name' | 'createdAt' | 'updatedAt'
}

export type SupplierPatch = {
  name?: string
  legalName?: string | null
  bin?: string | null
  description?: LocalizedText | null
  contacts?: Contact[]
  address?: Address | null
  categoryIds?: Uuid[]
  version: number
}

export type AdminOfferStatus = 'DRAFT' | 'PUBLISHED' | 'ARCHIVED'
export type OfferProblem = 'PRICE_UNKNOWN' | 'AVAILABILITY_UNKNOWN' | 'UNMATCHED'

export type AdminOffer = {
  id: Uuid
  supplierId: Uuid
  supplierName: string
  productId: Uuid | null
  productName: string | null
  title: string
  brand: string | null
  sku: string | null
  pack: OfferPackSpec
  price: Price
  availability: string
  status: AdminOfferStatus
  isDemo: boolean
  updatedAt: Instant
  version: number
}

export type AdminOffersQuery = {
  q?: string
  supplierId?: string
  productId?: string
  status?: AdminOfferStatus
  problem?: OfferProblem
  page?: number
  size?: number
  sort?: 'title' | 'updatedAt'
}

export type OfferPatch = {
  title?: string
  price?: { amount: string, currency: 'KZT' }
  availability?: string
  productId?: Uuid | null
  version: number
}

/** Body of a product create / edit (docs/api/12-platform-admin.md, «Товары»). */
export type AdminProductInput = {
  name: LocalizedText
  categoryId: Uuid
  brand: string | null
  baseUnit: string
  attributes?: { key: string, value: string }[]
  synonyms?: { ru: string[], kk: string[] }
  description?: LocalizedText | null
}
export type AdminProductPatch = Partial<AdminProductInput> & { version: number }
