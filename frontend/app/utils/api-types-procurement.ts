/**
 * Types of the procurement API: the branch cart, the checkout preview and the repeat result
 * (docs/api/04-procurement.md, D-33). Money and quantities are decimal strings; an unknown amount
 * is `null`, never "0".
 */
import type { Address, Uuid } from './api-types'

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
    /** D-38: the cafe picks the goods up itself — no delivery, a known 0 (chosen by the cafe, not an unknown). */
    | { kind: 'PICKUP' }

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
  /** D-35 «Только этот товар»: the optimizer never replaces the line with an alternative. */
  locked: boolean
  /** D-35: the line's need in the product's base unit (quantity × content); `null` when the content is not set. */
  need: Quantity | null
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
  /** D-38: the supplier allows pickup. */
  pickupAvailable: boolean
  /** D-38: the cafe chose pickup at this supplier (only when `pickupAvailable`). */
  pickup: boolean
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

/** D-35: the four plans the optimizer calculates; `AS_IS` is always returned, another plan may be infeasible or, when dearer than the cart, missing (D-44). */
export type PlanKind = 'AS_IS' | 'CHEAPEST' | 'FEWER_DELIVERIES' | 'MY_SUPPLIERS'

/** Conditions of the calculation, set on the checkout screen. */
export type CheckoutOptions = {
  allowAlternatives: boolean
  allowOverbuy: boolean
  /** `YYYY-MM-DD`; a supplier that cannot deliver by the date is not admitted. */
  desiredDeliveryDate: string | null
}

export type PlanChange = 'SUPPLIER' | 'PACK' | 'ALTERNATIVE'

export type PlanLine = {
  offerId: Uuid
  /** The cart line whose need this line covers. */
  cartOfferId: Uuid
  productId: Uuid | null
  name: string
  brand: string | null
  saleUnit: SaleUnit
  quantity: string
  need: Quantity | null
  purchased: Quantity | null
  /** purchased − need when positive, otherwise `null`. */
  overbuy: Quantity | null
  unitPrice: Money | null
  lineTotal: Money | null
  change: PlanChange | null
}

export type WhyCode = 'CHEAPEST_FOR_LINES' | 'ONLY_OPTION' | 'SAVES_DELIVERY' | 'AS_IN_CART' | 'MY_SUPPLIER'

export type PlanPart = {
  supplier: SupplierRef
  mine: boolean
  lines: PlanLine[]
  goodsTotal: Money | null
  delivery: ProcDeliveryCost
  minimumOrder: MinimumOrderState
  total: Money | null
  why: WhyCode[]
}

export type ExclusionReason
  = | 'MINIMUM_NOT_MET' | 'NO_DELIVERY_TO_ZONE' | 'TOO_LATE_FOR_DATE' | 'PRICE_UNKNOWN' | 'ABSENT'
    | 'BLOCKED' | 'NOT_MY_SUPPLIER' | 'OVERBUY_NOT_ALLOWED' | 'ALTERNATIVES_NOT_ALLOWED' | 'LOCKED_LINE'

export type ClarificationKind = 'DELIVERY_UNKNOWN' | 'MINIMUM_UNKNOWN' | 'ZONE_UNKNOWN' | 'AVAILABILITY_UNKNOWN' | 'PRICE_ON_REQUEST'

export type Clarification = { kind: ClarificationKind, supplier: SupplierRef, offerId: Uuid | null }

export type PlanTotals = { goodsKnown: Money, deliveryKnown: Money, total: Money | null, overbuyLines: number }

export type CheckoutPlan = {
  kind: PlanKind
  /** `false`: no admissible combination; `parts` is empty and `unmet` says why. */
  feasible: boolean
  parts: PlanPart[]
  deliveriesCount: number
  totals: PlanTotals
  /** The total is fully known and does not depend on clarifications; otherwise it is not presented as confirmed. */
  confirmed: boolean
  /** Total minus the AS_IS total; `null` when either is unknown or for AS_IS. */
  differenceFromAsIs: Money | null
  replacements: number
  clarifications: Clarification[]
  excluded: { supplier: SupplierRef, reason: ExclusionReason }[]
  unmet: { cartOfferId: Uuid, name: string, reasons: ExclusionReason[] }[]
}

export type CheckoutPreview = {
  /** The options the plans were calculated with. */
  options: CheckoutOptions
  plans: CheckoutPlan[]
  recommended: PlanKind | null
  fingerprint: string
  calculatedAt: string
  /** Compared with `Cart.updatedAt`: a newer cart means the calculation is stale. */
  cartUpdatedAt: string
  blockedOfferIds: Uuid[]
}

/** D-39: a delivery address other than the branch's; the fields are those of `Address` (docs/api/01-identity.md). */
export type SupplierDeliveryAddress = { supplierId: Uuid, address: Address }

export type CheckoutRequest = {
  plan: PlanKind
  options: CheckoutOptions
  fingerprint: string
  desiredDeliveryDate: string
  /** D-39: one address for all suppliers; omitted when the branch address is used. */
  deliveryAddress?: Address
  /** D-39: an address for single suppliers (wins over `deliveryAddress`); omitted when empty. */
  supplierDeliveryAddresses?: SupplierDeliveryAddress[]
}

/** `201 Purchase`: the purchase screens own the full type; checkout needs the id only. */
export type PurchaseRef = { id: Uuid, cartId?: Uuid | null }

export type RepeatSkipReason = 'UNAVAILABLE' | 'LEGACY_LINE'

export type RepeatResult = {
  cart: Cart
  added: number
  skipped: { name: string, reason: RepeatSkipReason }[]
}
