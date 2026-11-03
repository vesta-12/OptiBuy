/**
 * Synthetic data for «Мои поставщики» and reports (mockups of C-05, T-05, F-REL-01…05, F-REP-01…02).
 * Everything here is invented: suppliers A/B/C come from `~/mocks/catalog`, the private record
 * «Фермер Иван» and all prices, contacts (+7 700 000 00 xx, @example.test) and dates are demo.
 * Real screens read docs/api/05-relationships.md and docs/api/09-reports.md; the server decides
 * who may see what. All of it is PRIVATE to the cafe: a supplier never learns it was added.
 * Unknown facts stay `null`/'unknown' — never 0, «бесплатно» or «в наличии».
 */
import { demoBranches } from '~/mocks/session'
import { demoCategories, demoSuppliers, productById, supplierById, DEMO_DATE } from '~/mocks/catalog'
import { contactHref, type PackSpec, type SupplierContact } from '~/utils/catalog-view'
import type { MoneyValue } from '~/utils/format'
import type { IconName } from '~/utils/icons'
import type { AvailabilityStatus, RequestStatus } from '~/utils/status'

/** Fixed «today» of the demo, so period presets do not drift with the real clock. */
export const DEMO_TODAY = '2026-11-03'

const kzt = (amount: number): MoneyValue => ({ amount, currency: 'KZT' })

/* ------------------------------------------------------------------ contacts */

export type PersonalContactKind = 'whatsapp' | 'phone' | 'email' | 'telegram'

/** docs/api/03-catalog.md `Contact` (the kinds a cafe can add by hand). */
export type PersonalContact = {
  id: string
  kind: PersonalContactKind
  value: string
  /** «Менеджер Марат»; null when not given. */
  label: string | null
}

export const CONTACT_KINDS: PersonalContactKind[] = ['whatsapp', 'phone', 'email', 'telegram']

export const contactIcon: Record<PersonalContactKind, IconName> = {
  whatsapp: 'external',
  phone: 'phone',
  email: 'mail',
  telegram: 'external',
}

/** Keyboard type for the value field of each contact kind. */
export const contactInputMode: Record<PersonalContactKind, 'tel' | 'email' | 'text'> = {
  whatsapp: 'tel',
  phone: 'tel',
  email: 'email',
  telegram: 'text',
}

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/
const PHONE_PATTERN = /^[+\d][\d\s()-]*$/
const TELEGRAM_PATTERN = /^@?[A-Za-z0-9_]{5,32}$/

export type ContactIssue = 'empty' | 'phone' | 'email' | 'telegram'

/** Checks the value for its kind; `null` means it is fine. Messages come from the page (i18n). */
export const contactValueIssue = (kind: PersonalContactKind, rawValue: string): ContactIssue | null => {
  const value = rawValue.trim()
  if (!value) {
    return 'empty'
  }
  if (kind === 'email') {
    return EMAIL_PATTERN.test(value) ? null : 'email'
  }
  if (kind === 'telegram') {
    return TELEGRAM_PATTERN.test(value) ? null : 'telegram'
  }
  const digits = value.replace(/\D/g, '')
  return PHONE_PATTERN.test(value) && digits.length >= 10 && digits.length <= 15 ? null : 'phone'
}

/** Link for a contact, or `null` when the stored value cannot form one (nothing is invented). */
export const personalContactHref = (contact: Pick<PersonalContact, 'kind' | 'value'>): string | null => {
  if (contact.kind === 'telegram') {
    const name = contact.value.trim().replace(/^@/, '')
    return name ? `https://t.me/${name}` : null
  }
  return contactHref({ channel: contact.kind, value: contact.value })
}

/* ------------------------------------------------------------------ private terms */

export type DeliveryCostRule
  = | { kind: 'fixed', amount: number }
    /** Free — only when the supplier explicitly confirmed it. */
    | { kind: 'free' }
    /** `otherwise: null` = the cost below the threshold is unknown. */
    | { kind: 'free_from', threshold: number, otherwise: number | null }
    | { kind: 'by_agreement' }
    | { kind: 'unknown' }

export type Tri = 'yes' | 'no' | 'unknown'

export type MinimumOrderRule
  = | { kind: 'none' }
    | { kind: 'amount', amount: number, includesDelivery: Tri }
    | { kind: 'unknown' }

/** docs/api/05-relationships.md `PrivateTerms`. Discount and payment terms are text only. */
export type PrivateTerms = {
  discountNote: string | null
  paymentTerms: string | null
  /** When set, replaces the PUBLIC delivery terms in this cafe's calculations only. */
  delivery: { cost: DeliveryCostRule, minimumOrder: MinimumOrderRule } | null
  /** YYYY-MM-DD */
  validUntil: string | null
  notes: string | null
}

/** Flat shape of the terms form (switches and selects instead of nested unions). */
export type TermsFormValues = {
  discountNote: string
  paymentTerms: string
  overrideDelivery: boolean
  costKind: DeliveryCostRule['kind']
  costAmount: number | null
  freeFromThreshold: number | null
  freeFromOtherwise: number | null
  minKind: MinimumOrderRule['kind']
  minAmount: number | null
  minIncludesDelivery: Tri
  validUntil: string
  notes: string
}

export const emptyTermsForm = (): TermsFormValues => ({
  discountNote: '',
  paymentTerms: '',
  overrideDelivery: false,
  costKind: 'unknown',
  costAmount: null,
  freeFromThreshold: null,
  freeFromOtherwise: null,
  minKind: 'unknown',
  minAmount: null,
  minIncludesDelivery: 'unknown',
  validUntil: '',
  notes: '',
})

export const termsToForm = (terms: PrivateTerms | null): TermsFormValues => {
  const values = emptyTermsForm()
  if (!terms) {
    return values
  }
  values.discountNote = terms.discountNote ?? ''
  values.paymentTerms = terms.paymentTerms ?? ''
  values.validUntil = terms.validUntil ?? ''
  values.notes = terms.notes ?? ''
  if (terms.delivery) {
    const { cost, minimumOrder } = terms.delivery
    values.overrideDelivery = true
    values.costKind = cost.kind
    if (cost.kind === 'fixed') {
      values.costAmount = cost.amount
    }
    if (cost.kind === 'free_from') {
      values.freeFromThreshold = cost.threshold
      values.freeFromOtherwise = cost.otherwise
    }
    values.minKind = minimumOrder.kind
    if (minimumOrder.kind === 'amount') {
      values.minAmount = minimumOrder.amount
      values.minIncludesDelivery = minimumOrder.includesDelivery
    }
  }
  return values
}

const textOrNull = (value: string): string | null => value.trim() || null

export const formToTerms = (values: TermsFormValues): PrivateTerms | null => {
  let delivery: PrivateTerms['delivery'] = null
  if (values.overrideDelivery) {
    const cost: DeliveryCostRule = values.costKind === 'fixed'
      ? { kind: 'fixed', amount: values.costAmount ?? 0 }
      : values.costKind === 'free_from'
        ? { kind: 'free_from', threshold: values.freeFromThreshold ?? 0, otherwise: values.freeFromOtherwise }
        : { kind: values.costKind }
    const minimumOrder: MinimumOrderRule = values.minKind === 'amount'
      ? { kind: 'amount', amount: values.minAmount ?? 0, includesDelivery: values.minIncludesDelivery }
      : { kind: values.minKind }
    delivery = { cost, minimumOrder }
  }
  const terms: PrivateTerms = {
    discountNote: textOrNull(values.discountNote),
    paymentTerms: textOrNull(values.paymentTerms),
    delivery,
    validUntil: textOrNull(values.validUntil),
    notes: textOrNull(values.notes),
  }
  const isEmpty = !terms.discountNote && !terms.paymentTerms && !terms.delivery && !terms.validUntil && !terms.notes
  return isEmpty ? null : terms
}

/* ------------------------------------------------------------------ sub-orders (history + reports) */

/** One goods line of a sub-order; `amount: null` = the price of the line is unknown. */
export type SubOrderLine = { categoryId: string, amount: number | null }

/**
 * The part of a purchase that belongs to ONE supplier (docs/api/04-procurement.md sub-order).
 * `delivery`: 0 means «бесплатно, подтверждено», null means unknown. `total` is the known full
 * total or null — an incomplete total is never summed as 0 (docs/api/09-reports.md).
 */
export type SubOrder = {
  id: string
  /** Id in `~/mocks/procurement`; null = demo history without a purchase page. */
  purchaseId: string | null
  purchaseTitle: string
  /** YYYY-MM-DD */
  date: string
  supplierId: string
  supplierName: string
  branchId: string
  status: RequestStatus
  lines: SubOrderLine[]
  delivery: number | null
  total: number | null
}

type SubOrderSeed = Omit<SubOrder, 'total' | 'supplierName'>

const subOrder = (seed: SubOrderSeed): SubOrder => {
  const linesKnown = seed.lines.every(line => line.amount !== null)
  const goods = seed.lines.reduce((sum, line) => sum + (line.amount ?? 0), 0)
  return {
    ...seed,
    supplierName: supplierName(seed.supplierId),
    total: linesKnown && seed.delivery !== null ? goods + seed.delivery : null,
  }
}

const PRIVATE_IVAN_ID = 'priv-ivan'
const IVAN_NAME = 'Фермер Иван (личная запись, демо)'

const supplierName = (supplierId: string): string =>
  supplierId === PRIVATE_IVAN_ID ? IVAN_NAME : (supplierById(supplierId)?.name ?? supplierId)

/**
 * p-demo-1…4 mirror the purchases of `~/mocks/procurement` (same ids, titles, dates, branches,
 * statuses and amounts), so the «История» links open real mock purchases. Rows with
 * `purchaseId: null` are extra demo history that has no purchase page.
 */
export const demoSubOrders: SubOrder[] = [
  // p-demo-1: nothing sent yet — requests are only prepared.
  subOrder({ id: 'so-p1-b', purchaseId: 'p-demo-1', purchaseTitle: 'Закупка на следующую смену', date: '2026-11-03', supplierId: 'sup-b', branchId: 'br-abay', status: 'prepared', lines: [{ categoryId: 'dairy', amount: 15600 }], delivery: 0 }),
  subOrder({ id: 'so-p1-c', purchaseId: 'p-demo-1', purchaseTitle: 'Закупка на следующую смену', date: '2026-11-03', supplierId: 'sup-c', branchId: 'br-abay', status: 'prepared', lines: [{ categoryId: 'syrup', amount: 8600 }, { categoryId: 'packaging', amount: 23850 }], delivery: 0 }),
  // p-demo-2: A confirmed by the user, B waits and its delivery was never clarified.
  subOrder({ id: 'so-p2-a', purchaseId: 'p-demo-2', purchaseTitle: 'Закупка на неделю', date: '2026-10-28', supplierId: 'sup-a', branchId: 'br-abay', status: 'confirmed_by_user', lines: [{ categoryId: 'dairy', amount: 14400 }, { categoryId: 'coffee', amount: 17800 }], delivery: 2500 }),
  subOrder({ id: 'so-p2-b', purchaseId: 'p-demo-2', purchaseTitle: 'Закупка на неделю', date: '2026-10-28', supplierId: 'sup-b', branchId: 'br-abay', status: 'awaiting_confirmation', lines: [{ categoryId: 'bakery', amount: 5040 }, { categoryId: 'dairy', amount: 7632 }], delivery: null }),
  // p-demo-3: C reported a different delivery price.
  subOrder({ id: 'so-p3-c', purchaseId: 'p-demo-3', purchaseTitle: 'Упаковка и чистота', date: '2026-10-21', supplierId: 'sup-c', branchId: 'br-dostyk', status: 'changed_by_user', lines: [{ categoryId: 'packaging', amount: 28090 }, { categoryId: 'cleaning', amount: 3200 }], delivery: 0 }),
  // p-demo-4: A confirmed, C declined.
  subOrder({ id: 'so-p4-a', purchaseId: 'p-demo-4', purchaseTitle: 'Молочка и кофе', date: '2026-10-14', supplierId: 'sup-a', branchId: 'br-dostyk', status: 'confirmed_by_user', lines: [{ categoryId: 'coffee', amount: 22600 }], delivery: 2500 }),
  subOrder({ id: 'so-p4-c', purchaseId: 'p-demo-4', purchaseTitle: 'Молочка и кофе', date: '2026-10-14', supplierId: 'sup-c', branchId: 'br-dostyk', status: 'declined_by_user', lines: [{ categoryId: 'dairy', amount: 15120 }], delivery: 0 }),
  // Extra demo history without a purchase page.
  subOrder({ id: 'so-x1', purchaseId: null, purchaseTitle: 'Молочные продукты и сиропы', date: '2026-10-07', supplierId: 'sup-a', branchId: 'br-abay', status: 'confirmed_by_user', lines: [{ categoryId: 'dairy', amount: 28800 }, { categoryId: 'syrup', amount: 7100 }], delivery: 2500 }),
  subOrder({ id: 'so-x2', purchaseId: null, purchaseTitle: 'Молоко и крышки', date: '2026-11-01', supplierId: 'sup-a', branchId: 'br-dostyk', status: 'confirmed_by_user', lines: [{ categoryId: 'dairy', amount: 14400 }, { categoryId: 'packaging', amount: 4500 }], delivery: 2500 }),
  subOrder({ id: 'so-x3', purchaseId: null, purchaseTitle: 'Кофе (сентябрь)', date: '2026-09-15', supplierId: 'sup-a', branchId: 'br-abay', status: 'confirmed_by_user', lines: [{ categoryId: 'coffee', amount: 26700 }], delivery: 2500 }),
  subOrder({ id: 'so-x4', purchaseId: null, purchaseTitle: 'Закупка на выходные', date: '2026-10-18', supplierId: 'sup-b', branchId: 'br-dostyk', status: 'confirmed_by_user', lines: [{ categoryId: 'dairy', amount: 15600 }, { categoryId: 'bakery', amount: 5040 }], delivery: 3000 }),
  subOrder({ id: 'so-x5', purchaseId: null, purchaseTitle: 'Сиропы для новой карты', date: '2026-10-03', supplierId: 'sup-b', branchId: 'br-abay', status: 'confirmed_by_user', lines: [{ categoryId: 'syrup', amount: 9540 }], delivery: null }),
  subOrder({ id: 'so-x6', purchaseId: null, purchaseTitle: 'Хозяйственные товары', date: '2026-10-27', supplierId: 'sup-c', branchId: 'br-new', status: 'confirmed_by_user', lines: [{ categoryId: 'cleaning', amount: 6400 }, { categoryId: 'packaging', amount: null }], delivery: 0 }),
  subOrder({ id: 'so-x7', purchaseId: null, purchaseTitle: 'Молоко с фермы', date: '2026-10-25', supplierId: PRIVATE_IVAN_ID, branchId: 'br-abay', status: 'prepared', lines: [{ categoryId: 'dairy', amount: null }], delivery: null }),
]

/** A request counts as a made purchase only after the user marked it as confirmed / changed. */
const PURCHASE_STATUSES: RequestStatus[] = ['confirmed_by_user', 'changed_by_user']

/** Cooperation history with one supplier, newest first (F-REL-05). */
export const subOrdersFor = (supplierId: string): SubOrder[] =>
  demoSubOrders.filter(order => order.supplierId === supplierId).sort((a, b) => b.date.localeCompare(a.date))

/** Date (YYYY-MM-DD) of the last purchase marked by the user, or null. */
export const lastPurchaseDate = (supplierId: string): string | null =>
  subOrdersFor(supplierId).find(order => PURCHASE_STATUSES.includes(order.status))?.date ?? null

export const branchName = (branchId: string): string =>
  demoBranches.find(branch => branch.id === branchId)?.name ?? branchId

export const categoryName = (categoryId: string): string =>
  demoCategories.find(category => category.id === categoryId)?.name ?? categoryId

export const categoryIdByName = (name: string): string | undefined =>
  demoCategories.find(category => category.name === name)?.id

/* ------------------------------------------------------------------ my suppliers */

/** PLATFORM: a supplier from the catalog. PRIVATE: a personal record about a supplier outside the platform. */
export type MySupplierKind = 'PLATFORM' | 'PRIVATE'

/** An offer from the cafe's personal price list: visible only to this cafe (T-05). */
export type PrivateOffer = {
  id: string
  /** Catalog product when matched, null while the offer is not matched yet. */
  productId: string | null
  title: string
  brand: string | null
  pack: PackSpec
  /** Price of ONE pack; null = unknown. */
  packPrice: MoneyValue | null
  availability: AvailabilityStatus
  updatedAt: string
}

export type MySupplierRecord = {
  id: string
  kind: MySupplierKind
  /** Catalog supplier id for PLATFORM, an internal id for PRIVATE. */
  supplierId: string
  name: string
  categoryIds: string[]
  /** From the supplier profile (PLATFORM only), read-only for the cafe. */
  publicContacts: SupplierContact[]
  personalContacts: PersonalContact[]
  note: string | null
  privateTerms: PrivateTerms | null
  offers: PrivateOffer[]
  addedAt: string
}

const seedRecords = (): MySupplierRecord[] => [
  {
    id: 'my-sup-a',
    kind: 'PLATFORM',
    supplierId: 'sup-a',
    name: 'Поставщик A',
    categoryIds: (supplierById('sup-a')?.categories ?? []).flatMap(name => categoryIdByName(name) ?? []),
    publicContacts: supplierById('sup-a')?.contacts ?? [],
    personalContacts: [
      { id: 'pc-a-1', kind: 'whatsapp', value: '+7 700 000 00 12', label: 'Менеджер Марат' },
    ],
    note: 'Привозят по вторникам и пятницам, заказ принимают до 14:00 (заметка кафе, демо).',
    privateTerms: {
      discountNote: '−5 % при заказе от 100 000 ₸ (договорились устно)',
      paymentTerms: 'Отсрочка 7 дней после поставки',
      delivery: {
        cost: { kind: 'free_from', threshold: 30000, otherwise: 2500 },
        minimumOrder: { kind: 'amount', amount: 8000, includesDelivery: 'no' },
      },
      validUntil: '2026-12-31',
      notes: null,
    },
    offers: [],
    addedAt: '2026-09-10T08:00:00Z',
  },
  {
    id: 'my-sup-c',
    kind: 'PLATFORM',
    supplierId: 'sup-c',
    name: 'Поставщик C',
    categoryIds: (supplierById('sup-c')?.categories ?? []).flatMap(name => categoryIdByName(name) ?? []),
    publicContacts: supplierById('sup-c')?.contacts ?? [],
    personalContacts: [],
    note: null,
    privateTerms: null,
    offers: [
      { id: 'po-c-milk', productId: 'milk', title: productById('milk')?.name ?? 'Молоко 3,2%', brand: 'Daily', pack: { count: 12, size: 1, unit: 'l' }, packPrice: kzt(7560), availability: 'confirmed', updatedAt: DEMO_DATE },
      { id: 'po-c-cream', productId: 'cream', title: productById('cream')?.name ?? 'Сливки 10%', brand: 'Daily', pack: { count: 6, size: 1, unit: 'l' }, packPrice: kzt(7450), availability: 'unknown', updatedAt: DEMO_DATE },
      { id: 'po-c-syrup', productId: null, title: 'Сироп карамельный', brand: 'Flavor', pack: { count: 1, size: 1, unit: 'l' }, packPrice: null, availability: 'unknown', updatedAt: DEMO_DATE },
    ],
    addedAt: '2026-09-18T08:00:00Z',
  },
  {
    id: 'my-priv-ivan',
    kind: 'PRIVATE',
    supplierId: PRIVATE_IVAN_ID,
    name: IVAN_NAME,
    categoryIds: ['dairy'],
    publicContacts: [],
    personalContacts: [
      { id: 'pc-i-1', kind: 'whatsapp', value: '+7 700 000 00 55', label: 'Иван' },
      { id: 'pc-i-2', kind: 'telegram', value: '@ivan_farm_demo', label: null },
    ],
    note: 'Ферма за городом. Договорённости устные, письменного договора нет.',
    privateTerms: {
      discountNote: null,
      paymentTerms: 'Предоплата при первой поставке',
      delivery: { cost: { kind: 'by_agreement' }, minimumOrder: { kind: 'unknown' } },
      validUntil: null,
      notes: 'Стоимость доставки обсуждаем при каждом заказе.',
    },
    offers: [
      { id: 'po-i-eggs', productId: null, title: 'Яйца куриные С1', brand: null, pack: { count: 30, size: 1, unit: 'pcs' }, packPrice: kzt(2400), availability: 'confirmed', updatedAt: '2026-10-20T09:00:00Z' },
      { id: 'po-i-curd', productId: null, title: 'Творог 5%', brand: null, pack: { count: 1, size: 1, unit: 'kg' }, packPrice: kzt(1900), availability: 'confirmed', updatedAt: '2026-10-20T09:00:00Z' },
      { id: 'po-i-cream', productId: null, title: 'Сметана 20%', brand: null, pack: { count: 1, size: 1, unit: 'kg' }, packPrice: null, availability: 'unknown', updatedAt: '2026-10-20T09:00:00Z' },
    ],
    addedAt: '2026-10-05T08:00:00Z',
  },
]

export type PrivateRecordInput = {
  name: string
  categoryIds: string[]
  contacts: Omit<PersonalContact, 'id'>[]
  note: string | null
}

let sequence = 0
const nextId = (prefix: string): string => {
  sequence += 1
  return `${prefix}-${Date.now().toString(36)}-${sequence}`
}

/**
 * In-memory «Мои поставщики» of the demo cafe, shared by the list, create and detail pages.
 * Real code: docs/api/05-relationships.md; the state lives on the server. Here it resets on reload.
 */
export const useDemoSupplierBook = () => {
  const records = useState<MySupplierRecord[]>('demo-my-suppliers', seedRecords)

  const byId = (id: string): MySupplierRecord | undefined => records.value.find(record => record.id === id)

  /** The same platform supplier cannot be added twice (409 ALREADY_MY_SUPPLIER). */
  const isAdded = (supplierId: string): boolean =>
    records.value.some(record => record.kind === 'PLATFORM' && record.supplierId === supplierId)

  const addPlatform = (supplierId: string): MySupplierRecord | null => {
    const supplier = demoSuppliers.find(item => item.id === supplierId)
    if (!supplier || isAdded(supplierId)) {
      return null
    }
    const record: MySupplierRecord = {
      id: `my-${supplierId}`,
      kind: 'PLATFORM',
      supplierId,
      name: supplier.name,
      categoryIds: (supplier.categories ?? []).flatMap(name => categoryIdByName(name) ?? []),
      publicContacts: supplier.contacts,
      personalContacts: [],
      note: null,
      privateTerms: null,
      offers: [],
      addedAt: new Date().toISOString(),
    }
    records.value = [...records.value, record]
    return record
  }

  const createPrivate = (input: PrivateRecordInput): MySupplierRecord => {
    const record: MySupplierRecord = {
      id: nextId('my-priv'),
      kind: 'PRIVATE',
      supplierId: nextId('priv'),
      name: input.name.trim(),
      categoryIds: input.categoryIds,
      publicContacts: [],
      personalContacts: input.contacts.map(contact => ({ ...contact, id: nextId('pc') })),
      note: input.note,
      privateTerms: null,
      offers: [],
      addedAt: new Date().toISOString(),
    }
    records.value = [...records.value, record]
    return record
  }

  const update = (id: string, patch: Partial<Omit<MySupplierRecord, 'id' | 'kind' | 'supplierId'>>) => {
    records.value = records.value.map(record => (record.id === id ? { ...record, ...patch } : record))
  }

  const remove = (id: string) => {
    records.value = records.value.filter(record => record.id !== id)
  }

  return { records, byId, isAdded, addPlatform, createPrivate, update, remove }
}

/* ------------------------------------------------------------------ spend report */

export type ReportGroupBy = 'SUPPLIER' | 'CATEGORY' | 'BRANCH' | 'MONTH'

/** docs/api/09-reports.md `SpendReport.rows[]`. */
export type SpendRow = {
  key: string
  label: string
  /** Sum of the KNOWN totals of confirmed sub-orders; never includes unknown ones as 0. */
  confirmedTotal: MoneyValue
  subOrdersCount: number
  /** Confirmed sub-orders without a full known total — counted separately. */
  withUnknownTotal: number
}

export type SpendSummary = {
  confirmedTotal: MoneyValue
  confirmedCount: number
  withUnknownTotal: number
  /** Requests in the period that are NOT confirmed by the user and so are not in the report. */
  notConfirmedCount: number
}

export type SpendReportResult = { rows: SpendRow[], summary: SpendSummary }

const monthKey = (date: string): string => date.slice(0, 7)

const monthLabel = (key: string): string => {
  const label = new Intl.DateTimeFormat('ru-RU', { month: 'long', year: 'numeric', timeZone: 'UTC' })
    .format(new Date(`${key}-01T00:00:00Z`))
  return label.charAt(0).toUpperCase() + label.slice(1)
}

type Accumulator = { key: string, label: string, total: number, count: number, unknown: number }

/**
 * Builds the spend report the way the server will (docs/api/09-reports.md): only sub-orders marked
 * «подтверждено» by the user count, an unknown total is counted separately and never as 0, and by
 * category only the goods are summed (delivery belongs to no category).
 */
export const buildSpendReport = (params: {
  from: string
  to: string
  groupBy: ReportGroupBy
  branchId: string | null
}): SpendReportResult => {
  const inScope = demoSubOrders.filter(order =>
    order.date >= params.from && order.date <= params.to && (!params.branchId || order.branchId === params.branchId))
  const confirmed = inScope.filter(order => order.status === 'confirmed_by_user')

  const groups = new Map<string, Accumulator>()
  const touch = (key: string, label: string): Accumulator => {
    const existing = groups.get(key)
    if (existing) {
      return existing
    }
    const created: Accumulator = { key, label, total: 0, count: 0, unknown: 0 }
    groups.set(key, created)
    return created
  }

  for (const order of confirmed) {
    if (params.groupBy === 'CATEGORY') {
      for (const categoryId of new Set(order.lines.map(line => line.categoryId))) {
        const group = touch(categoryId, categoryName(categoryId))
        group.count += 1
        if (order.total === null) {
          group.unknown += 1
        }
        else {
          group.total += order.lines
            .filter(line => line.categoryId === categoryId)
            .reduce((sum, line) => sum + (line.amount ?? 0), 0)
        }
      }
      continue
    }
    const [key, label] = params.groupBy === 'SUPPLIER'
      ? [order.supplierId, order.supplierName]
      : params.groupBy === 'BRANCH'
        ? [order.branchId, branchName(order.branchId)]
        : [monthKey(order.date), monthLabel(monthKey(order.date))]
    const group = touch(key, label)
    group.count += 1
    if (order.total === null) {
      group.unknown += 1
    }
    else {
      group.total += order.total
    }
  }

  const rows = [...groups.values()]
    .map<SpendRow>(group => ({
      key: group.key,
      label: group.label,
      confirmedTotal: kzt(group.total),
      subOrdersCount: group.count,
      withUnknownTotal: group.unknown,
    }))
    .sort((a, b) => params.groupBy === 'MONTH'
      ? a.key.localeCompare(b.key)
      : Number(b.confirmedTotal.amount) - Number(a.confirmedTotal.amount))

  return {
    rows,
    summary: {
      confirmedTotal: kzt(confirmed.reduce((sum, order) => sum + (order.total ?? 0), 0)),
      confirmedCount: confirmed.length,
      withUnknownTotal: confirmed.filter(order => order.total === null).length,
      notConfirmedCount: inScope.length - confirmed.length,
    },
  }
}

/** Quick period presets, relative to the fixed demo «today». */
export const reportPresets = {
  thisMonth: { from: '2026-11-01', to: '2026-11-30' },
  lastMonth: { from: '2026-10-01', to: '2026-10-31' },
  quarter: { from: '2026-10-01', to: '2026-12-31' },
} as const

export type ReportPresetKey = keyof typeof reportPresets
