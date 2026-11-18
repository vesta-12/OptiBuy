/**
 * Types of the purchase and supplier-request API (docs/api/04-procurement.md,
 * «Закупка и запросы поставщикам», «Запрос по открытой позиции»).
 * Money is a decimal string; an unknown amount is `null`, never "0".
 */
import type { Address, Uuid } from './api-types'
import type { Availability, Contact } from './api-types-catalog'
import type {
  MatchDifference,
  MeasureUnit,
  MinimumOrderRule,
  Money,
  ProcDeliveryCost,
  ProcMatchStatus,
  ProcPackSpec,
  Quantity,
  Strategy,
  SupplierRef,
  Tri,
  UserRef,
  Variant,
} from './api-types-procurement'

export type SubOrderStatus = 'PREPARED' | 'AWAITING_CONFIRMATION' | 'CONFIRMED_BY_USER' | 'CHANGED_BY_USER' | 'DECLINED_BY_USER'
export type MarkType = 'SENT' | 'CONFIRMED' | 'CHANGED' | 'DECLINED'

export type PriceUnit = 'PACK' | MeasureUnit
export type LinePrice = { amount: Money | null, per: PriceUnit }

export type TermsChange = {
  lines: { lineId: Uuid, price?: LinePrice, packs?: number, availability?: Availability }[]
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

export type SubOrderLine = {
  id: Uuid
  itemId: Uuid
  name: string
  pack: ProcPackSpec
  packs: number
  purchasedQuantity: Quantity
  neededQuantity: Quantity
  overbuy: Quantity | null
  price: LinePrice
  lineTotal: Money | null
  match: { status: ProcMatchStatus, differences: MatchDifference[] }
}

export type SubOrder = {
  id: Uuid
  supplier: SupplierRef
  contacts: Contact[]
  lines: SubOrderLine[]
  goodsTotal: Money | null
  delivery: ProcDeliveryCost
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

export type Purchase = {
  id: Uuid
  cartId: Uuid
  branch: { id: Uuid, name: string, address: Address }
  desiredDeliveryDate: string | null
  variantSnapshot: { strategies: Strategy[], preliminary: boolean, totals: Variant['totals'] }
  subOrders: SubOrder[]
  statusCounts: Record<SubOrderStatus, number>
  needsRecalculation: boolean
  createdBy: UserRef
  createdAt: string
}

export type PurchaseSummary = Pick<Purchase, 'id' | 'branch' | 'desiredDeliveryDate' | 'statusCounts' | 'needsRecalculation' | 'createdAt' | 'createdBy'> & {
  supplierNames: string[]
  totalKnown: Money
  total: Money | null
}

export type MarkBody = { type: MarkType, comment?: string, newTerms?: TermsChange, version: number }

/** `GET …/items/{itemId}/request-text?supplierId=` — the text of a request about an open item. */
export type OpenItemRequest = { itemId: Uuid, supplier: SupplierRef, contacts: Contact[], requestText: string }
