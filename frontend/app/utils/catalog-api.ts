/**
 * Pure helpers of the café catalog screens (F-02): query strings for the catalog endpoints and
 * adapters from API objects (docs/api/03-catalog.md) to the view-models the domain components
 * take. No Nuxt, no I/O — covered by unit tests with the contract fixtures.
 *
 * Rules kept here: an unknown price stays `null` (never 0); `priceFrom` is a «от …» value taken
 * only from known prices; `BUNCH`/`BUNDLE` have no short label in `format.ts`, so they are shown
 * as text and never forced into another unit.
 */
import type {
  Category,
  MeasureUnit,
  Money,
  Offer,
  OfferPackSpec,
  ProductSummary,
  Quantity,
} from './api-types-catalog'
import type { OfferSummary, ProductView } from './catalog-view'
import type { MoneyValue, QuantityUnit } from './format'
import type { AvailabilityStatus, MatchStatus as ViewMatchStatus, PriceStatus as ViewPriceStatus } from './status'
import { displayNameOf } from './product-name'

/* ------------------------------------------------------------------ query strings */

export type QueryValue = string | number | boolean | null | undefined | readonly string[]

/** `?a=1&brand=x&brand=y`; empty, null and `false` values are dropped; arrays repeat the key. */
export const buildQuery = (params: Record<string, QueryValue>): string => {
  const search = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (value === null || value === undefined || value === '' || value === false) {
      continue
    }
    if (Array.isArray(value)) {
      for (const item of value) {
        if (item !== '') {
          search.append(key, item)
        }
      }
      continue
    }
    search.append(key, String(value))
  }
  const text = search.toString()
  return text ? `?${text}` : ''
}

/**
 * New URL query after a filter change: keeps the current non-empty string values, applies `patch`
 * (`null`/`''` removes a key) and drops `page` unless the patch sets it — a new filter starts at page 0.
 */
export const mergeQuery = (current: Record<string, unknown>, patch: Record<string, string | null>): Record<string, string> => {
  const merged: Record<string, string | null> = {}
  for (const [key, value] of Object.entries(current)) {
    merged[key] = typeof value === 'string' && value !== '' ? value : null
  }
  Object.assign(merged, patch)
  if (!Object.hasOwn(patch, 'page')) {
    merged.page = null
  }
  return Object.fromEntries(Object.entries(merged).filter((entry): entry is [string, string] => entry[1] !== null && entry[1] !== ''))
}

export type ProductSort = 'relevance' | 'name,asc'

export type ProductFilters = {
  q?: string
  categoryId?: string | null
  brands?: readonly string[]
  /** Attribute filters of the selected category: `{ fat_percent: '3.2' }` → `attr.fat_percent=3.2`. */
  attrs?: Record<string, string>
  branchId?: string | null
  onlyWithOffers?: boolean
  onlyMySuppliers?: boolean
  sort?: ProductSort
  page?: number
  size?: number
}

export const productsQuery = (filters: ProductFilters): string => {
  const params: Record<string, QueryValue> = {
    q: filters.q?.trim(),
    categoryId: filters.categoryId,
    brand: filters.brands,
    branchId: filters.branchId,
    onlyWithOffers: filters.onlyWithOffers,
    onlyMySuppliers: filters.onlyMySuppliers,
    sort: filters.sort && filters.sort !== 'relevance' ? filters.sort : undefined,
    page: filters.page && filters.page > 0 ? filters.page : undefined,
    size: filters.size,
  }
  for (const [key, value] of Object.entries(filters.attrs ?? {})) {
    params[`attr.${key}`] = value
  }
  return buildQuery(params)
}

/** `GET …/products/{id}/similar` (D-35): at most 12 products, 8 by default. */
export const SIMILAR_MAX = 12

export const similarQuery = (filters: { branchId?: string | null, size?: number }): string =>
  buildQuery({
    branchId: filters.branchId,
    size: filters.size ? Math.min(SIMILAR_MAX, Math.max(1, Math.floor(filters.size))) : undefined,
  })

export type OfferSort = 'unitPrice' | 'supplierName' | 'priceUpdatedAt'

export type OfferFilters = {
  branchId?: string | null
  includeUnsuitable?: boolean
  onlyMySuppliers?: boolean
  sort?: OfferSort
  page?: number
  size?: number
}

export const offersQuery = (filters: OfferFilters): string =>
  buildQuery({
    branchId: filters.branchId,
    includeUnsuitable: filters.includeUnsuitable,
    onlyMySuppliers: filters.onlyMySuppliers,
    sort: filters.sort,
    page: filters.page && filters.page > 0 ? filters.page : undefined,
    size: filters.size,
  })

export type SupplierFilters = {
  q?: string
  categoryId?: string | null
  branchId?: string | null
  onlyMySuppliers?: boolean
  verifiedOnly?: boolean
  sort?: 'name' | 'updatedAt'
  page?: number
  size?: number
}

export const suppliersQuery = (filters: SupplierFilters): string =>
  buildQuery({
    q: filters.q?.trim(),
    categoryId: filters.categoryId,
    branchId: filters.branchId,
    onlyMySuppliers: filters.onlyMySuppliers,
    verifiedOnly: filters.verifiedOnly,
    sort: filters.sort,
    page: filters.page && filters.page > 0 ? filters.page : undefined,
    size: filters.size,
  })

/* ------------------------------------------------------------------ units and money */

const VIEW_UNITS: Partial<Record<MeasureUnit, QuantityUnit>> = {
  L: 'l', ML: 'ml', KG: 'kg', G: 'g', PCS: 'pcs',
}

/** Unit as `format.ts` knows it; `null` for units without a short label (BUNCH, BUNDLE). */
export const viewUnit = (unit: MeasureUnit): QuantityUnit | null => VIEW_UNITS[unit] ?? null

const UNIT_TEXT: Record<MeasureUnit, string> = {
  L: 'л', ML: 'мл', KG: 'кг', G: 'г', PCS: 'шт', BUNCH: 'пучок', BUNDLE: 'связка',
}

export const unitText = (unit: MeasureUnit): string => UNIT_TEXT[unit]

export const moneyValue = (money: Money | null | undefined): MoneyValue | null =>
  money ? { amount: money.amount, currency: money.currency } : null

const numberText = (value: string): string => {
  const parsed = Number(value)
  return Number.isFinite(parsed)
    ? new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 3 }).format(parsed)
    : value
}

export const quantityText = (quantity: Quantity): string => `${numberText(quantity.value)} ${unitText(quantity.unit)}`

/** «6 × 1 л», or «25 кг» for a single item; the supplier's own label is kept in front when present. */
export const packText = (pack: OfferPackSpec): string => {
  const volume = pack.innerCount > 1 ? `${pack.innerCount} × ${quantityText(pack.content)}` : quantityText(pack.content)
  return pack.label ? `${pack.label} · ${volume}` : volume
}

/** Total volume of a pack in its content unit: innerCount × content.value. */
export const packTotal = (pack: OfferPackSpec): Quantity => {
  const value = Number(pack.content.value) * pack.innerCount
  return { value: Number.isFinite(value) ? String(Math.round(value * 1e9) / 1e9) : pack.content.value, unit: pack.content.unit }
}

/** Basis argument for `OPrice`: a known unit, `'pack'`, or `null` when only plain text can say it. */
export const priceBasis = (per: 'PACK' | MeasureUnit): QuantityUnit | 'pack' | null =>
  per === 'PACK' ? 'pack' : viewUnit(per)

/** Step for the quantity input: whole pieces for PCS/BUNCH/BUNDLE, tenths otherwise. */
export const quantityStep = (unit: MeasureUnit): number =>
  unit === 'PCS' || unit === 'BUNCH' || unit === 'BUNDLE' ? 1 : unit === 'ML' || unit === 'G' ? 100 : 0.5

/* ------------------------------------------------------------------ view-models */

export const toProductView = (product: ProductSummary): ProductView => ({
  id: product.id,
  // D-34: the brand is part of the name; the card shows `displayName`.
  name: displayNameOf(product),
  brand: product.brand ?? undefined,
  category: product.categoryName,
  imageUrl: product.imageUrl ?? undefined,
  characteristics: product.attributes.map(attribute => attribute.display),
})

/**
 * What the card knows about the offers of a product. `unitPrice` carries `priceFrom`: it is the
 * lowest KNOWN price, rendered by the card page as «от …», not as a best price.
 */
export const toOfferSummary = (product: ProductSummary): OfferSummary => {
  const from = product.offers.priceFrom
  const unit = from ? viewUnit(from.per) : null
  return {
    offersCount: product.offers.count,
    unitPrice: unit ? moneyValue(from?.amount) : undefined,
    unit: unit ?? undefined,
  }
}

export const viewPriceStatus = (offer: Offer): ViewPriceStatus => offer.priceStatus.toLowerCase() as ViewPriceStatus
export const viewAvailability = (offer: Offer): AvailabilityStatus => offer.availability.toLowerCase() as AvailabilityStatus
export const viewMatch = (offer: Offer): ViewMatchStatus | null =>
  offer.match ? offer.match.status.toLowerCase() as ViewMatchStatus : null

/** A price is "known" only when the supplier gave an amount; `priceStatus` and the amount are checked together. */
export const hasKnownPrice = (offer: Offer): boolean => offer.price.amount !== null

/* ------------------------------------------------------------------ supplier contacts */

/** Link for a contact; `null` when the stored value cannot form a safe one (nothing is invented). */
export const contactLink = (contact: { kind: string, value: string }): string | null => {
  const value = contact.value.trim()
  if (!value) {
    return null
  }
  const digits = value.replace(/\D/g, '')
  const handle = value.replace(/^@/, '')
  switch (contact.kind) {
    case 'EMAIL':
      return value.includes('@') ? `mailto:${value}` : null
    case 'PHONE':
      return digits ? `tel:+${digits}` : null
    case 'WHATSAPP':
      return digits ? `https://wa.me/${digits}` : null
    case 'TELEGRAM':
      return /^[A-Za-z0-9_]{3,}$/.test(handle) ? `https://t.me/${handle}` : null
    case 'INSTAGRAM':
      return /^[A-Za-z0-9_.]+$/.test(handle) ? `https://instagram.com/${handle}` : null
    case 'WEBSITE':
      return /^https?:\/\//i.test(value) ? value : null
    default:
      return null
  }
}

/* ------------------------------------------------------------------ categories */

export type CategoryNode = Category & { children: CategoryNode[] }

/** Flat reference list → tree by `parentId`, ordered by `sortOrder` then name. */
export const categoryTree = (categories: readonly Category[]): CategoryNode[] => {
  const nodes = new Map<string, CategoryNode>(categories.map(category => [category.id, { ...category, children: [] }]))
  const roots: CategoryNode[] = []
  for (const node of nodes.values()) {
    const parent = node.parentId ? nodes.get(node.parentId) : undefined
    ;(parent ? parent.children : roots).push(node)
  }
  const order = (list: CategoryNode[]): CategoryNode[] => {
    list.sort((a, b) => a.sortOrder - b.sortOrder || a.name.localeCompare(b.name))
    list.forEach(item => order(item.children))
    return list
  }
  return order(roots)
}

/** The category and all its descendants — a product may belong to a child of the selected category. */
export const categoryWithChildren = (categories: readonly Category[], id: string): Category[] => {
  const result: Category[] = []
  const walk = (parentId: string): void => {
    for (const category of categories) {
      if (category.id === parentId && !result.includes(category)) {
        result.push(category)
        categories.filter(child => child.parentId === parentId).forEach(child => walk(child.id))
      }
    }
  }
  walk(id)
  return result
}
