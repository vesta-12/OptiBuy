/**
 * Types of the procurement API: the need (cart), the calculation and checkout
 * (docs/api/04-procurement.md, «Потребность», «Расчёт», «Оформление»).
 * Money and quantities are decimal strings; an unknown amount is `null`, never "0".
 */
import type { Uuid } from './api-types'

export type MeasureUnit = 'L' | 'ML' | 'KG' | 'G' | 'PCS' | 'BUNCH' | 'BUNDLE'
export type Quantity = { value: string, unit: MeasureUnit }
export type Money = { amount: string, currency: string }

export type CartStatus = 'DRAFT' | 'CALCULATED' | 'RECALCULATION_REQUIRED' | 'CHECKED_OUT'
export type CartItemKind = 'CATALOG' | 'CUSTOM'
export type Coverage = 'COVERED' | 'OPEN' | 'NOT_CALCULATED'
export type SupplierMode = 'ANY' | 'MY_SUPPLIERS_ONLY' | 'SELECTED_ONLY'
export type MissingForCalculation = 'BRANCH' | 'DELIVERY_ZONE' | 'DELIVERY_DATE' | 'ITEMS'

export type UserRef = { id: Uuid, displayName: string }

export type CartItem = {
  id: Uuid
  kind: CartItemKind
  productId: Uuid | null
  name: string
  categoryId: Uuid | null
  quantity: Quantity
  requiredBrands: string[]
  requiredAttributes: { key: string, value: string }[]
  allowAnalogs: boolean
  allowOverbuy: boolean
  maxOverbuy: Quantity | null
  note: string | null
  coverage: Coverage
  version: number
}

export type CartConstraints = {
  desiredDeliveryDate: string | null
  supplierMode: SupplierMode
  selectedSupplierIds: Uuid[]
  excludedSupplierIds: Uuid[]
  maxSuppliers: number | null
}

export type CartBranch = { id: Uuid, name: string, deliveryZoneId: Uuid | null }

export type CalculationOutcome = 'COMPLETE' | 'PARTIAL' | 'NO_FEASIBLE_OPTION'

export type Cart = {
  id: Uuid
  title: string | null
  branch: CartBranch | null
  status: CartStatus
  items: CartItem[]
  constraints: CartConstraints
  missingForCalculation: MissingForCalculation[]
  latestCalculation: { id: Uuid, outcome: CalculationOutcome, createdAt: string, stale: boolean } | null
  repeatedFromPurchaseId: Uuid | null
  purchaseId: Uuid | null
  createdBy: UserRef
  createdAt: string
  updatedAt: string
  version: number
}

export type CartSummary = {
  id: Uuid
  title: string | null
  branch: CartBranch | null
  status: CartStatus
  updatedAt: string
  createdBy: UserRef
  itemsCount: number
  openItemsCount: number
}

export type Page<T> = { items: T[], page: number, size: number, totalElements: number, totalPages: number }

export type NewCart = { branchId?: Uuid | null, title?: string | null }

export type NewCartItem = {
  kind: CartItemKind
  productId?: Uuid
  name?: string
  categoryId?: Uuid | null
  quantity: Quantity
  requiredBrands?: string[]
  requiredAttributes?: { key: string, value: string }[]
  allowAnalogs?: boolean
  allowOverbuy?: boolean
  maxOverbuy?: Quantity | null
  note?: string | null
}

/** PATCH body of an item: only the sent fields change; `null` clears a nullable field. */
export type CartItemPatch = Partial<Omit<NewCartItem, 'kind'>> & { kind?: 'CATALOG' }

export type CartPatch = { title?: string | null, branchId?: Uuid | null }

// ---------------------------------------------------------------- catalog pieces the need screens read

export type SupplierRef = {
  id: Uuid
  name: string
  verificationStatus: 'UNVERIFIED' | 'PENDING' | 'VERIFIED' | 'REJECTED'
  managed: boolean
  isMySupplier: boolean
  isPrivateRecord: boolean
}

/** `GET …/catalog/suppliers` row; the need picker uses the reference and the name only. */
export type SupplierPick = { supplier: SupplierRef }

/** `GET …/catalog/products` row; the link dialog shows the name, brand and category. */
export type ProductPick = {
  id: Uuid
  name: string
  categoryName: string
  brand: string | null
  baseUnit: MeasureUnit
}

export type ProcMatchStatus = 'EXACT' | 'ALLOWED_ANALOG' | 'NEEDS_CONFIRMATION' | 'UNSUITABLE'
export type MatchDifference = { key: string, name: string, expected: string | null, actual: string | null }
export type Tri = 'YES' | 'NO' | 'UNKNOWN'

export type ProcPackSpec = {
  kind: string
  innerCount: number
  content: Quantity
  label: string | null
}

/** The part of the offer snapshot the comparison shows. */
export type OfferSnapshot = {
  id: Uuid
  title: string
  brand: string | null
  pack: ProcPackSpec
  price: { amount: Money | null, per: string }
  priceStatus: string
  availability: 'CONFIRMED' | 'UNKNOWN' | 'ABSENT'
  isDemo?: boolean
}

// ---------------------------------------------------------------- calculation

export type Strategy = 'LOWEST_CONFIRMED_TOTAL' | 'FEWEST_SUPPLIERS' | 'SELECTED_SUPPLIERS_ONLY'
export type UnknownPart = 'PRICE' | 'DELIVERY' | 'AVAILABILITY' | 'MINIMUM_ORDER'

export type ProcDeliveryCost
  = | { kind: 'KNOWN', cost: Money }
    | { kind: 'FREE' }
    | { kind: 'UNKNOWN', reason: 'NOT_SPECIFIED' | 'BY_AGREEMENT' | 'ZONE_UNKNOWN' }

export type MinimumOrderRule
  = | { kind: 'NONE' }
    | { kind: 'AMOUNT', amount: Money, includesDelivery: Tri }
    | { kind: 'UNKNOWN' }

export type VariantLine = {
  itemId: Uuid
  offerId: Uuid
  offerSnapshot: OfferSnapshot
  match: { status: ProcMatchStatus, differences: MatchDifference[] }
  packs: number
  purchasedQuantity: Quantity
  neededQuantity: Quantity
  overbuy: Quantity | null
  overbuyCost: Money | null
  lineTotal: Money | null
}

export type ProcSupplierPart = {
  supplier: SupplierRef
  lines: VariantLine[]
  goodsTotal: Money | null
  delivery: ProcDeliveryCost
  minimumOrder: { rule: MinimumOrderRule, met: Tri, shortfall: Money | null }
  total: Money | null
  unknownParts: UnknownPart[]
}

export type Variant = {
  id: Uuid
  strategies: Strategy[]
  preliminary: boolean
  supplierCount: number
  parts: ProcSupplierPart[]
  totals: { goodsKnown: Money, deliveryKnown: Money, total: Money | null, overbuyCost: Money | null }
  unknownParts: UnknownPart[]
  uncoveredItemIds: Uuid[]
  differenceFrom: { variantId: Uuid, amount: Money } | null
}

export type Suggestion = 'ALLOW_OVERBUY' | 'ALLOW_ANALOGS' | 'RAISE_MAX_SUPPLIERS' | 'CHANGE_DATE' | 'CHANGE_SUPPLIERS'

export type InfeasibilityCode
  = | 'NO_OFFERS_FOR_ITEM' | 'ZONE_NOT_COVERED' | 'DELIVERY_DATE_UNREACHABLE'
    | 'OVERBUY_NOT_ALLOWED' | 'OVERBUY_LIMIT_EXCEEDED' | 'BRAND_REQUIREMENT'
    | 'ANALOG_NOT_ALLOWED' | 'MINIMUM_ORDER_NOT_MET' | 'MAX_SUPPLIERS_EXCEEDED'
    | 'SUPPLIER_EXCLUDED' | 'OUT_OF_STOCK'

export type InfeasibilityReason = {
  code: InfeasibilityCode
  itemIds: Uuid[]
  supplierIds: Uuid[]
  message: string
  suggestion: Suggestion | null
}

export type Calculation = {
  id: Uuid
  cartId: Uuid
  cartVersion: number
  outcome: CalculationOutcome
  variants: Variant[]
  reasons: InfeasibilityReason[]
  openItemIds: Uuid[]
  createdAt: string
  stale: boolean
}

// ---------------------------------------------------------------- checkout

export type CheckoutRequest = { calculationId: Uuid, variantId: Uuid, cartVersion: number }

/** `201 Purchase`: the purchase screens (F-04) own the full type; checkout needs the id only. */
export type PurchaseRef = { id: Uuid, cartId: Uuid }
