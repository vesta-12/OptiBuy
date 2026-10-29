/**
 * UI view-models for the catalog / supplier composites (OProductCard, OSupplierCard,
 * OPackInfo, OConstraintList, ODocumentItem) and their pure helpers.
 *
 * These are view-models, to be aligned with the backend catalog contracts
 * (docs/architecture/backend.md), not an API contract. Unknown values are `null`/`undefined`
 * and are never rendered as 0, «бесплатно» or «в наличии» (MVP_USER_STORIES §7.3, §8).
 */
import { formatDate, formatQuantity, type MoneyValue, type QuantityUnit } from './format'
import type { AvailabilityStatus, DeliveryStatus, DocumentStatus, PriceStatus } from './status'

/* ---------------------------------------------------------------- packs (C-02, C-08, T-06) */

/** A pack as sold: `count` items of `size` `unit` each (12 × 1 л). `count: 1` is a single item. */
export type PackSpec = {
  count: number
  size: number
  unit: QuantityUnit
}

/** The quantity the cafe needs. `value: null` is an empty field, never 0. */
export type NeedQuantity = {
  value: number | null
  unit: QuantityUnit
}

export type PackPlan
  /** Units match: whole packs, the volume really bought and the surplus. */
  = | { status: 'ok', unit: QuantityUnit, packVolume: number, packs: number, purchased: number, overbuy: number }
  /** Need and pack are in different units (л vs кг). We never convert on our own (§8.4). */
    | { status: 'units_differ' }
  /** No usable need yet (empty, zero or negative). */
    | { status: 'no_need' }
  /** The pack itself is unusable (zero or negative volume). */
    | { status: 'invalid_pack' }

// Decimal inputs like 1.1 / 0.1 give 11.000000000000002 in binary floats; without
// rounding, ceil() would buy a whole extra pack.
const DECIMALS = 1e9
const roundDecimals = (value: number): number => Math.round(value * DECIMALS) / DECIMALS

const isPositiveNumber = (value: number | null | undefined): value is number =>
  typeof value === 'number' && Number.isFinite(value) && value > 0

export const packVolume = (pack: PackSpec): number => roundDecimals(pack.count * pack.size)

/**
 * Packs to buy = ceil(need / pack volume) when the units match (T-06: 20 л with 12 × 1 л →
 * 2 packs, 24 л bought, 4 л surplus). Pure; the backend remains the source of truth for the
 * calculation, this only explains it on the screen.
 */
export const planPacks = (need: NeedQuantity, pack: PackSpec): PackPlan => {
  const volume = packVolume(pack)
  if (!isPositiveNumber(volume)) {
    return { status: 'invalid_pack' }
  }
  if (!isPositiveNumber(need.value)) {
    return { status: 'no_need' }
  }
  if (need.unit !== pack.unit) {
    return { status: 'units_differ' }
  }
  const packs = Math.ceil(roundDecimals(need.value / volume))
  const purchased = roundDecimals(packs * volume)
  return {
    status: 'ok',
    unit: pack.unit,
    packVolume: volume,
    packs,
    purchased,
    overbuy: roundDecimals(purchased - need.value),
  }
}

/** «12 × 1 л», or «1 кг» for a single item. */
export const formatPack = (pack: PackSpec): string =>
  pack.count > 1 ? `${pack.count} × ${formatQuantity(pack.size, pack.unit)}` : formatQuantity(pack.size, pack.unit)

/* ---------------------------------------------------------------- plurals */

export type PluralForm = 'one' | 'few' | 'many'

/** Russian plural form (1 предложение, 2 предложения, 5 предложений). */
export const pluralForm = (count: number): PluralForm => {
  const abs = Math.abs(Math.trunc(count))
  const lastTwo = abs % 100
  const last = abs % 10
  if (lastTwo >= 11 && lastTwo <= 14) {
    return 'many'
  }
  if (last === 1) {
    return 'one'
  }
  return last >= 2 && last <= 4 ? 'few' : 'many'
}

/* ---------------------------------------------------------------- product (C-02, C-03) */

export type ProductView = {
  id: string
  name: string
  brand?: string
  category?: string
  /** Packshot URL; without it the card shows a tonal icon placeholder. Never an ad creative. */
  imageUrl?: string
  /** Key characteristics shown as small chips: «3,2%», «Пастеризованное». */
  characteristics?: string[]
  /** User-created position that has no catalog offer yet (C-03). */
  custom?: boolean
}

/** What the catalog knows about the offers for one product. All fields are optional facts. */
export type OfferSummary = {
  offersCount: number
  pack?: PackSpec
  /** Price of one pack; `null`/missing = unknown. */
  packPrice?: MoneyValue | null
  /** Price per `unit`; `null`/missing = unknown. */
  unitPrice?: MoneyValue | null
  unit?: QuantityUnit
  priceStatus?: PriceStatus
  priceSource?: string
  priceUpdatedAt?: string
  availability?: AvailabilityStatus
  availabilitySource?: string
  availabilityUpdatedAt?: string
}

/* ---------------------------------------------------------------- supplier (C-09, C-05, S-01) */

export type SupplierContactChannel = 'whatsapp' | 'phone' | 'email'

/** A contact that really exists. A channel without a value is simply not in the list. */
export type SupplierContact = {
  channel: SupplierContactChannel
  /** Phone number or e-mail address as stored. */
  value: string
}

/** `claimed`: managed by the supplier. `found_in_sources`: collected from open sources, not confirmed (S-01). */
export type SupplierProfileOrigin = 'claimed' | 'found_in_sources'

export type SupplierSummary = {
  id: string
  name: string
  categories?: string[]
  /** Delivery zone, e.g. «Алматы и пригород». */
  deliveryZone?: string
  /** Short delivery terms summary, as stated by the supplier. */
  deliveryTerms?: string
  /** Minimum order by goods; `null`/missing = not specified (never 0). */
  minOrder?: MoneyValue | null
  deliveryStatus: DeliveryStatus
  /** Delivery cost; shown only with status `known`. */
  deliveryCost?: MoneyValue | null
  contacts: SupplierContact[]
  origin: SupplierProfileOrigin
  source?: string
  updatedAt?: string
}

/** Link for a contact, or `null` when the stored value cannot form one (nothing is invented). */
export const contactHref = (contact: SupplierContact): string | null => {
  const value = contact.value.trim()
  if (!value) {
    return null
  }
  if (contact.channel === 'email') {
    return `mailto:${value}`
  }
  const digits = value.replace(/\D/g, '')
  if (!digits) {
    return null
  }
  return contact.channel === 'whatsapp' ? `https://wa.me/${digits}` : `tel:+${digits}`
}

/* ---------------------------------------------------------------- constraints (C-06) */

export type ConstraintKey
  = | 'deliveryAddress'
    | 'deliveryDate'
    | 'allowedSuppliers'
    | 'maxSuppliers'
    | 'requiredAttributes'
    | 'analogsAllowed'
    | 'overbuyAllowed'

export type ConstraintValue = string | string[] | number | boolean | null

export type ConstraintView = {
  key: ConstraintKey
  /** `null` (or an empty list) = not set. */
  value: ConstraintValue
  /**
   * The final calculation cannot be trusted without it (C-01). Defaults to true for the
   * delivery address and date, false for the rest.
   */
  requiredForCalculation?: boolean
}

const REQUIRED_BY_DEFAULT: ReadonlySet<ConstraintKey> = new Set(['deliveryAddress', 'deliveryDate'])

export const isConstraintSet = (value: ConstraintValue): boolean => {
  if (value === null) {
    return false
  }
  if (typeof value === 'string') {
    return value.trim() !== ''
  }
  return !Array.isArray(value) || value.length > 0
}

/** True when a value needed for the final calculation is missing: «Нужно уточнить до расчёта». */
export const needsClarification = (constraint: ConstraintView): boolean =>
  (constraint.requiredForCalculation ?? REQUIRED_BY_DEFAULT.has(constraint.key))
  && !isConstraintSet(constraint.value)

/**
 * Date-only values («2026-11-05») are formatted at local noon so the day does not shift
 * with the viewer's time zone.
 */
export const formatConstraintDate = (value: string): string =>
  formatDate(/^\d{4}-\d{2}-\d{2}$/.test(value) ? `${value}T12:00:00` : value)

/* ---------------------------------------------------------------- documents (C-09, S-04) */

export type DocumentFileType = 'pdf' | 'jpg' | 'png'

/** `restricted`: private contract or individual terms — visible only with the right access. */
export type DocumentVisibility = 'public' | 'restricted'

export type DocumentView = {
  id: string
  title: string
  fileType: DocumentFileType
  /** Products or categories the document relates to. */
  related?: string[]
  /** ISO date of issue, if known. */
  issuedAt?: string
  /** ISO date until which the document is valid; missing/`null` = not specified. */
  validUntil?: string | null
  /** `provided` ≠ `verified`: `verified` only after a check against a concrete source. */
  status: DocumentStatus
  /** Who provided the document, or which source it was verified against. */
  source?: string
  /** Date of the source information. */
  updatedAt?: string
  visibility: DocumentVisibility
  /**
   * The backend decides, including access rights. `false`: the file cannot be opened and must
   * never look viewed or verified.
   */
  available: boolean
}
