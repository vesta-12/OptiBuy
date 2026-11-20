/**
 * Types of the procurement API: the branch cart, the checkout preview and the repeat result
 * (docs/api/04-procurement.md, D-33). Money and quantities are decimal strings; an unknown amount
 * is `null`, never "0".
 */
import type { Uuid } from './api-types'

export type MeasureUnit = 'L' | 'ML' | 'KG' | 'G' | 'PCS' | 'BUNCH' | 'BUNDLE'
export type Quantity = { value: string, unit: MeasureUnit }
export type Money = { amount: string, currency: string }
export type Tri = 'YES' | 'NO' | 'UNKNOWN'

export type UserRef = { id: Uuid, displayName: string }

export type Page<T> = { items: T[], page: number, size: number, totalElements: number, totalPages: number }

export type SupplierRef = {
  id: Uuid
  name: string
  verificationStatus: 'UNVERIFIED' | 'PENDING' | 'VERIFIED' | 'REJECTED'
  managed: boolean
  isMySupplier: boolean
  isPrivateRecord: boolean
}

/** `GET …/catalog/suppliers` row; the history filter uses the reference and the name only. */
export type SupplierPick = { supplier: SupplierRef }

// ---------------------------------------------------------------- sale unit (D-33)

/** How an offer is sold: whole packs (bottles, blocks) or by weight (kg / l with the supplier's step and minimum). */
export type SaleUnit
  = | { kind: 'PACK', label: string }
    | { kind: 'WEIGHT', unit: 'KG' | 'L', step: string, min: string, label: string }

export type ProcDeliveryCost
  = | { kind: 'KNOWN', cost: Money }
    | { kind: 'FREE' }
    | { kind: 'UNKNOWN', reason: 'NOT_SPECIFIED' | 'BY_AGREEMENT' | 'ZONE_UNKNOWN' }

export type MinimumOrderRule
  = | { kind: 'NONE' }
    | { kind: 'AMOUNT', amount: Money, includesDelivery: Tri }
    | { kind: 'UNKNOWN' }

export type MinimumOrderState = { rule: MinimumOrderRule, met: Tri, shortfall: Money | null }

// ---------------------------------------------------------------- cart

export type CartLineProblem = 'UNAVAILABLE'

export type CartLine = {
  offerId: Uuid
  product: { id: Uuid | null, name: string, brand: string | null, imageUrl: string | null }
  supplier: SupplierRef
  saleUnit: SaleUnit
  unitPrice: Money | null
  /** Pieces for PACK, kg / l for WEIGHT. */
  quantity: string
  lineTotal: Money | null
  availability: 'CONFIRMED' | 'UNKNOWN' | 'ABSENT'
  priceStatus: string
  problem: CartLineProblem | null
  addedAt: string
}

/** One future delivery. */
export type CartGroup = {
  supplier: SupplierRef
  lines: CartLine[]
  goodsTotal: Money | null
  delivery: ProcDeliveryCost
  minimumOrder: MinimumOrderState
  total: Money | null
}

export type CartTotals = {
  goodsKnown: Money
  deliveryKnown: Money
  total: Money | null
  linesCount: number
  deliveriesCount: number
}

export type CartBranch = { id: Uuid, name: string, deliveryZoneId: Uuid | null }

export type Cart = {
  /** `null`: nothing has been put into the branch cart yet. */
  id: Uuid | null
  branch: CartBranch
  lines: CartLine[]
  groups: CartGroup[]
  totals: CartTotals
  updatedAt: string | null
}

// ---------------------------------------------------------------- checkout

export type PlanKind = 'AS_IS' | 'FEWER_DELIVERIES'

export type PlanLine = {
  offerId: Uuid
  /** The cart line this offer replaced (FEWER_DELIVERIES only). */
  fromOfferId: Uuid | null
  name: string
  brand: string | null
  saleUnit: SaleUnit
  quantity: string
  unitPrice: Money | null
  lineTotal: Money | null
}

export type PlanPart = {
  supplier: SupplierRef
  lines: PlanLine[]
  goodsTotal: Money | null
  delivery: ProcDeliveryCost
  minimumOrder: MinimumOrderState
  total: Money | null
}

export type PlanTotals = { goodsKnown: Money, deliveryKnown: Money, total: Money | null }

export type CheckoutPlan = {
  kind: PlanKind
  parts: PlanPart[]
  deliveriesCount: number
  totals: PlanTotals
  /** Total minus the AS_IS total; `null` when either is unknown or for AS_IS. */
  differenceFromAsIs: Money | null
  replacements: number
}

export type CheckoutPreview = {
  plans: CheckoutPlan[]
  fingerprint: string
  blockedOfferIds: Uuid[]
}

export type CheckoutRequest = { plan: PlanKind, fingerprint: string, desiredDeliveryDate: string }

/** `201 Purchase`: the purchase screens own the full type; checkout needs the id only. */
export type PurchaseRef = { id: Uuid, cartId?: Uuid | null }

export type RepeatSkipReason = 'UNAVAILABLE' | 'LEGACY_LINE'

export type RepeatResult = {
  cart: Cart
  added: number
  skipped: { name: string, reason: RepeatSkipReason }[]
}
