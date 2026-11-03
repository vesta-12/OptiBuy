/**
 * Synthetic data for the cafe home, catalog and supplier pages (mockups, group "cafe discovery").
 * Everything here is invented: suppliers are «Поставщик A/B/C», phones are +7 700 000 00 xx, mails are
 * @example.test, dates are fixed. NOT market data and NOT an API response.
 * Real screens read docs/api/03-catalog.md (`/catalog/suppliers/{id}`, `…/documents`, `delivery-terms`);
 * the types below mirror those contracts so the mock can be swapped for the request.
 * Unknown facts stay `null` / 'UNKNOWN' — never 0, «бесплатно» or «в наличии».
 */
import type { DocumentView, OfferSummary } from '~/utils/catalog-view'
import type { MoneyValue } from '~/utils/format'
import { DEMO_CART_ID, type DemoCart, useDemoCart } from './cart'
import {
  DEMO_DATE,
  demoSuppliers,
  offersForProduct,
  productById,
  supplierById,
  unitPriceOf,
  type DemoOffer,
  type DemoProduct,
  type DemoSupplier,
} from './catalog'

const kzt = (amount: number): MoneyValue => ({ amount, currency: 'KZT' })

/* ---------------------------------------------------------------- quantity helpers */

/** Step of the quick quantity control: whole packs of paper goods are bought by 50, tea by 250 g. */
export const quantityStep = (product: DemoProduct): number => {
  if (product.unit === 'pcs') {
    if (product.defaultQuantity >= 100) {
      return 50
    }
    return product.defaultQuantity >= 50 ? 25 : 1
  }
  return product.defaultQuantity < 2 ? 0.25 : 1
}

/* ---------------------------------------------------------------- "my suppliers" (C-05) */

/**
 * The cafe's own choice of suppliers («Мой поставщик» is NOT a reliability verdict). The seed
 * comes from `demoSuppliers[].mine`; adding one on a profile page is kept here for the session.
 * The `/my-suppliers` mockup keeps its own data and is not synchronised with this list.
 */
export const useDemoMySuppliers = () => {
  const overrides = useState<Record<string, boolean>>('demo-discovery-my-suppliers', () => ({}))

  const isMine = (supplierId: string): boolean => overrides.value[supplierId] ?? supplierById(supplierId)?.mine ?? false
  const mine = computed<DemoSupplier[]>(() => demoSuppliers.filter(supplier => isMine(supplier.id)))
  const add = (supplierId: string) => {
    overrides.value = { ...overrides.value, [supplierId]: true }
  }

  return { isMine, mine, add }
}

/* ---------------------------------------------------------------- delivery terms (C-09, D-13) */

export type Tri = 'YES' | 'NO' | 'UNKNOWN'
export type Weekday = 'MON' | 'TUE' | 'WED' | 'THU' | 'FRI' | 'SAT' | 'SUN'

export type DeliveryCostRule
  = | { kind: 'FIXED', cost: MoneyValue }
  /** Free only when the supplier states it explicitly. */
    | { kind: 'FREE' }
    | { kind: 'FREE_FROM', threshold: MoneyValue, otherwise: MoneyValue | null }
    | { kind: 'BY_AGREEMENT' }
    | { kind: 'UNKNOWN' }

export type ZoneTerms = {
  zoneName: string
  /** The supplier serves the whole city (every branch zone). */
  cityWide?: boolean
  cost: DeliveryCostRule
  /** Minimum days from the order to the delivery; `null` = not specified. */
  leadTimeDays: number | null
  deliveryDays: Weekday[] | null
  /** «16:00» — the order must be placed before this time. */
  cutoffTime: string | null
}

export type MinimumOrder
  = | { kind: 'NONE' }
    | { kind: 'AMOUNT', amount: MoneyValue, includesDelivery: Tri }
    | { kind: 'UNKNOWN' }

export type DemoDeliveryTerms = {
  zones: ZoneTerms[]
  minimumOrder: MinimumOrder
  notes: string | null
  /** `null` = the date of the terms is unknown. */
  updatedAt: string | null
  source: string
}

const WORKDAYS: Weekday[] = ['MON', 'TUE', 'WED', 'THU', 'FRI']

const DELIVERY_TERMS: Record<string, DemoDeliveryTerms> = {
  'sup-a': {
    zones: [
      { zoneName: 'Алмалинский район', cost: { kind: 'FIXED', cost: kzt(2500) }, leadTimeDays: 1, deliveryDays: WORKDAYS, cutoffTime: '16:00' },
      { zoneName: 'Медеуский район', cost: { kind: 'FIXED', cost: kzt(2500) }, leadTimeDays: 1, deliveryDays: WORKDAYS, cutoffTime: '16:00' },
    ],
    minimumOrder: { kind: 'AMOUNT', amount: kzt(10000), includesDelivery: 'NO' },
    notes: 'Доставка 2 500 ₸ на заказ, а не на позицию.',
    updatedAt: DEMO_DATE,
    source: 'Демонстрационный прайс',
  },
  'sup-b': {
    zones: [
      { zoneName: 'Алматы', cityWide: true, cost: { kind: 'BY_AGREEMENT' }, leadTimeDays: null, deliveryDays: null, cutoffTime: null },
    ],
    minimumOrder: { kind: 'AMOUNT', amount: kzt(12000), includesDelivery: 'UNKNOWN' },
    notes: null,
    updatedAt: null,
    source: 'Открытый прайс из источников',
  },
  'sup-c': {
    zones: [
      { zoneName: 'Весь город', cityWide: true, cost: { kind: 'FREE' }, leadTimeDays: 2, deliveryDays: null, cutoffTime: null },
    ],
    minimumOrder: { kind: 'AMOUNT', amount: kzt(15000), includesDelivery: 'NO' },
    notes: 'Бесплатная доставка указана в личном прайсе вашего кафе.',
    updatedAt: DEMO_DATE,
    source: 'Личный демопрайс · только ваше кафе',
  },
}

const UNKNOWN_TERMS: DemoDeliveryTerms = {
  zones: [],
  minimumOrder: { kind: 'UNKNOWN' },
  notes: null,
  updatedAt: null,
  source: 'Не указан',
}

export const deliveryTermsFor = (supplierId: string): DemoDeliveryTerms => DELIVERY_TERMS[supplierId] ?? UNKNOWN_TERMS

export type BranchDelivery = { coverage: Tri, terms: ZoneTerms | null }

/**
 * Whether the supplier delivers to the zone of a branch (`forBranch` of the API).
 * A branch without a zone (or a supplier without listed zones) is UNKNOWN — never guessed as YES.
 */
export const deliveryForBranch = (supplierId: string, branchZone: string | null): BranchDelivery => {
  const { zones } = deliveryTermsFor(supplierId)
  if (!branchZone || zones.length === 0) {
    return { coverage: 'UNKNOWN', terms: null }
  }
  const terms = zones.find(zone => zone.cityWide || zone.zoneName === branchZone) ?? null
  return terms ? { coverage: 'YES', terms } : { coverage: 'NO', terms: null }
}

export type CoverageBadge = {
  /** Key under `catalogPages.coverage.*`. «Unknown» has two different causes, so it has two texts. */
  key: 'YES' | 'NO' | 'UNKNOWN_BRANCH' | 'UNKNOWN_SUPPLIER'
  tone: 'success' | 'error' | 'warn'
  icon: 'check' | 'x' | 'question'
}

/** How a coverage fact is shown: never a green tick without a known zone on both sides. */
export const coverageBadge = (coverage: Tri, branchZone: string | null): CoverageBadge => {
  if (coverage === 'YES') {
    return { key: 'YES', tone: 'success', icon: 'check' }
  }
  if (coverage === 'NO') {
    return { key: 'NO', tone: 'error', icon: 'x' }
  }
  return { key: branchZone ? 'UNKNOWN_SUPPLIER' : 'UNKNOWN_BRANCH', tone: 'warn', icon: 'question' }
}

/** The product has at least one offer from a supplier that is known to deliver to the zone. */
export const productHasOfferInZone = (productId: string, branchZone: string | null): boolean =>
  offersForProduct(productId).some(offer => deliveryForBranch(offer.supplierId, branchZone).coverage === 'YES')

/* ---------------------------------------------------------------- catalog card summary */

/**
 * Same as `offerSummaryFor` from `catalog.ts`, but over the offers that pass `keep`
 * (e.g. «Только мои поставщики»): a filtered list must not show a price from a supplier the
 * filter has excluded. Offers with an unknown price are counted, never priced as 0.
 */
export const scopedOfferSummary = (productId: string, keep: (offer: DemoOffer) => boolean): OfferSummary => {
  const offers = offersForProduct(productId).filter(keep)
  const cheapest = offers
    .filter(offer => offer.packPrice !== null)
    .sort((a, b) => Number(unitPriceOf(a)!.amount) - Number(unitPriceOf(b)!.amount))[0]
  return {
    offersCount: offers.length,
    pack: cheapest?.pack,
    packPrice: cheapest?.packPrice ?? null,
    unitPrice: cheapest ? unitPriceOf(cheapest) : null,
    unit: productById(productId)?.unit,
    priceStatus: cheapest?.priceStatus ?? 'unknown',
    priceSource: cheapest?.source,
    priceUpdatedAt: cheapest?.updatedAt,
    availability: cheapest?.availability ?? 'unknown',
  }
}

/* ---------------------------------------------------------------- supplier documents (C-09, S-04) */

/**
 * «Предоставлено поставщиком» (provided) ≠ «Проверено» (verified). A restricted document without a
 * file is `available: false` (ON_REQUEST): it is listed but never looks opened or verified.
 */
const DOCUMENTS: Record<string, DocumentView[]> = {
  'sup-a': [
    {
      id: 'doc-a-registration',
      title: 'Свидетельство о регистрации (демо)',
      fileType: 'pdf',
      issuedAt: '2025-02-10',
      validUntil: null,
      status: 'provided',
      source: 'Загружено поставщиком',
      updatedAt: '2026-10-20',
      visibility: 'public',
      available: true,
    },
    {
      id: 'doc-a-declaration',
      title: 'Декларация соответствия на молочную продукцию (демо)',
      fileType: 'pdf',
      related: ['Молочные продукты'],
      issuedAt: '2026-03-12',
      validUntil: '2027-03-11',
      status: 'verified',
      source: 'Демонстрационный реестр деклараций',
      updatedAt: '2026-10-22',
      visibility: 'public',
      available: true,
    },
    {
      id: 'doc-a-contract',
      title: 'Типовой договор поставки (демо)',
      fileType: 'pdf',
      status: 'provided',
      visibility: 'restricted',
      available: false,
    },
  ],
  'sup-b': [],
  'sup-c': [
    {
      id: 'doc-c-packaging',
      title: 'Сертификат на упаковочные материалы (демо)',
      fileType: 'pdf',
      related: ['Упаковка'],
      issuedAt: '2026-05-04',
      validUntil: null,
      status: 'provided',
      source: 'Загружено поставщиком',
      updatedAt: '2026-10-25',
      visibility: 'public',
      available: true,
    },
  ],
}

export const documentsFor = (supplierId: string): DocumentView[] => DOCUMENTS[supplierId] ?? []

/* ---------------------------------------------------------------- previous purchases (C-04) */

export type PreviousPurchase = {
  id: string
  name: string
  /** Fixed demo date of the purchase. */
  date: string
  items: { productId: string, quantity: number }[]
}

export const demoPreviousPurchases: PreviousPurchase[] = [
  {
    id: 'prev-coffee-station',
    name: 'Кофейная станция',
    date: '2026-10-21T10:00:00Z',
    items: [
      { productId: 'milk', quantity: 24 },
      { productId: 'coffee', quantity: 3 },
      { productId: 'syrup', quantity: 2 },
      { productId: 'cups', quantity: 300 },
    ],
  },
  {
    id: 'prev-packaging',
    name: 'Упаковка и чистота',
    date: '2026-10-14T10:00:00Z',
    items: [
      { productId: 'cups', quantity: 500 },
      { productId: 'lids', quantity: 500 },
      { productId: 'cleaner', quantity: 5 },
    ],
  },
]

/* ---------------------------------------------------------------- drafts (C-01, C-04) */

/**
 * The demo keeps ONE draft (`useDemoCart`). Starting a new purchase or repeating an old one replaces
 * it with a fresh draft: no prices, availability or confirmations are copied (C-04). In the real
 * product the previous draft stays in «Закупки» and a new one is created next to it.
 */
export const useDemoDrafts = () => {
  const { cart } = useDemoCart()

  const start = (title: string, items: PreviousPurchase['items'] = []) => {
    const next: DemoCart = {
      id: DEMO_CART_ID,
      title,
      status: 'draft',
      items: items.flatMap(({ productId, quantity }) => {
        const product = productById(productId)
        return product
          ? [{ id: `it-${productId}`, productId, name: product.name, quantity, unit: product.unit, requiredBrand: null, allowAnalogs: false, allowOverbuy: false, note: null }]
          : []
      }),
      constraints: { deliveryDate: null, supplierMode: 'any', selectedSupplierIds: [], maxSuppliers: null },
      updatedAt: new Date().toISOString(),
    }
    cart.value = next
  }

  return { start }
}
