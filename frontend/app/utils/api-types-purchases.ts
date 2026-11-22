/**
 * Types of the purchase and supplier-request API (docs/api/04-procurement.md,
 * «Закупка и запросы поставщикам», «Запрос по открытой позиции»).
 * Money is a decimal string; an unknown amount is `null`, never "0".
 */
import type { Address, Uuid } from './api-types'
import type { Availability, Contact } from './api-types-catalog'
import type {
  MeasureUnit,
  CheckoutOptions,
  MinimumOrderRule,
  Money,
  PlanChange,
  PlanKind,
  ProcDeliveryCost,
  Quantity,
  SaleUnit,
  SupplierRef,
  Tri,
  UserRef,
} from './api-types-procurement'

export type SubOrderStatus = 'PREPARED' | 'AWAITING_CONFIRMATION' | 'CONFIRMED_BY_USER' | 'CHANGED_BY_USER' | 'DECLINED_BY_USER'
export type MarkType = 'SENT' | 'CONFIRMED' | 'CHANGED' | 'DECLINED'

export type PriceUnit = 'PACK' | MeasureUnit
export type LinePrice = { amount: Money | null, per: PriceUnit }

export type TermsChange = {
  /**
   * D-33 lines: `quantity` (sale units, decimal string) and `unitPrice` (one sale unit).
   * Legacy lines: `packs` and `price`. The server answers 400 when the kinds are mixed.
   */
  lines: { lineId: Uuid, quantity?: string, unitPrice?: Money, price?: LinePrice, packs?: number, availability?: Availability }[]
  delivery?: ProcDeliveryCost
  deliveryDate?: string | null
  minimumOrder?: MinimumOrderRule
}

export type SubOrderEventType = 'CREATED' | 'TEXT_EDITED' | 'MARKED_SENT' | 'MARKED_CONFIRMED' | 'MARKED_CHANGED' | 'MARKED_DECLINED'

export type SubOrderEvent = {
  id: Uuid
  type: SubOrderEventType
  at: string
  by: UserRef
  markedByUser: boolean
  comment: string | null
  previousTerms: TermsChange | null
  newTerms: TermsChange | null
}

/** D-33: a purchase line is an offer × a number of sale units. */
export type SubOrderLineV2 = {
  id: Uuid
  offerId: Uuid
  productId: Uuid | null
  name: string
  brand: string | null
  saleUnit: SaleUnit
  quantity: string
  unitPrice: Money | null
  lineTotal: Money | null
  /** D-35 snapshot: absent in purchases made before D-35. */
  need?: Quantity | null
  purchased?: Quantity | null
  overbuy?: Quantity | null
  change?: PlanChange | null
  legacy?: false
}

/** A line of a purchase made before D-33 (the need → calculation flow); read-only history. */
export type SubOrderLineLegacy = {
  id: Uuid
  itemId: Uuid
  name: string
  pack: { kind: string, innerCount: number, content: Quantity, label: string | null }
  packs: number
  purchasedQuantity: Quantity
  neededQuantity: Quantity
  overbuy: Quantity | null
  price: LinePrice
  lineTotal: Money | null
  match: { status: string, differences: { key: string, name: string, expected: string | null, actual: string | null }[] }
  legacy: true
}

export type SubOrderLine = SubOrderLineV2 | SubOrderLineLegacy

export type SubOrder = {
  id: Uuid
  supplier: SupplierRef
  contacts: Contact[]
  lines: SubOrderLine[]
  goodsTotal: Money | null
  delivery: ProcDeliveryCost
  /** D-38: the choice made at checkout; purchases before D-38 are DELIVERY. */
  fulfillment?: 'DELIVERY' | 'PICKUP'
  /** D-38: the supplier's address line at pickup (a snapshot), otherwise null. */
  pickupAddress?: string | null
  /** D-39: where to deliver (a snapshot); null at pickup; older purchases carry the branch address. */
  deliveryAddress?: Address | null
  /** D-39: the address differs from the branch address. */
  deliveryAddressChanged?: boolean
  minimumOrder: { rule: MinimumOrderRule, met: Tri }
  total: Money | null
  openQuestions: string[]
  status: SubOrderStatus
  requestText: string
  requestTextEdited: boolean
  termsChanged: boolean
  events: SubOrderEvent[]
  version: number
}

export type PurchasePlan = PlanKind | 'LEGACY'

export type SavedInfo = { title: string, savedAt: string, savedBy: UserRef }

export type Purchase = {
  id: Uuid
  cartId: Uuid | null
  branch: { id: Uuid, name: string, address: Address }
  desiredDeliveryDate: string | null
  plan: PurchasePlan
  /** D-35: the conditions the plan was calculated with; `null` for purchases made before D-35. */
  options: CheckoutOptions | null
  totals: { goodsKnown: Money, deliveryKnown: Money, total: Money | null }
  saved: SavedInfo | null
  subOrders: SubOrder[]
  statusCounts: Record<SubOrderStatus, number>
  needsRecalculation: boolean
  createdBy: UserRef
  createdAt: string
}

export type PurchaseSummary = Pick<Purchase, 'id' | 'branch' | 'desiredDeliveryDate' | 'statusCounts' | 'needsRecalculation' | 'createdAt' | 'createdBy' | 'saved'> & {
  supplierNames: string[]
  linesCount: number
  totalKnown: Money
  total: Money | null
}

export type MarkBody = { type: MarkType, comment?: string, newTerms?: TermsChange, version: number }
