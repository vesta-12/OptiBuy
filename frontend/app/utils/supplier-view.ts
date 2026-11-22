/**
 * Pure helpers of the supplier cabinet screens: forms ↔ API bodies, validation rules, view logic.
 * No Nuxt, no I/O — covered by unit tests with the contract fixtures.
 *
 * Rules kept here (AGENTS.md): an unknown price is `amount: null` («цена по запросу»), never 0;
 * the price basis (PACK or a unit) is chosen explicitly when there is an amount and is never
 * inferred; delivery is FREE only when the supplier picked it, an untouched zone stays UNKNOWN.
 */
import type {
  Availability,
  Contact,
  ContactKind,
  DeliveryCostRule,
  MeasureUnit,
  MinimumOrder,
  Money,
  OfferPackSpec,
  PackKind,
  Tri,
  Weekday,
} from './api-types-catalog'
import type { DeliveryZone } from './api-types'
import type {
  DeliveryTermsInput,
  OfferInput,
  PickupTerms,
  PublishRejectCode,
  SupplierDeliveryTerms,
  SupplierOffer,
  SupplierProfile,
  SupplierProfilePatch,
  SupplierZoneTerms,
} from './api-types-supplier'
import type { QuantityUnit } from './format'

export const PACK_KINDS: PackKind[] = ['CRATE', 'BOX', 'PACK', 'BAG', 'BOTTLE', 'CAN', 'JAR', 'BUNCH', 'BUNDLE', 'PIECE']
export const MEASURE_UNITS: MeasureUnit[] = ['L', 'ML', 'KG', 'G', 'PCS', 'BUNCH', 'BUNDLE']
/** Base units a new product can have (D-32): the unit the category counts in, not a pack unit. */
export const PRODUCT_BASE_UNITS: MeasureUnit[] = ['KG', 'L', 'PCS', 'BUNCH', 'BUNDLE']
/** Price bases the supplier can pick: «за упаковку» or per unit of measure. */
export type PriceBasis = 'PACK' | MeasureUnit
export const PRICE_BASES: PriceBasis[] = ['PACK', 'L', 'KG', 'PCS']
export const CONTACT_KINDS: ContactKind[] = ['WHATSAPP', 'PHONE', 'EMAIL', 'TELEGRAM', 'WEBSITE', 'INSTAGRAM']
export const WEEKDAYS: Weekday[] = ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN']
export type CostKind = DeliveryCostRule['kind']
export const COST_KINDS: CostKind[] = ['UNKNOWN', 'FIXED', 'FREE', 'FREE_FROM', 'BY_AGREEMENT']

/** Value of the «не выбрано» option of a select (a real select cannot hold `null`). */
export const NONE = 'none'

/* ------------------------------------------------------------------ money */

/** `2500` → `{ amount: '2500.00', currency: 'KZT' }`; two decimals, no float tails. */
export const kzt = (amount: number): Money => ({ amount: amount.toFixed(2), currency: 'KZT' })

export const moneyNumber = (money: Money | null | undefined): number | null => {
  if (!money) {
    return null
  }
  const value = Number(money.amount)
  return Number.isFinite(value) ? value : null
}

/** An amount in tenge has at most two decimals; anything else would be rounded silently. */
export const hasValidDecimals = (value: number): boolean => Math.abs(Math.round(value * 100) - value * 100) < 1e-6

/* ------------------------------------------------------------------ packs (D-16) */

export const contentNumber = (pack: Pick<OfferPackSpec, 'content'>): number => Number(String(pack.content.value).replace(',', '.'))

export const isPackValid = (pack: OfferPackSpec): boolean =>
  Number.isInteger(pack.innerCount) && pack.innerCount >= 1 && Number.isFinite(contentNumber(pack)) && contentNumber(pack) > 0

const roundTo = (value: number, digits = 3): number => {
  const factor = 10 ** digits
  return Math.round(value * factor) / factor
}

/** Whole volume of the pack = innerCount × content; ml and g are shown in l and kg from 1000. */
export const supplierPackTotal = (pack: OfferPackSpec): { value: number, unit: MeasureUnit } => {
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
export const priceBasisProp = (per: string | null): 'total' | 'pack' | QuantityUnit => {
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

/* ------------------------------------------------------------------ offers */

export type OfferFormValues = {
  title: string
  brand: string
  categoryId: string
  packKind: string
  innerCount: number | null
  contentValue: string
  contentUnit: string
  /** `null` — «цена по запросу». */
  amount: number | null
  /** `NONE` until the supplier picks it; required whenever there is an amount. */
  basis: string
  availability: string
  validUntil: string
  /** D-33: «Продаётся на развес» — then the basis is KG or L and the step and minimum apply. */
  soldByWeight: boolean
  weightStep: string
  weightMin: string
}

export const DEFAULT_WEIGHT_STEP = '0,1'

export const blankOfferForm = (): OfferFormValues => ({
  title: '',
  brand: '',
  categoryId: NONE,
  packKind: 'CRATE',
  innerCount: 1,
  contentValue: '',
  contentUnit: 'L',
  amount: null,
  basis: NONE,
  availability: 'UNKNOWN',
  validUntil: '',
  soldByWeight: false,
  weightStep: DEFAULT_WEIGHT_STEP,
  weightMin: '',
})

export const offerToFormValues = (offer: SupplierOffer): OfferFormValues => ({
  title: offer.title,
  // D-34: with a catalog product the brand is the product's and is not edited on the offer.
  brand: offer.productId ? '' : offer.brand ?? '',
  categoryId: offer.categoryId ?? NONE,
  packKind: offer.pack.kind,
  innerCount: offer.pack.innerCount,
  contentValue: String(offer.pack.content.value),
  contentUnit: offer.pack.content.unit,
  amount: moneyNumber(offer.price.amount),
  basis: offer.price.per,
  availability: offer.availability,
  validUntil: offer.priceValidUntil ?? '',
  soldByWeight: offer.soldByWeight ?? false,
  weightStep: (offer.weightStep ?? DEFAULT_WEIGHT_STEP).replace('.', ','),
  weightMin: offer.weightMin ? offer.weightMin.replace('.', ',') : '',
})

const decimalText = (text: string): string => text.trim().replace(',', '.')

/** D-33: step and minimum are sent only for a weighed offer; an empty minimum means «as the step». */
export const weightInput = (values: Pick<OfferFormValues, 'soldByWeight' | 'weightStep' | 'weightMin'>): Pick<OfferInput, 'soldByWeight' | 'weightStep' | 'weightMin'> => {
  if (!values.soldByWeight) {
    return { soldByWeight: false, weightStep: null, weightMin: null }
  }
  const step = decimalText(values.weightStep) || '0.1'
  return { soldByWeight: true, weightStep: step, weightMin: decimalText(values.weightMin) || step }
}

/** Weighed offers are priced per kg or per litre only. */
export const WEIGHT_BASES: PriceBasis[] = ['KG', 'L']

/**
 * Form → `OfferInput`. The basis is what the supplier picked; with a known amount it is required
 * (the form refuses to submit without it). For an unknown price the basis carries no money, so the
 * contract's required `per` defaults to `PACK` — the amount stays `null`, never 0.
 */
export const offerFormToInput = (values: OfferFormValues, hasProduct = false): OfferInput => ({
  title: values.title.trim(),
  // D-34: `brand` goes only with an offer that has no catalog product; with `productId` the server answers 400.
  ...(hasProduct ? {} : { brand: values.brand.trim() || null }),
  categoryId: values.categoryId === NONE ? null : values.categoryId,
  pack: {
    kind: values.packKind as PackKind,
    innerCount: values.innerCount ?? 1,
    content: { value: values.contentValue.trim().replace(',', '.'), unit: values.contentUnit as MeasureUnit },
    label: null,
  },
  price: {
    amount: values.amount === null ? null : kzt(values.amount),
    per: (values.basis === NONE ? 'PACK' : values.basis) as PriceBasis,
  },
  priceValidUntil: values.validUntil || null,
  availability: values.availability as Availability,
  ...weightInput(values),
})

/** D-32: the offer waits for the operator's decision on its product; cafes do not see it yet. */
export const isOfferOnModeration = (offer: Pick<SupplierOffer, 'productReviewStatus'>): boolean => offer.productReviewStatus === 'UNREVIEWED'

/**
 * Offer form → body of «Добавить предложение»: the product chosen in step 1 is fixed and gives the offer its
 * title, category and brand when the supplier did not change them (D-32). `sku` is never sent.
 */
export const newOfferInput = (values: OfferFormValues, productId: string): OfferInput => ({
  ...offerFormToInput(values, true),
  productId,
})

/** Reasons the server may reject a publication with (docs/api/06-supplier.md), as i18n suffixes. */
export const PUBLISH_CODES: PublishRejectCode[] = ['NOT_VERIFIED', 'CATEGORY_REQUIRED', 'PACK_INVALID', 'PRICE_BASIS_MISSING']
export const publishCodeKey = (code: string): string => ((PUBLISH_CODES as string[]).includes(code) ? code : 'UNKNOWN')

export const isOfferExpired = (offer: Pick<SupplierOffer, 'priceStatus' | 'status'>): boolean =>
  offer.status !== 'ARCHIVED' && offer.priceStatus === 'NEEDS_UPDATE'

export const isOfferUnmatched = (offer: Pick<SupplierOffer, 'productId' | 'matchReview'>): boolean =>
  offer.productId === null || offer.matchReview === 'PENDING_REVIEW'

/** Reasons a publication is going to be rejected, shown before the supplier tries (the server decides). */
export const offerPublishIssues = (offer: SupplierOffer, verified: boolean): PublishRejectCode[] => {
  const issues: PublishRejectCode[] = []
  if (!verified) {
    issues.push('NOT_VERIFIED')
  }
  if (!isPackValid(offer.pack)) {
    issues.push('PACK_INVALID')
  }
  if (offer.categoryId === null) {
    issues.push('CATEGORY_REQUIRED')
  }
  return issues
}

/* ------------------------------------------------------------------ profile */

export type ContactDraft = { kind: ContactKind, value: string, label: string, preferred: boolean }

export type ProfileFormValues = {
  descriptionRu: string
  descriptionKk: string
  categoryIds: string[]
  contacts: ContactDraft[]
}

export const profileToForm = (profile: SupplierProfile): ProfileFormValues => ({
  descriptionRu: profile.description?.ru ?? '',
  descriptionKk: profile.description?.kk ?? '',
  categoryIds: [...profile.categoryIds],
  contacts: profile.contacts.map(contact => ({
    kind: contact.kind,
    value: contact.value,
    label: contact.label ?? '',
    preferred: contact.preferred,
  })),
})

/** Phones are sent as E.164 (`+77000000000`): spaces, dashes and brackets typed by a person are dropped. */
export const normalizeContactValue = (kind: ContactKind, value: string): string => {
  const trimmed = value.trim()
  return kind === 'PHONE' || kind === 'WHATSAPP' ? trimmed.replace(/[\s()-]/g, '') : trimmed
}

/** `null` when the value fits the kind; otherwise a short code the screen turns into a hint. */
export const contactProblem = (contact: Pick<ContactDraft, 'kind' | 'value'>): 'EMPTY' | 'FORMAT' | null => {
  const value = normalizeContactValue(contact.kind, contact.value)
  if (value === '') {
    return 'EMPTY'
  }
  const valid: Record<ContactKind, boolean> = {
    WHATSAPP: /^\+[1-9]\d{9,14}$/.test(value),
    PHONE: /^\+[1-9]\d{9,14}$/.test(value),
    EMAIL: /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(value),
    TELEGRAM: /^@[A-Za-z0-9_]{5,32}$/.test(value) || /^https?:\/\/\S+$/.test(value),
    WEBSITE: /^https?:\/\/[^\s/@]+\.\S+$/.test(value),
    INSTAGRAM: /^@[A-Za-z0-9._]{1,30}$/.test(value) || /^https?:\/\/(www\.)?instagram\.com\/\S+$/.test(value),
  }
  return valid[contact.kind] ? null : 'FORMAT'
}

/** Form → PATCH. Empty Russian text clears the description; the Kazakh text is optional. At most one contact is preferred. */
export const profileFormToPatch = (values: ProfileFormValues): SupplierProfilePatch => {
  const ru = values.descriptionRu.trim()
  const kk = values.descriptionKk.trim()
  let preferredTaken = false
  const contacts: Contact[] = values.contacts.map((contact) => {
    const preferred = contact.preferred && !preferredTaken
    preferredTaken ||= preferred
    return {
      kind: contact.kind,
      value: normalizeContactValue(contact.kind, contact.value),
      label: contact.label.trim() || null,
      preferred,
    }
  })
  return {
    description: ru === '' ? null : { ru, kk: kk === '' ? null : kk },
    categoryIds: values.categoryIds,
    contacts,
  }
}

/* ------------------------------------------------------------------ delivery (D-09, OPEN-05) */

export type ZoneDraft = {
  zoneId: string
  zoneName: string
  /** Not in the list of served zones → coverage «NO» (the server reads a missing zone so). */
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

export type MinimumKind = MinimumOrder['kind']
export type DeliveryFormValues = {
  zones: ZoneDraft[]
  minKind: MinimumKind
  minAmount: number | null
  minIncludes: Tri
  /** D-38: pickup from the supplier's address (the profile's, D-37). */
  pickupAvailable: boolean
  pickupNoteRu: string
  pickupNoteKk: string
  notesRu: string
  notesKk: string
}

const blankZone = (zone: Pick<DeliveryZone, 'id' | 'name'>): ZoneDraft => ({
  zoneId: zone.id,
  zoneName: zone.name,
  served: false,
  costKind: 'UNKNOWN',
  fixedCost: null,
  freeFrom: null,
  belowCost: null,
  leadTimeDays: null,
  deliveryDays: [],
  cutoffTime: '',
})

const costDraft = (cost: DeliveryCostRule): Pick<ZoneDraft, 'costKind' | 'fixedCost' | 'freeFrom' | 'belowCost'> => {
  switch (cost.kind) {
    case 'FIXED': return { costKind: 'FIXED', fixedCost: moneyNumber(cost.cost), freeFrom: null, belowCost: null }
    case 'FREE_FROM': return { costKind: 'FREE_FROM', fixedCost: null, freeFrom: moneyNumber(cost.threshold), belowCost: moneyNumber(cost.otherwise) }
    default: return { costKind: cost.kind, fixedCost: null, freeFrom: null, belowCost: null }
  }
}

/** Server terms + the reference zones → the form: every zone of the city is a row; those not in `terms.zones` are not served. */
export const deliveryToForm = (terms: SupplierDeliveryTerms, zones: Pick<DeliveryZone, 'id' | 'name'>[]): DeliveryFormValues => {
  const byId = new Map(terms.zones.map(zone => [zone.zoneId, zone]))
  const minimum = terms.minimumOrder
  return {
    zones: zones.map((zone) => {
      const served = byId.get(zone.id)
      if (!served) {
        return blankZone(zone)
      }
      return {
        ...blankZone(zone),
        served: true,
        ...costDraft(served.cost),
        leadTimeDays: served.leadTimeDays,
        deliveryDays: served.deliveryDays ?? [],
        cutoffTime: served.cutoffTime ?? '',
      }
    }),
    minKind: minimum.kind,
    minAmount: minimum.kind === 'AMOUNT' ? moneyNumber(minimum.amount) : null,
    minIncludes: minimum.kind === 'AMOUNT' ? minimum.includesDelivery : 'UNKNOWN',
    pickupAvailable: terms.pickup?.available ?? false,
    pickupNoteRu: terms.pickup?.note?.ru ?? '',
    pickupNoteKk: terms.pickup?.note?.kk ?? '',
    notesRu: terms.notes?.ru ?? '',
    notesKk: terms.notes?.kk ?? '',
  }
}

const costRule = (zone: ZoneDraft): DeliveryCostRule => {
  switch (zone.costKind) {
    case 'FIXED': return { kind: 'FIXED', cost: kzt(zone.fixedCost ?? 0) }
    case 'FREE_FROM': return { kind: 'FREE_FROM', threshold: kzt(zone.freeFrom ?? 0), otherwise: zone.belowCost === null ? null : kzt(zone.belowCost) }
    case 'FREE': return { kind: 'FREE' }
    case 'BY_AGREEMENT': return { kind: 'BY_AGREEMENT' }
    default: return { kind: 'UNKNOWN' }
  }
}

/** Zones the supplier does not serve are left out of the body. `FREE` is only ever what was chosen. */
export const deliveryFormToInput = (values: DeliveryFormValues): DeliveryTermsInput => {
  const zones: SupplierZoneTerms[] = values.zones.filter(zone => zone.served).map(zone => ({
    zoneId: zone.zoneId,
    cost: costRule(zone),
    leadTimeDays: zone.leadTimeDays,
    deliveryDays: zone.deliveryDays.length > 0 ? zone.deliveryDays : null,
    cutoffTime: zone.cutoffTime === '' ? null : zone.cutoffTime,
  }))
  const minimumOrder: MinimumOrder = values.minKind === 'AMOUNT'
    ? { kind: 'AMOUNT', amount: kzt(values.minAmount ?? 0), includesDelivery: values.minIncludes }
    : { kind: values.minKind } as MinimumOrder
  const ru = values.notesRu.trim()
  const kk = values.notesKk.trim()
  const pickupRu = values.pickupNoteRu.trim()
  const pickupKk = values.pickupNoteKk.trim()
  // D-38: always sent with the form's values; a note without pickup is dropped with it (the server keeps nothing to explain).
  const pickup: PickupTerms = {
    available: values.pickupAvailable,
    note: values.pickupAvailable && pickupRu !== '' ? { ru: pickupRu, kk: pickupKk === '' ? null : pickupKk } : null,
  }
  return { zones, minimumOrder, pickup, notes: ru === '' ? null : { ru, kk: kk === '' ? null : kk } }
}

/**
 * Server field path (`zones[1].cost.cost`, `minimumOrder.amount`) → the form field. The server counts
 * only the served zones, the form lists every zone, so the index is translated.
 */
export const deliveryFieldPath = (path: string, values: Pick<DeliveryFormValues, 'zones'>): string => {
  const zone = /^zones\[(\d+)]\.(.+)$/.exec(path)
  if (zone) {
    const servedIndexes = values.zones.flatMap((item, index) => (item.served ? [index] : []))
    const formIndex = servedIndexes[Number(zone[1])] ?? Number(zone[1])
    const rest = zone[2]!
    const target = rest.startsWith('cost.cost')
      ? 'fixedCost'
      : rest.startsWith('cost.threshold')
        ? 'freeFrom'
        : rest.startsWith('cost.otherwise')
          ? 'belowCost'
          : rest.startsWith('deliveryDays')
            ? 'deliveryDays'
            : rest.startsWith('cost') ? 'costKind' : rest
    return `zones[${formIndex}].${target}`
  }
  if (path.startsWith('minimumOrder.amount')) {
    return 'minAmount'
  }
  if (path.startsWith('minimumOrder.includesDelivery')) {
    return 'minIncludes'
  }
  if (path.startsWith('minimumOrder')) {
    return 'minKind'
  }
  if (path.startsWith('pickup.note.kk')) {
    return 'pickupNoteKk'
  }
  if (path.startsWith('pickup.note')) {
    return 'pickupNoteRu'
  }
  if (path.startsWith('pickup')) {
    return 'pickupAvailable'
  }
  if (path.startsWith('notes.kk')) {
    return 'notesKk'
  }
  if (path.startsWith('notes')) {
    return 'notesRu'
  }
  return path
}

/** What a café would read as «не указано» in the terms — shown on the overview. */
export const deliveryGaps = (terms: SupplierDeliveryTerms) => ({
  servedCount: terms.zones.length,
  unknownCostCount: terms.zones.filter(zone => zone.cost.kind === 'UNKNOWN').length,
  minimumUnknown: terms.minimumOrder.kind === 'UNKNOWN',
})

/* ------------------------------------------------------------------ price import */

/** Default column picks from the header names the server found; an empty result means «ask the operator». */
export const guessMapping = (columns: { index: number, header: string }[]): { title: number | null, price: number | null } => {
  const find = (pattern: RegExp): number | null => columns.find(column => pattern.test(column.header))?.index ?? null
  return { title: find(/наимен|назван|товар|name|title/i), price: find(/цен|price/i) }
}

/** `NONE` → undefined; otherwise the column index. */
export const optionalColumn = (value: string): number | undefined => (value === NONE || value === '' ? undefined : Number(value))
