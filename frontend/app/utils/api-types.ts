/**
 * Types of the identity and reference API (docs/api/01-identity.md, 02-reference.md).
 * Only what the backend returns today is typed as present; fields the contract promises but the
 * backend has not shipped yet (`permissions`, `accountType`, …) are optional so that the UI
 * never relies on them silently.
 */
import type { Permission } from './permissions'

export type Uuid = string
export type OrganizationType = 'CAFE' | 'SUPPLIER'
export type MembershipRole = 'OWNER' | 'ADMIN' | 'PURCHASER' | 'ANALYST' | 'CATALOG_MANAGER' | 'MEMBER'
export type StaffRole = 'OPERATOR' | 'PLATFORM_ADMIN'

export type Membership = {
  membershipId?: Uuid
  organizationId: Uuid
  organizationName: string
  organizationType: OrganizationType
  role: MembershipRole
  /** Contract: computed by the server. Backend v0 does not send it yet — see `membershipPermissions`. */
  permissions?: Permission[]
}

/** First-run tour state kept on the server (`PUT /api/auth/me/tour` replaces it whole). */
export type TourState = { active: boolean, seen: string[] }

export type Me = {
  id: Uuid
  displayName: string
  email: string | null
  phone?: string | null
  /** D-42: the account has a temporary password and must change it before anything else. */
  mustChangePassword?: boolean
  locale?: 'ru' | 'kk'
  staffRole: StaffRole | null
  accountType?: OrganizationType
  memberships: Membership[]
  tour: TourState
}

export type Organization = {
  id: Uuid
  type: OrganizationType
  name: string
  myRole: MembershipRole
  version: number
  createdAt: string
  updatedAt: string
}

export type Address = {
  city: 'ALMATY'
  street: string
  building: string
  unit: string | null
  comment: string | null
  location: { lat: number, lng: number } | null
}

export type Branch = {
  id: Uuid
  name: string
  address: Address
  deliveryZoneId: Uuid | null
  deliveryZoneName: string | null
  contactName: string | null
  contactPhone: string | null
  deliveryNotes: string | null
  isDefault: boolean
  archived: boolean
  version: number
}

export type NewBranch = {
  name: string
  address: Address
  deliveryZoneId: Uuid | null
  contactName: string | null
  contactPhone: string | null
  deliveryNotes?: string | null
  isDefault?: boolean
}

/** PATCH body: only the sent fields change; `null` clears a nullable field. */
export type BranchPatch = Partial<NewBranch> & { version: number }

export type DeliveryZone = {
  id: Uuid
  city: string
  name: string
  description: string | null
  sortOrder: number
}
