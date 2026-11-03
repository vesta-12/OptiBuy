/**
 * Synthetic data for the supplier cabinet mockups (docs/api/06-supplier.md, 03-catalog.md).
 * Every name, phone, BIN and price is invented (`isDemo`), none of it is market data. Types follow
 * the API contract by meaning; the places where the mock needs more than the contract are marked
 * «extension». Unknown values are `null`/'UNKNOWN' — never 0, «бесплатно» or «в наличии».
 */
import { demoCategories } from '~/mocks/catalog'
import type { MoneyValue, QuantityUnit } from '~/utils/format'

/** Fixed «today» of the demo, so «требует обновления» does not drift with the real clock. */
export const SUPPLIER_DEMO_TODAY = '2026-11-03'

export const kzt = (amount: number): MoneyValue => ({ amount: String(amount), currency: 'KZT' })

/* ------------------------------------------------------------------ packs and prices (D-16) */

export type MeasureUnit = 'L' | 'ML' | 'KG' | 'G' | 'PCS' | 'BUNCH' | 'BUNDLE'
export type PackKind = 'PIECE' | 'PACK' | 'BOX' | 'CRATE' | 'BAG' | 'BOTTLE' | 'CAN' | 'JAR' | 'BUNCH' | 'BUNDLE'
export type PriceBasis = 'PACK' | MeasureUnit
export type Availability = 'CONFIRMED' | 'UNKNOWN' | 'ABSENT'

/** «Ящик 6 × 1 л» = { kind: 'CRATE', innerCount: 6, content: { value: '1', unit: 'L' } }. */
export type OfferPack = {
  kind: PackKind
  innerCount: number
  content: { value: string, unit: MeasureUnit }
}

/** Extension: `per: null` is a price whose basis is not set yet (→ PRICE_BASIS_MISSING). */
export type OfferPrice = {
  /** `null` — «цена по запросу»; it is never 0. */
  amount: MoneyValue | null
  per: PriceBasis | null
}

export const PACK_KINDS: PackKind[] = ['CRATE', 'BOX', 'PACK', 'BAG', 'BOTTLE', 'CAN', 'JAR', 'BUNCH', 'BUNDLE', 'PIECE']
export const MEASURE_UNITS: MeasureUnit[] = ['L', 'ML', 'KG', 'G', 'PCS', 'BUNCH', 'BUNDLE']
/** Price bases the supplier can pick in the mockup (docs/api: «за упаковку» or per unit). */
export const PRICE_BASES: PriceBasis[] = ['PACK', 'L', 'KG', 'PCS']

const roundTo = (value: number, digits = 3): number => {
  const factor = 10 ** digits
  return Math.round(value * factor) / factor
}

export const contentNumber = (pack: OfferPack): number => Number(pack.content.value.replace(',', '.'))

export const isPackValid = (pack: OfferPack): boolean =>
  Number.isInteger(pack.innerCount) && pack.innerCount >= 1 && Number.isFinite(contentNumber(pack)) && contentNumber(pack) > 0

/** Whole volume of the pack = innerCount × content; ml and g are shown in l and kg from 1000. */
export const packTotal = (pack: OfferPack): { value: number, unit: MeasureUnit } => {
  const raw = roundTo(pack.innerCount * contentNumber(pack))
  if (pack.content.unit === 'ML' && raw >= 1000) {
    return { value: roundTo(raw / 1000), unit: 'L' }
  }
  if (pack.content.unit === 'G' && raw >= 1000) {
    return { value: roundTo(raw / 1000), unit: 'KG' }
  }
  return { value: raw, unit: pack.content.unit }
}

/** Price basis in the vocabulary of <OPrice>; bunch and bundle have no short unit there. */
export const priceBasisProp = (per: PriceBasis | null): 'total' | 'pack' | QuantityUnit => {
  switch (per) {
    case 'PACK': return 'pack'
    case 'L': return 'l'
    case 'ML': return 'ml'
    case 'KG': return 'kg'
    case 'G': return 'g'
    case 'PCS': return 'pcs'
    default: return 'total'
  }
}

/** Texts of packs, units and price bases (supplierCabinet.packKinds / units / per). */
export const useSupplierFormat = () => {
  const { t } = useI18n()
  const number = (value: number) => new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 3 }).format(value)
  const unitLabel = (unit: MeasureUnit) => t(`supplierCabinet.units.${unit}`)
  const kindLabel = (kind: PackKind) => t(`supplierCabinet.packKinds.${kind}`)
  const perLabel = (per: PriceBasis) => t(`supplierCabinet.per.${per}`)

  /** «Ящик 6 × 1 л», «Мешок 25 кг». */
  const packLabel = (pack: OfferPack): string => {
    const content = `${number(contentNumber(pack))} ${unitLabel(pack.content.unit)}`
    return pack.innerCount > 1 ? `${kindLabel(pack.kind)} ${pack.innerCount} × ${content}` : `${kindLabel(pack.kind)} ${content}`
  }
  /** «Ящик 6 × 1 л = 6 л»; a single item has no equation. */
  const packEquation = (pack: OfferPack): string => {
    if (!isPackValid(pack)) {
      return t('supplierCabinet.packInvalid')
    }
    const total = packTotal(pack)
    return pack.innerCount > 1 ? `${packLabel(pack)} = ${number(total.value)} ${unitLabel(total.unit)}` : packLabel(pack)
  }
  return { number, unitLabel, kindLabel, perLabel, packLabel, packEquation }
}

/* ------------------------------------------------------------------ verification (D-07) */

export type VerificationStatus = 'UNVERIFIED' | 'PENDING' | 'VERIFIED' | 'REJECTED'
export const VERIFICATION_STATUSES: VerificationStatus[] = ['UNVERIFIED', 'PENDING', 'VERIFIED', 'REJECTED']

const parseVerification = (value: unknown): VerificationStatus | null =>
  typeof value === 'string' && (VERIFICATION_STATUSES as string[]).includes(value) ? (value as VerificationStatus) : null

/**
 * Demo switch of the confirmation state (the real one comes from `SupplierOverview`).
 * `?verification=UNVERIFIED|PENDING|VERIFIED|REJECTED` sets it; the state survives navigation.
 */
export const useDemoVerification = () => {
  const route = useRoute()
  const queried = parseVerification(route.query.verification)
  const status = useState<VerificationStatus>('supplier-demo-verification', () => queried ?? 'VERIFIED')
  if (queried && queried !== status.value) {
    status.value = queried
  }
  return status
}

/** «Повторить» in the error state: drops `?state=` and stays on the page. */
export const useDemoRetry = () => {
  const route = useRoute()
  return () => navigateTo({ path: route.path, query: { ...route.query, state: undefined } }, { replace: true })
}

export type VerificationRequest = {
  id: string
  kind: 'VERIFY_ORGANIZATION' | 'CLAIM_PROFILE'
  claimedProfile: { id: string, name: string, bin: string | null } | null
  files: { name: string, size: number }[]
  comment: string | null
  status: 'PENDING' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN'
  /** The operator does not disclose internal notes: only a reason meant for the supplier. */
  decision: { reason: string | null, decidedAt: string } | null
  submittedBy: string
  submittedAt: string
}

export const demoVerificationRequests = (status: VerificationStatus): VerificationRequest[] => {
  const base = {
    kind: 'VERIFY_ORGANIZATION' as const,
    claimedProfile: null,
    submittedBy: 'Ержан Демо',
  }
  if (status === 'PENDING') {
    return [{
      ...base,
      id: 'vr-3',
      files: [{ name: 'prikaz-direktor.pdf', size: 482_000 }, { name: 'svidetelstvo-registracii.jpg', size: 1_240_000 }],
      comment: 'Директор — Ержан Демо, приказ и свидетельство приложены.',
      status: 'PENDING',
      decision: null,
      submittedAt: '2026-11-02T10:15:00Z',
    }]
  }
  if (status === 'VERIFIED') {
    return [{
      ...base,
      id: 'vr-2',
      files: [{ name: 'prikaz-direktor.pdf', size: 482_000 }],
      comment: null,
      status: 'APPROVED',
      decision: { reason: null, decidedAt: '2026-10-21T08:40:00Z' },
      submittedAt: '2026-10-19T12:05:00Z',
    }]
  }
  if (status === 'REJECTED') {
    return [{
      ...base,
      id: 'vr-1',
      files: [{ name: 'foto-dokumenta.jpg', size: 3_900_000 }],
      comment: null,
      status: 'REJECTED',
      decision: { reason: 'На фото не видно печати и подписи. Загрузите скан приказа или доверенности целиком.', decidedAt: '2026-10-30T09:00:00Z' },
      submittedAt: '2026-10-29T16:30:00Z',
    }]
  }
  return []
}

/** Profiles created by the operator that a supplier can ask to manage (F-SUP-03). */
export type UnmanagedProfile = {
  id: string
  name: string
  bin: string | null
  categories: string[]
  offersCount: number
  documentsCount: number
  hasDeliveryTerms: boolean
  source: string
}

export const demoUnmanagedProfiles: UnmanagedProfile[] = [
  { id: 'up-1', name: 'Поставщик D', bin: '000000000011', categories: ['Молочные продукты', 'Выпечка'], offersCount: 14, documentsCount: 2, hasDeliveryTerms: true, source: 'Открытый прайс, внесён оператором 12.10.2026' },
  { id: 'up-2', name: 'Поставщик E', bin: '000000000012', categories: ['Упаковка'], offersCount: 6, documentsCount: 0, hasDeliveryTerms: false, source: 'Прайс из источников, внесён оператором 20.10.2026' },
  { id: 'up-3', name: 'Поставщик F', bin: null, categories: ['Кофе и чай', 'Сиропы и напитки'], offersCount: 9, documentsCount: 1, hasDeliveryTerms: false, source: 'Открытые источники, внесён оператором 25.10.2026' },
]

/* ------------------------------------------------------------------ profile (S-01) */

export type ContactKind = 'WHATSAPP' | 'PHONE' | 'EMAIL' | 'TELEGRAM' | 'WEBSITE' | 'INSTAGRAM'
export const CONTACT_KINDS: ContactKind[] = ['WHATSAPP', 'PHONE', 'EMAIL', 'TELEGRAM', 'WEBSITE', 'INSTAGRAM']

export type ContactDraft = { kind: ContactKind, value: string, label: string, preferred: boolean }

export const demoSupplierProfile = {
  organizationName: 'Поставщик A',
  requisites: { legalName: 'ТОО «Поставщик A» (демо)', bin: '000000000001', address: 'Алматы, ул. Примерная, 1 (демо)' },
  descriptionRu: 'Молочные продукты, кофе и упаковка для кафе Алматы. Доставляем по районам города, заказы принимаем по WhatsApp.',
  descriptionKk: '',
  categoryIds: ['dairy', 'coffee', 'packaging'],
  contacts: [
    { kind: 'WHATSAPP', value: '+7 700 000 00 11', label: 'Отдел продаж', preferred: true },
    { kind: 'PHONE', value: '+7 700 000 00 11', label: '', preferred: false },
    { kind: 'EMAIL', value: 'sales-a@example.test', label: '', preferred: false },
  ] as ContactDraft[],
  publishedAt: '2026-10-21T08:40:00Z',
  updatedAt: '2026-10-28T09:00:00Z',
  version: 3,
}

export const categoryName = (id: string | null): string | null =>
  demoCategories.find(category => category.id === id)?.name ?? null

/* ------------------------------------------------------------------ documents (S-04, D-08, D-11) */

export type DocumentTypeCode = 'CONFORMITY_DECLARATION' | 'VET_CERT' | 'SANITARY_CONCLUSION' | 'SAFETY_PASSPORT' | 'QUALITY_CERT' | 'OTHER'
export const DOCUMENT_TYPES: DocumentTypeCode[] = ['CONFORMITY_DECLARATION', 'VET_CERT', 'SANITARY_CONCLUSION', 'SAFETY_PASSPORT', 'QUALITY_CERT', 'OTHER']

/** Demo list of required documents per category (D-08). The real list is a reference book of the operator. */
export const requiredDocumentsByCategory: Record<string, DocumentTypeCode[]> = {
  dairy: ['CONFORMITY_DECLARATION', 'VET_CERT'],
  coffee: ['CONFORMITY_DECLARATION'],
  syrup: ['CONFORMITY_DECLARATION'],
  bakery: ['CONFORMITY_DECLARATION', 'SANITARY_CONCLUSION'],
  packaging: [],
  cleaning: ['SAFETY_PASSPORT'],
}

export type DocumentVerification = {
  status: 'NOT_CHECKED' | 'VERIFIED' | 'REJECTED'
  registry: string | null
  checkedAt: string | null
  reason: string | null
}

export type SupplierDocument = {
  id: string
  title: string
  fileName: string
  fileType: 'pdf' | 'jpg' | 'png'
  type: DocumentTypeCode
  categoryIds: string[]
  offerIds: string[]
  issuedAt: string | null
  validUntil: string | null
  visibility: 'PUBLIC' | 'ON_REQUEST'
  verification: DocumentVerification
  archived: boolean
  createdAt: string
  version: number
}

const notChecked: DocumentVerification = { status: 'NOT_CHECKED', registry: null, checkedAt: null, reason: null }

export const demoDocuments = (): SupplierDocument[] => [
  {
    id: 'doc-1', title: 'Декларация о соответствии — молочная продукция', fileName: 'deklaraciya-moloko.pdf', fileType: 'pdf',
    type: 'CONFORMITY_DECLARATION', categoryIds: ['dairy'], offerIds: ['off-01', 'off-02', 'off-15'],
    issuedAt: '2026-03-10', validUntil: '2027-03-09', visibility: 'PUBLIC',
    verification: { status: 'VERIFIED', registry: 'реестру деклараций (демо)', checkedAt: '2026-10-22T11:00:00Z', reason: null },
    archived: false, createdAt: '2026-10-19T12:00:00Z', version: 2,
  },
  {
    id: 'doc-2', title: 'Ветеринарное свидетельство на молочную продукцию', fileName: 'vet-svidetelstvo.pdf', fileType: 'pdf',
    type: 'VET_CERT', categoryIds: ['dairy'], offerIds: [],
    issuedAt: '2026-06-01', validUntil: '2026-12-01', visibility: 'ON_REQUEST',
    verification: notChecked, archived: false, createdAt: '2026-10-19T12:10:00Z', version: 1,
  },
  {
    id: 'doc-3', title: 'Сертификат на кофе в зёрнах', fileName: 'sertifikat-kofe.jpg', fileType: 'jpg',
    type: 'CONFORMITY_DECLARATION', categoryIds: ['coffee'], offerIds: ['off-03'],
    issuedAt: null, validUntil: null, visibility: 'PUBLIC',
    verification: { status: 'REJECTED', registry: null, checkedAt: '2026-10-30T09:30:00Z', reason: 'Скан обрезан, не видно номера и срока действия. Загрузите документ целиком.' },
    archived: false, createdAt: '2026-10-29T15:00:00Z', version: 1,
  },
  {
    id: 'doc-4', title: 'Декларация о соответствии — сиропы', fileName: 'deklaraciya-siropy.pdf', fileType: 'pdf',
    type: 'CONFORMITY_DECLARATION', categoryIds: ['syrup'], offerIds: ['off-04'],
    issuedAt: '2025-09-30', validUntil: '2026-09-30', visibility: 'PUBLIC',
    verification: notChecked, archived: false, createdAt: '2026-10-19T12:20:00Z', version: 1,
  },
  {
    id: 'doc-5', title: 'Паспорт безопасности — средство для посуды', fileName: 'pasport-clean.pdf', fileType: 'pdf',
    type: 'SAFETY_PASSPORT', categoryIds: ['cleaning'], offerIds: ['off-12'],
    issuedAt: '2026-01-15', validUntil: null, visibility: 'PUBLIC',
    verification: { status: 'VERIFIED', registry: 'реестру паспортов безопасности (демо)', checkedAt: '2026-10-22T11:30:00Z', reason: null },
    archived: false, createdAt: '2026-10-19T12:30:00Z', version: 1,
  },
]

export const isDocumentExpired = (document: Pick<SupplierDocument, 'validUntil'>): boolean =>
  document.validUntil !== null && document.validUntil < SUPPLIER_DEMO_TODAY

/** A document covers a requirement while it is current: not archived, not expired, not rejected. */
export const documentCounts = (document: SupplierDocument): boolean =>
  !document.archived && !isDocumentExpired(document) && document.verification.status !== 'REJECTED'

export type DocumentRequirement = {
  categoryId: string
  categoryName: string
  type: DocumentTypeCode
  satisfiedBy: string[]
}

export const documentRequirements = (documents: SupplierDocument[], categoryIds: string[]): DocumentRequirement[] =>
  categoryIds.flatMap(categoryId => (requiredDocumentsByCategory[categoryId] ?? []).map(type => ({
    categoryId,
    categoryName: categoryName(categoryId) ?? categoryId,
    type,
    satisfiedBy: documents.filter(doc => doc.type === type && doc.categoryIds.includes(categoryId) && documentCounts(doc)).map(doc => doc.id),
  })))

export const missingDocumentTypes = (documents: SupplierDocument[], categoryId: string | null): DocumentTypeCode[] =>
  categoryId === null
    ? []
    : documentRequirements(documents, [categoryId]).filter(requirement => requirement.satisfiedBy.length === 0).map(requirement => requirement.type)

/* ------------------------------------------------------------------ offers (S-03, D-08, D-09) */

export type OfferStatus = 'DRAFT' | 'PUBLISHED' | 'ARCHIVED'
export type MatchReview = 'AUTO' | 'PENDING_REVIEW' | 'CONFIRMED'
export type PublishIssueCode = 'PRICE_BASIS_MISSING' | 'PACK_INVALID' | 'CATEGORY_REQUIRED' | 'NOT_VERIFIED'

export type SupplierOffer = {
  id: string
  title: string
  brand: string | null
  sku: string | null
  categoryId: string | null
  /** Catalog product proposed by the supplier or found by the system; `null` — not matched yet. */
  productId: string | null
  pack: OfferPack
  price: OfferPrice
  priceValidUntil: string | null
  availability: Availability
  priceUpdatedAt: string | null
  availabilityUpdatedAt: string | null
  status: OfferStatus
  matchReview: MatchReview
  version: number
}

const makeOffer = (o: Omit<SupplierOffer, 'version' | 'availabilityUpdatedAt'> & { availabilityUpdatedAt?: string | null }): SupplierOffer => ({
  availabilityUpdatedAt: o.priceUpdatedAt,
  version: 1,
  ...o,
})

const UPDATED = '2026-10-28T09:00:00Z'

export const demoOffers = (): SupplierOffer[] => [
  makeOffer({ id: 'off-01', title: 'Молоко 3,2% 1 л', brand: 'Daily', sku: 'DA-0301', categoryId: 'dairy', productId: 'milk', pack: { kind: 'CRATE', innerCount: 12, content: { value: '1', unit: 'L' } }, price: { amount: kzt(7200), per: 'PACK' }, priceValidUntil: '2026-11-20', availability: 'CONFIRMED', priceUpdatedAt: UPDATED, status: 'PUBLISHED', matchReview: 'CONFIRMED' }),
  makeOffer({ id: 'off-02', title: 'Сливки 10% 1 л', brand: 'Daily', sku: 'DA-0410', categoryId: 'dairy', productId: 'cream', pack: { kind: 'CRATE', innerCount: 10, content: { value: '1', unit: 'L' } }, price: { amount: kzt(8900), per: 'PACK' }, priceValidUntil: '2026-11-12', availability: 'CONFIRMED', priceUpdatedAt: UPDATED, status: 'PUBLISHED', matchReview: 'CONFIRMED' }),
  makeOffer({ id: 'off-03', title: 'Кофе в зёрнах Espresso Blend', brand: 'Roast Lab', sku: 'RL-100', categoryId: 'coffee', productId: 'coffee', pack: { kind: 'BAG', innerCount: 1, content: { value: '1', unit: 'KG' } }, price: { amount: kzt(8900), per: 'KG' }, priceValidUntil: '2026-10-25', availability: 'CONFIRMED', priceUpdatedAt: '2026-10-11T09:00:00Z', status: 'PUBLISHED', matchReview: 'CONFIRMED' }),
  makeOffer({ id: 'off-04', title: 'Сироп ванильный 1 л', brand: 'Flavor', sku: 'FL-021', categoryId: 'syrup', productId: 'syrup', pack: { kind: 'BOTTLE', innerCount: 1, content: { value: '1', unit: 'L' } }, price: { amount: kzt(4200), per: 'PACK' }, priceValidUntil: '2026-11-30', availability: 'UNKNOWN', priceUpdatedAt: UPDATED, status: 'PUBLISHED', matchReview: 'AUTO' }),
  makeOffer({ id: 'off-05', title: 'Сироп карамельный 1 л', brand: 'Flavor', sku: 'FL-022', categoryId: 'syrup', productId: null, pack: { kind: 'BOTTLE', innerCount: 1, content: { value: '1', unit: 'L' } }, price: { amount: null, per: 'PACK' }, priceValidUntil: null, availability: 'UNKNOWN', priceUpdatedAt: null, status: 'PUBLISHED', matchReview: 'PENDING_REVIEW' }),
  makeOffer({ id: 'off-06', title: 'Стаканы бумажные 350 мл', brand: 'Paper Co.', sku: 'PC-350', categoryId: 'packaging', productId: 'cups', pack: { kind: 'PACK', innerCount: 50, content: { value: '1', unit: 'PCS' } }, price: { amount: kzt(2250), per: 'PACK' }, priceValidUntil: '2026-11-18', availability: 'CONFIRMED', priceUpdatedAt: UPDATED, status: 'PUBLISHED', matchReview: 'CONFIRMED' }),
  makeOffer({ id: 'off-07', title: 'Крышки для стаканов 90 мм', brand: 'Paper Co.', sku: 'PC-L90', categoryId: 'packaging', productId: 'lids', pack: { kind: 'BOX', innerCount: 20, content: { value: '50', unit: 'PCS' } }, price: { amount: kzt(18500), per: 'PACK' }, priceValidUntil: '2026-10-20', availability: 'UNKNOWN', priceUpdatedAt: '2026-10-05T09:00:00Z', status: 'PUBLISHED', matchReview: 'CONFIRMED' }),
  makeOffer({ id: 'off-08', title: 'Круассан сливочный 70 г', brand: 'Bakery House', sku: 'BH-070', categoryId: 'bakery', productId: 'pastry', pack: { kind: 'BOX', innerCount: 24, content: { value: '70', unit: 'G' } }, price: { amount: kzt(9600), per: 'PACK' }, priceValidUntil: '2026-11-10', availability: 'CONFIRMED', priceUpdatedAt: UPDATED, status: 'DRAFT', matchReview: 'AUTO' }),
  makeOffer({ id: 'off-09', title: 'Вода питьевая 19 л', brand: 'Aqua', sku: 'AQ-19', categoryId: 'syrup', productId: 'water', pack: { kind: 'BOTTLE', innerCount: 1, content: { value: '19', unit: 'L' } }, price: { amount: kzt(1100), per: null }, priceValidUntil: '2026-11-15', availability: 'UNKNOWN', priceUpdatedAt: UPDATED, status: 'DRAFT', matchReview: 'AUTO' }),
  makeOffer({ id: 'off-10', title: 'Укроп свежий, пучок', brand: null, sku: 'ZE-001', categoryId: null, productId: null, pack: { kind: 'BUNCH', innerCount: 1, content: { value: '100', unit: 'G' } }, price: { amount: kzt(250), per: 'PACK' }, priceValidUntil: null, availability: 'UNKNOWN', priceUpdatedAt: UPDATED, status: 'DRAFT', matchReview: 'PENDING_REVIEW' }),
  makeOffer({ id: 'off-11', title: 'Контейнер бумажный 750 мл', brand: 'Paper Co.', sku: 'PC-C750', categoryId: 'packaging', productId: 'container', pack: { kind: 'PACK', innerCount: 0, content: { value: '1', unit: 'PCS' } }, price: { amount: kzt(4800), per: 'PACK' }, priceValidUntil: '2026-11-25', availability: 'UNKNOWN', priceUpdatedAt: UPDATED, status: 'DRAFT', matchReview: 'AUTO' }),
  makeOffer({ id: 'off-12', title: 'Средство для посуды 5 л', brand: 'Clean', sku: 'CL-5', categoryId: 'cleaning', productId: 'cleaner', pack: { kind: 'CAN', innerCount: 1, content: { value: '5', unit: 'L' } }, price: { amount: kzt(3100), per: 'PACK' }, priceValidUntil: '2026-11-25', availability: 'CONFIRMED', priceUpdatedAt: UPDATED, status: 'PUBLISHED', matchReview: 'CONFIRMED' }),
  makeOffer({ id: 'off-13', title: 'Сахар белый, мешок', brand: 'Pantry', sku: 'PT-25', categoryId: 'coffee', productId: 'sugar', pack: { kind: 'BAG', innerCount: 1, content: { value: '25', unit: 'KG' } }, price: { amount: kzt(19500), per: 'PACK' }, priceValidUntil: '2026-10-30', availability: 'ABSENT', priceUpdatedAt: '2026-10-15T09:00:00Z', status: 'PUBLISHED', matchReview: 'CONFIRMED' }),
  makeOffer({ id: 'off-14', title: 'Чай чёрный листовой 250 г', brand: 'Leaf', sku: 'LF-250', categoryId: 'coffee', productId: 'tea', pack: { kind: 'BOX', innerCount: 20, content: { value: '250', unit: 'G' } }, price: { amount: kzt(9800), per: 'PACK' }, priceValidUntil: null, availability: 'UNKNOWN', priceUpdatedAt: '2026-08-01T09:00:00Z', status: 'ARCHIVED', matchReview: 'CONFIRMED' }),
  makeOffer({ id: 'off-15', title: 'Сливки 20% 1 л', brand: 'Daily', sku: 'DA-0420', categoryId: 'dairy', productId: null, pack: { kind: 'CRATE', innerCount: 10, content: { value: '1', unit: 'L' } }, price: { amount: kzt(9400), per: 'PACK' }, priceValidUntil: '2026-11-22', availability: 'CONFIRMED', priceUpdatedAt: UPDATED, status: 'PUBLISHED', matchReview: 'PENDING_REVIEW' }),
]

export const isOfferExpired = (offer: Pick<SupplierOffer, 'priceValidUntil' | 'status'>): boolean =>
  offer.status !== 'ARCHIVED' && offer.priceValidUntil !== null && offer.priceValidUntil < SUPPLIER_DEMO_TODAY

export const isOfferUnmatched = (offer: Pick<SupplierOffer, 'productId' | 'matchReview'>): boolean =>
  offer.productId === null || offer.matchReview === 'PENDING_REVIEW'

/** Reasons why publication would be rejected (docs/api/06-supplier.md → «Публикация отклоняется»). */
export const offerPublishIssues = (offer: SupplierOffer, verified: boolean): PublishIssueCode[] => {
  const issues: PublishIssueCode[] = []
  if (!verified) {
    issues.push('NOT_VERIFIED')
  }
  if (offer.price.amount !== null && offer.price.per === null) {
    issues.push('PRICE_BASIS_MISSING')
  }
  if (!isPackValid(offer.pack)) {
    issues.push('PACK_INVALID')
  }
  if (offer.categoryId === null) {
    issues.push('CATEGORY_REQUIRED')
  }
  return issues
}

/* ------------------------------------------------------------------ delivery (D-09, OPEN-05) */

export type Weekday = 'MON' | 'TUE' | 'WED' | 'THU' | 'FRI' | 'SAT' | 'SUN'
export const WEEKDAYS: Weekday[] = ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN']

export type CostKind = 'UNKNOWN' | 'FIXED' | 'FREE' | 'FREE_FROM' | 'BY_AGREEMENT'
export const COST_KINDS: CostKind[] = ['UNKNOWN', 'FIXED', 'FREE', 'FREE_FROM', 'BY_AGREEMENT']

export type ZoneDraft = {
  zoneId: string
  zoneName: string
  /** Not in the list of served zones → coverage «NO». */
  served: boolean
  costKind: CostKind
  fixedCost: number | null
  freeFrom: number | null
  belowCost: number | null
  leadTimeDays: number | null
  deliveryDays: Weekday[]
  /** «14:00» or an empty string. */
  cutoffTime: string
}

export type MinimumOrderDraft = {
  kind: 'UNKNOWN' | 'NONE' | 'AMOUNT'
  amount: number | null
  includesDelivery: 'UNKNOWN' | 'YES' | 'NO'
}

export type DeliveryDraft = {
  zones: ZoneDraft[]
  minimumOrder: MinimumOrderDraft
  notesRu: string
  notesKk: string
  updatedAt: string | null
  version: number
}

const zone = (zoneId: string, zoneName: string, patch: Partial<ZoneDraft> = {}): ZoneDraft => ({
  zoneId,
  zoneName,
  served: false,
  costKind: 'UNKNOWN',
  fixedCost: null,
  freeFrom: null,
  belowCost: null,
  leadTimeDays: null,
  deliveryDays: [],
  cutoffTime: '',
  ...patch,
})

/** Eight districts of Almaty (docs/api/02-reference.md → delivery-zones). */
export const demoDelivery = (): DeliveryDraft => ({
  zones: [
    zone('zone-alatau', 'Алатауский район'),
    zone('zone-almaly', 'Алмалинский район', { served: true, costKind: 'FIXED', fixedCost: 2500, leadTimeDays: 1, deliveryDays: ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT'], cutoffTime: '14:00' }),
    zone('zone-auezov', 'Ауэзовский район', { served: true, costKind: 'UNKNOWN', leadTimeDays: 2, deliveryDays: ['TUE', 'THU'] }),
    zone('zone-bostandyk', 'Бостандыкский район', { served: true, costKind: 'BY_AGREEMENT', leadTimeDays: 2 }),
    zone('zone-zhetysu', 'Жетысуский район'),
    zone('zone-medeu', 'Медеуский район', { served: true, costKind: 'FREE_FROM', freeFrom: 30000, belowCost: 2500, leadTimeDays: 1, deliveryDays: ['MON', 'WED', 'FRI'], cutoffTime: '12:00' }),
    zone('zone-nauryzbay', 'Наурызбайский район'),
    zone('zone-turksib', 'Турксибский район'),
  ],
  minimumOrder: { kind: 'AMOUNT', amount: 10000, includesDelivery: 'UNKNOWN' },
  notesRu: 'Заказы после времени отсечки доставляем на следующий рабочий день.',
  notesKk: '',
  updatedAt: '2026-10-20T10:00:00Z',
  version: 4,
})

/** Gaps in delivery terms for the overview: what a cafe would see as «не указано». */
export const deliveryGaps = (delivery: DeliveryDraft) => {
  const served = delivery.zones.filter(item => item.served)
  return {
    servedCount: served.length,
    unknownCostCount: served.filter(item => item.costKind === 'UNKNOWN').length,
    minimumUnknown: delivery.minimumOrder.kind === 'UNKNOWN',
  }
}

/* ------------------------------------------------------------------ overview (F-SUP-10, K-1) */

export type OfferCounts = {
  total: number
  published: number
  draft: number
  needsUpdate: number
  unknownPrice: number
  unmatched: number
}

/** Counts exactly as `SupplierOverview.offers`; archived offers are not counted. */
export const offerCounts = (offers: SupplierOffer[]): OfferCounts => {
  const live = offers.filter(item => item.status !== 'ARCHIVED')
  return {
    total: live.length,
    published: live.filter(item => item.status === 'PUBLISHED').length,
    draft: live.filter(item => item.status === 'DRAFT').length,
    needsUpdate: live.filter(isOfferExpired).length,
    unknownPrice: live.filter(item => item.price.amount === null).length,
    unmatched: live.filter(isOfferUnmatched).length,
  }
}

/** Facts instead of a rating (K-1, variant «а»): dates and counts, no score. Which facts to show awaits the K-1 decision. */
export const supplierDataFacts = (offers: SupplierOffer[], documents: SupplierDocument[], delivery: DeliveryDraft) => {
  const live = offers.filter(item => item.status !== 'ARCHIVED')
  const current = documents.filter(item => !item.archived)
  return {
    priceListUpdatedAt: live.map(item => item.priceUpdatedAt).filter((value): value is string => value !== null).sort().at(-1) ?? null,
    offersTotal: live.length,
    offersWithKnownPrice: live.filter(item => item.price.amount !== null).length,
    offersNeedingUpdate: live.filter(isOfferExpired).length,
    deliveryTermsUpdatedAt: delivery.updatedAt,
    documentsProvided: current.length,
    documentsVerified: current.filter(item => item.verification.status === 'VERIFIED').length,
  }
}
