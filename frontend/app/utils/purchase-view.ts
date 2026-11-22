/**
 * UI view-models and pure helpers for the purchase flow: comparison, basket, supplier requests,
 * history and price-list import (MVP_USER_STORIES C-04, C-07, C-08, C-10, C-11, C-12, S-02).
 *
 * These are UI view-models, to be aligned with the backend procurement/optimization contracts
 * (docs/architecture/backend.md). They are NOT an API contract: when the real DTOs land, map them
 * to these shapes at the edge instead of changing component props.
 *
 * Invariants encoded here (contract §8): an unknown amount is `null`/`needs_clarification` and is
 * never added as 0; a total with any unknown or unconfirmed part is `confirmed: false`; a request
 * text contains only one supplier's lines.
 */
import { formatDate, formatMoney, formatQuantity, isKnownAmount, unitLabel, type MoneyValue, type QuantityUnit } from './format'
import type { SaleUnit } from './api-types-procurement'
import type { DeliveryStatus, PurchaseStatus, RequestStatus, ResultCompleteness } from './status'

const DEFAULT_CURRENCY = 'KZT'

// ---------------------------------------------------------------------------------------------
// View-model types
// ---------------------------------------------------------------------------------------------

/** C-07: the approach a calculated variant came from. */
export type OptimizationStrategy = 'lowest_confirmed_cost' | 'fewest_suppliers' | 'selected_suppliers_only'

/** §7.3 delivery: a known amount, free ONLY when explicitly confirmed, or still to be clarified; D-38: `pickup` — the cafe collects, a known 0 that is not «бесплатно». */
export type DeliveryCost
  = | { status: 'known', amount: MoneyValue }
    | { status: Exclude<DeliveryStatus, 'known'> }

/** Mandatory conditions that are not confirmed yet; each one becomes a question in the request (C-10). */
export type UnconfirmedCondition = 'availability' | 'minimum_order' | 'delivery_date'

/** One position bought from one supplier, in whole packs. */
export type PurchaseLine = {
  id: string
  product: string
  /** Pack description as shown to the user, e.g. «12 × 1 л». */
  packLabel: string
  /** Base units in one pack (12 for «12 × 1 л»); used for the bought quantity and overbuy. */
  packSize: number
  unit: QuantityUnit
  /** Number of packs bought. */
  packs: number
  /** Price of ONE pack; `null` = unknown (never 0). */
  packPrice: MoneyValue | null
  /** Quantity the user needs, in `unit`. */
  needed: number
  /** D-33 lines: the brand of the product. */
  brand?: string | null
  /** D-33 lines: ready text «3 × Бутылка 1,5 л» (the quantity is in sale units, there is no overbuy). */
  display?: string
  /** A line of a purchase made before D-33. */
  legacy?: boolean
  /** D-33 lines: how the line is sold (PACK or WEIGHT with step and minimum). */
  saleUnit?: SaleUnit
}

/** The part of a variant (or basket) that belongs to one supplier. */
export type SupplierPart = {
  supplierId: string
  supplierName: string
  lines: PurchaseLine[]
  delivery: DeliveryCost
  unconfirmed?: UnconfirmedCondition[]
}

/** One calculated variant (C-07). `no_feasible_option` is not a variant — see OInfeasibleResult. */
export type ComparisonOption = {
  id: string
  /** Short name used in sentences: «A» → «Вариант A», «дороже варианта A». */
  name: string
  strategy?: OptimizationStrategy
  completeness: Exclude<ResultCompleteness, 'no_feasible_option'>
  parts: SupplierPart[]
}

/** Result of `knownTotal`: the sum of the KNOWN parts and whether the total is complete. */
export type KnownTotal = {
  /** `null` when no part is a known amount — never a fake 0. */
  amount: MoneyValue | null
  /** True only when every goods cost and every delivery is known (and nothing is unconfirmed). */
  confirmed: boolean
}

/** Totals of a set of supplier parts, shown separately (C-07: goods, delivery, known total). */
export type BasketTotals = {
  /** Sum of the known line costs; `null` when no line has a price. */
  goods: MoneyValue | null
  /** Lines whose pack price is unknown. */
  unpricedLines: number
  /** Sum of the known delivery amounts; `null` when none is a money amount. */
  deliveryAmount: MoneyValue | null
  /** Suppliers whose delivery is not clarified. */
  unknownDeliveries: number
  total: KnownTotal
}

/** Overbuy of one line: the bought quantity above the need, with its cost when the price is known. */
export type OverbuyItem = {
  lineId: string
  product: string
  quantity: number
  unit: QuantityUnit
  /** Cost of the surplus at the pack price (already included in goods cost); `null` if unknown. */
  cost: MoneyValue | null
}

/** Difference to an explicitly chosen baseline variant (never called «экономия», C-07). */
export type OptionDifference = {
  /** `ComparisonOption.name` of the baseline. */
  against: string
  direction: 'higher' | 'lower' | 'same'
  /** Absolute difference between the known totals. */
  amount: MoneyValue
}

/** One reason why no variant satisfies the constraints (§8.7, §9). */
export type InfeasibleReason = {
  id: string
  text: string
  /** The constraint the user may want to revise; the user decides, nothing is relaxed here. */
  constraint?: { key: string, label: string }
}

/** Contacts from the supplier profile. A missing channel is never invented. */
export type SupplierChannels = {
  whatsapp?: string | null
  phone?: string | null
  email?: string | null
}

/** A request to ONE supplier. Its text is edited through `v-model` of ORequestCard. */
export type SupplierRequest = {
  supplierId: string
  supplierName: string
  status: RequestStatus
  channels: SupplierChannels
  /** ISO time of the last status mark made by the user. */
  markedAt?: string
}

/** The statuses a user can set by hand (everything after `prepared`). */
export type MarkableRequestStatus = Exclude<RequestStatus, 'prepared'>

export type HistoryRequestSummary = {
  supplierName: string
  status: RequestStatus
}

/** A saved purchase in the history list (C-04, C-12). */
export type HistoryEntry = {
  id: string
  title: string
  /** ISO date of the purchase. */
  date: string
  status: PurchaseStatus
  /** What was needed, e.g. «Молоко, кофе, сироп, стаканы». */
  summary?: string
  requests: HistoryRequestSummary[]
  /** Totals at the moment of calculation; a new price list never rewrites it. */
  total?: KnownTotal
  /** ISO date of the calculation the total belongs to. */
  calculatedAt?: string
}

export type ImportRowStatus = 'ok' | 'warning' | 'error'
/** What a price refers to: a whole pack (box) or one base unit (piece, kg…). */
export type ImportPriceBasis = 'pack' | 'unit'

/** One recognized row of a price-list import preview (S-02). */
export type ImportRow = {
  id: string
  /** Row number in the source file. */
  line: number
  /** Recognized product name; `null` = not recognized. */
  name: string | null
  unit: QuantityUnit | null
  /** Pack as in the file, e.g. «12 × 1 л»; `null` = not specified. */
  pack: string | null
  /** `null` = price missing; it is never 0. */
  price: MoneyValue | null
  priceBasis: ImportPriceBasis | null
  status: ImportRowStatus
  /** Why the row is a warning or an error. */
  message?: string
}

export type ImportSummary = {
  ready: number
  review: number
  errors: number
  total: number
}

// ---------------------------------------------------------------------------------------------
// Money arithmetic (integer minor units, so 0.1 + 0.2 style drift cannot reach the screen)
// ---------------------------------------------------------------------------------------------

const toMinor = (value: MoneyValue): number => Math.round(Number(value.amount) * 100)
const fromMinor = (minor: number, currency: string): MoneyValue => ({ amount: String(minor / 100), currency })

const sumMoney = (values: readonly MoneyValue[], fallbackCurrency: string): MoneyValue =>
  fromMinor(values.reduce((sum, value) => sum + toMinor(value), 0), values[0]?.currency ?? fallbackCurrency)

const roundQuantity = (value: number): number => Math.round(value * 1000) / 1000

const isDeliveryKnown = (delivery: DeliveryCost): boolean =>
  delivery.status === 'free_confirmed' || delivery.status === 'pickup' || (delivery.status === 'known' && isKnownAmount(delivery.amount))

/**
 * The sum of everything that is KNOWN, plus whether that sum is the full total.
 * An unknown goods cost or delivery is never added as 0: it only makes `confirmed` false.
 * Free delivery counts as known only when the status is the explicit `free_confirmed`.
 * `amount` is `null` when nothing known contributes money (e.g. only free-confirmed delivery).
 * All amounts are expected in one currency (pilot: KZT); the currency of the first known amount is used.
 */
export const knownTotal = (
  goods: ReadonlyArray<MoneyValue | null | undefined>,
  deliveries: readonly DeliveryCost[],
  currency: string = DEFAULT_CURRENCY,
): KnownTotal => {
  const knownGoods = goods.filter(isKnownAmount)
  const knownDeliveries = deliveries.flatMap(delivery =>
    delivery.status === 'known' && isKnownAmount(delivery.amount) ? [delivery.amount] : [])
  const pieces = [...knownGoods, ...knownDeliveries]
  return {
    amount: pieces.length > 0 ? sumMoney(pieces, currency) : null,
    confirmed: goods.length > 0 && goods.every(isKnownAmount) && deliveries.every(isDeliveryKnown),
  }
}

// ---------------------------------------------------------------------------------------------
// Lines, parts, variants
// ---------------------------------------------------------------------------------------------

/** Cost of a line = packs × pack price; `null` when the pack price is unknown. */
export const lineCost = (line: PurchaseLine): MoneyValue | null =>
  isKnownAmount(line.packPrice) ? fromMinor(toMinor(line.packPrice) * line.packs, line.packPrice.currency) : null

/** Quantity actually bought (packs × pack size). */
export const boughtQuantity = (line: PurchaseLine): number => roundQuantity(line.packs * line.packSize)

/** Overbuy of one line, or `null` when the bought quantity does not exceed the need. */
export const lineOverbuy = (line: PurchaseLine): OverbuyItem | null => {
  const quantity = roundQuantity(boughtQuantity(line) - line.needed)
  if (quantity <= 0) {
    return null
  }
  const cost = isKnownAmount(line.packPrice) && line.packSize > 0
    ? fromMinor(Math.round(toMinor(line.packPrice) * quantity / line.packSize), line.packPrice.currency)
    : null
  return { lineId: line.id, product: line.product, quantity, unit: line.unit, cost }
}

export const partsOverbuy = (parts: readonly SupplierPart[]): OverbuyItem[] =>
  parts.flatMap(part => part.lines.flatMap((line) => {
    const item = lineOverbuy(line)
    return item ? [item] : []
  }))

/** Goods, delivery and the known total of a set of supplier parts. */
export const summarizeParts = (parts: readonly SupplierPart[], currency: string = DEFAULT_CURRENCY): BasketTotals => {
  const lineCosts = parts.flatMap(part => part.lines.map(lineCost))
  const deliveries = parts.map(part => part.delivery)
  const total = knownTotal(lineCosts, deliveries, currency)
  const knownGoods = lineCosts.filter(isKnownAmount)
  const knownDeliveries = deliveries.flatMap(delivery =>
    delivery.status === 'known' && isKnownAmount(delivery.amount) ? [delivery.amount] : [])
  return {
    goods: knownGoods.length > 0 ? sumMoney(knownGoods, currency) : null,
    unpricedLines: lineCosts.length - knownGoods.length,
    deliveryAmount: knownDeliveries.length > 0 ? sumMoney(knownDeliveries, currency) : null,
    unknownDeliveries: deliveries.filter(delivery => !isDeliveryKnown(delivery)).length,
    // Unconfirmed availability, minimum order or date also stop the total from being «подтверждён».
    total: { ...total, confirmed: total.confirmed && parts.every(part => !part.unconfirmed?.length) },
  }
}

/**
 * Completeness shown for a variant. A variant marked `complete` whose total is not confirmed
 * is still preliminary (C-07, §8.8): the UI never calls it a confirmed full order.
 */
export const effectiveCompleteness = (option: ComparisonOption): ComparisonOption['completeness'] => {
  if (option.completeness === 'partial') {
    return 'partial'
  }
  return summarizeParts(option.parts).total.confirmed ? 'complete' : 'partial'
}

/**
 * Difference of two variants by their CONFIRMED full totals. `null` when either total is not
 * confirmed (or currencies differ): an unconfirmed sum is not comparable, and «saving» is never
 * claimed without an explicit baseline (C-07, §8.9).
 */
export const compareTotals = (option: ComparisonOption, baseline: ComparisonOption): OptionDifference | null => {
  if (option.id === baseline.id) {
    return null
  }
  const own = summarizeParts(option.parts).total
  const other = summarizeParts(baseline.parts).total
  if (!own.confirmed || !other.confirmed || !own.amount || !other.amount || own.amount.currency !== other.amount.currency) {
    return null
  }
  const delta = toMinor(own.amount) - toMinor(other.amount)
  return {
    against: baseline.name,
    direction: delta === 0 ? 'same' : delta > 0 ? 'higher' : 'lower',
    amount: fromMinor(Math.abs(delta), own.amount.currency),
  }
}

// ---------------------------------------------------------------------------------------------
// Request to ONE supplier (C-10)
// ---------------------------------------------------------------------------------------------

export type PurchaseContext = {
  cafeName?: string
  deliveryAddress?: string
  /** ISO date the user wants the delivery by. */
  desiredDate?: string
}

const lineText = (line: PurchaseLine): string => {
  const parts = [`${line.packs} ${unitLabel('pack')}. (${line.packLabel}), всего ${formatQuantity(boughtQuantity(line), line.unit)}`]
  const overbuy = lineOverbuy(line)
  if (overbuy) {
    parts.push(`нужно ${formatQuantity(line.needed, line.unit)}, лишние ${formatQuantity(overbuy.quantity, line.unit)} из-за фасовки`)
  }
  const price = formatMoney(line.packPrice)
  if (price) {
    parts.push(`цена по вашему прайсу ${price} за упаковку`)
  }
  return `• ${line.product}: ${parts.join('; ')}`
}

const questionsFor = (part: SupplierPart): string[] => {
  const questions: string[] = []
  if (part.delivery.status === 'needs_clarification') {
    questions.push('стоимость доставки и условия (входит ли доставка в минимальную сумму заказа)')
  }
  part.lines
    .filter(line => formatMoney(line.packPrice) === null)
    .forEach(line => questions.push(`цену за упаковку: ${line.product}`))
  const conditions = part.unconfirmed ?? []
  if (conditions.includes('availability')) {
    questions.push('наличие всех позиций')
  }
  if (conditions.includes('minimum_order')) {
    questions.push('минимальную сумму заказа')
  }
  if (conditions.includes('delivery_date')) {
    questions.push('возможность доставки к желаемой дате')
  }
  return questions
}

/**
 * Request text for ONE supplier: only that supplier's lines, quantities and packs, the desired
 * date/address, and a question for every condition that is still unconfirmed. It never contains
 * other suppliers' names or prices (C-10). The text is supplier-facing content, so it is Russian
 * by design and lives here instead of in the UI i18n catalogue. Nothing is sent by this function.
 */
export const buildRequestText = (part: SupplierPart, purchase: PurchaseContext = {}): string => {
  const lines: string[] = ['Здравствуйте!']
  if (purchase.cafeName) {
    lines.push(`Пишем от кафе ${purchase.cafeName}.`)
  }
  lines.push('', 'Хотим заказать у вас:', ...part.lines.map(lineText))
  if (purchase.desiredDate) {
    lines.push('', `Желаемая дата поставки: ${formatDate(purchase.desiredDate)}`)
  }
  if (purchase.deliveryAddress) {
    lines.push(`Адрес доставки: ${purchase.deliveryAddress}`)
  }
  const questions = questionsFor(part)
  if (questions.length > 0) {
    lines.push('', 'Пожалуйста, уточните:', ...questions.map(question => `• ${question}`))
  }
  lines.push('', 'Подтвердите, пожалуйста, наличие, итоговую стоимость с доставкой и срок.')
  return lines.join('\n')
}

// ---------------------------------------------------------------------------------------------
// External channels (C-10)
// ---------------------------------------------------------------------------------------------

export type ChannelLinks = {
  whatsapp?: string
  phone?: string
  email?: string
}

// Shortest international numbers have 7 digits; anything shorter cannot be dialled.
const MIN_PHONE_DIGITS = 7
const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+$/

const digitsOf = (value: string): string => value.replace(/\D/g, '')

/**
 * Links for the channels that are really present in the supplier profile. A missing or malformed
 * channel gives no key — it is never invented. Following a link does not change any status.
 * Phone numbers are expected in the international format (+7 …).
 */
export const channelLinks = (channels: SupplierChannels, text: string, subject: string): ChannelLinks => {
  const links: ChannelLinks = {}
  const whatsapp = digitsOf(channels.whatsapp ?? '')
  if (whatsapp.length >= MIN_PHONE_DIGITS) {
    links.whatsapp = `https://wa.me/${whatsapp}?text=${encodeURIComponent(text)}`
  }
  const phone = channels.phone?.trim() ?? ''
  const phoneDigits = digitsOf(phone)
  if (phoneDigits.length >= MIN_PHONE_DIGITS) {
    links.phone = `tel:${phone.startsWith('+') ? '+' : ''}${phoneDigits}`
  }
  const email = channels.email?.trim() ?? ''
  if (EMAIL_PATTERN.test(email)) {
    links.email = `mailto:${email}?subject=${encodeURIComponent(subject)}&body=${encodeURIComponent(text)}`
  }
  return links
}

// ---------------------------------------------------------------------------------------------
// History (C-11, C-12)
// ---------------------------------------------------------------------------------------------

/** How many suppliers confirmed (by the user's own mark) out of how many have a request. */
export const confirmationProgress = (requests: readonly HistoryRequestSummary[]): { confirmed: number, total: number } => ({
  confirmed: requests.filter(request => request.status === 'confirmed_by_user').length,
  total: requests.length,
})

// ---------------------------------------------------------------------------------------------
// Import preview (S-02)
// ---------------------------------------------------------------------------------------------

/**
 * Status that decides publication. A row reported `ok` still needs a recognized name, a known
 * price and a stated price basis (box vs piece): otherwise it is downgraded to `warning`, so a
 * missing price can never become 0 and a box price can never pass as a piece price.
 */
export const effectiveRowStatus = (row: ImportRow): ImportRowStatus => {
  if (row.status !== 'ok') {
    return row.status
  }
  return row.name && isKnownAmount(row.price) && row.priceBasis ? 'ok' : 'warning'
}

/** Rows that may be published: only the ones that are fully OK. Warnings and errors never are. */
export const publishableRows = (rows: readonly ImportRow[]): ImportRow[] =>
  rows.filter(row => effectiveRowStatus(row) === 'ok')

export const summarizeImport = (rows: readonly ImportRow[]): ImportSummary => {
  const statuses = rows.map(effectiveRowStatus)
  return {
    ready: statuses.filter(status => status === 'ok').length,
    review: statuses.filter(status => status === 'warning').length,
    errors: statuses.filter(status => status === 'error').length,
    total: rows.length,
  }
}

// ---------------------------------------------------------------------------------------------
// Russian plural forms for counts shown in the UI
// ---------------------------------------------------------------------------------------------

export type RuPluralForm = 'one' | 'few' | 'many'

const ruPlural = new Intl.PluralRules('ru-RU')

/** 1 строка · 2 строки · 5 строк (fractions use the «many» form). */
export const ruPluralForm = (count: number): RuPluralForm => {
  const category = ruPlural.select(count)
  return category === 'one' || category === 'few' ? category : 'many'
}
