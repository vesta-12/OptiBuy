/**
 * Synthetic data and in-memory state for the OptiBuy operator mockups (/admin/**).
 * Everything here is invented: suppliers are «Поставщик A…H», people have @example.test mail,
 * phones are +7 700 000 00 xx, dates are fixed in 2026-10/11. Nothing is a real company or price.
 *
 * Shapes follow docs/api/08-admin.md, 02-reference.md, 03-catalog.md and 06-supplier.md:
 * `Category`/`AttributeDef`, `VerificationRequest`, `SupplierDocument`, `PriceImport`, `MatchStatus`.
 * The operator API never returns cafes' private prices, terms, carts or purchases (§10), so none of
 * those exist in this file — and the match/merge helpers only count PUBLIC offers.
 *
 * `useAdminData()` keeps the collections in `useState`, so a decision made on one screen shows up
 * on the others (queue counts on the overview, the audit log). It is a stand-in for the API:
 * reloading the page restores the seeds.
 */
import type { PackSpec } from '~/utils/catalog-view'
import type { IconName } from '~/utils/icons'
import type { StatusTone } from '~/utils/status'
import { useDemoSession } from '~/mocks/session'

/* ------------------------------------------------------------------ types */

export type AdminLocalized = { ru: string, kk: string | null }

export type AttributeType = 'TEXT' | 'NUMBER' | 'ENUM' | 'BOOLEAN'

export type AdminAttributeDef = {
  key: string
  name: AdminLocalized
  type: AttributeType
  unit: string | null
  options: { value: string, label: string }[] | null
  filterable: boolean
  /** A difference in this attribute means «not an exact match» (C-08). */
  matchRelevant: boolean
}

export type AdminRequiredDocument = { documentType: string, mandatory: boolean, note: string | null }

export type AdminCategory = {
  id: string
  parentId: string | null
  name: AdminLocalized
  slug: string
  sortOrder: number
  attributeDefs: AdminAttributeDef[]
  requiredDocuments: AdminRequiredDocument[]
}

export type MeasureUnit = 'L' | 'ML' | 'KG' | 'G' | 'PCS' | 'BUNCH' | 'BUNDLE'
export type AdminUnit = { code: MeasureUnit, dimension: 'VOLUME' | 'MASS' | 'COUNT', toBase: string }
export type PackKindCode = 'PIECE' | 'PACK' | 'BOX' | 'CRATE' | 'BAG' | 'BOTTLE' | 'CAN' | 'JAR' | 'BUNCH' | 'BUNDLE'

export type AdminDeliveryZone = { id: string, name: string, description: string | null, sortOrder: number }
export type AdminDocumentType = { code: string, name: string, description: string | null }

export type AdminProduct = {
  id: string
  name: AdminLocalized
  categoryId: string
  brand: string | null
  /** attribute key → raw value («3.2», «dark», «true»). */
  attributes: Record<string, string>
  synonyms: string[]
  baseUnit: MeasureUnit
  isDemo: boolean
  /** PUBLIC offers only; private offers of cafes are invisible to the operator. */
  offersCount: number
  /** Set after a merge: the product is hidden, its provenance is kept. */
  mergedInto: string | null
  updatedAt: string
}

export type SupplierVerification = 'UNVERIFIED' | 'PENDING' | 'VERIFIED' | 'REJECTED'
export type AdminContactKind = 'WHATSAPP' | 'PHONE' | 'EMAIL' | 'WEBSITE'

export type AdminSupplier = {
  id: string
  name: string
  legalName: string | null
  bin: string | null
  /** false — the profile was created by the operator (or a cafe), nobody manages it yet. */
  managed: boolean
  verificationStatus: SupplierVerification
  categoryIds: string[]
  contacts: { kind: AdminContactKind, value: string }[]
  source: { kind: 'SUPPLIER' | 'OPERATOR' | 'IMPORT' | 'DEMO', label: string, url: string | null }
  /** LocalDate: when the data was received from the source. */
  dataDate: string
  offersCount: number
  isDemo: boolean
  updatedAt: string
}

export type AdminFile = { id: string, name: string, sizeKb: number, type: 'PDF' | 'JPG' | 'PNG' }
export type VerificationKind = 'VERIFY_ORGANIZATION' | 'CLAIM_PROFILE'
export type VerificationRequestStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN'

export type AdminVerification = {
  id: string
  kind: VerificationKind
  status: VerificationRequestStatus
  /** The supplier profile that is verified or claimed. */
  supplierId: string
  organization: {
    name: string
    legalName: string
    bin: string | null
    address: string | null
    contactName: string
    contactEmail: string
    contactPhone: string | null
  }
  claimedProfile: { id: string, name: string, bin: string | null, categoryNames: string[], offersCount: number, sourceLabel: string } | null
  files: AdminFile[]
  comment: string | null
  submittedAt: string
  decision: { decision: 'APPROVE' | 'REJECT', reason: string | null, decidedAt: string, decidedBy: string } | null
}

export type DocumentCheck = 'NOT_CHECKED' | 'VERIFIED' | 'REJECTED'

export type AdminDocument = {
  id: string
  title: string
  type: string
  supplierId: string
  supplierName: string
  file: AdminFile
  categoryNames: string[]
  issuedAt: string | null
  validUntil: string | null
  visibility: 'PUBLIC' | 'ON_REQUEST'
  uploadedAt: string
  verification: { status: DocumentCheck, registry: string | null, checkedAt: string | null, checkedBy: string | null, reason: string | null }
}

export type MatchDecisionStatus = 'EXACT' | 'ALLOWED_ANALOG' | 'NEEDS_CONFIRMATION' | 'UNSUITABLE'

export type AdminMatch = {
  offerId: string
  supplierName: string
  title: string
  brand: string | null
  attributes: Record<string, string>
  pack: PackSpec
  sourceLabel: string
  receivedAt: string
  /** Candidate catalogue products (ids); the first one is the system's best guess — no score is shown. */
  candidateIds: string[]
  decision: {
    status: MatchDecisionStatus
    productId: string | null
    productName: string | null
    differences: string | null
    decidedAt: string
    decidedBy: string
  } | null
}

export type ImportStatus = 'UPLOADED' | 'PARSING' | 'NEEDS_MAPPING' | 'READY_FOR_REVIEW' | 'PUBLISHING' | 'PUBLISHED' | 'FAILED' | 'CANCELLED'

export type AdminImport = {
  id: string
  supplierId: string
  supplierName: string
  fileName: string
  status: ImportStatus
  stats: { total: number, valid: number, warnings: number, errors: number, excluded: number, published: number }
  failure: { code: string, message: string } | null
  createdBy: string
  createdAt: string
}

export type AuditEntityType = 'PRODUCT' | 'CATEGORY' | 'REFERENCE' | 'SUPPLIER' | 'VERIFICATION' | 'DOCUMENT' | 'MATCH' | 'IMPORT'

export type AuditAction
  = | 'PRODUCT_CREATED' | 'PRODUCT_UPDATED' | 'PRODUCTS_MERGED'
    | 'CATEGORY_CREATED' | 'CATEGORY_UPDATED' | 'ATTRIBUTE_SAVED' | 'REQUIRED_DOCUMENTS_CHANGED' | 'REFERENCE_SAVED'
    | 'SUPPLIER_CREATED' | 'SUPPLIER_UPDATED'
    | 'VERIFICATION_APPROVED' | 'VERIFICATION_REJECTED'
    | 'DOCUMENT_VERIFIED' | 'DOCUMENT_REJECTED'
    | 'MATCH_EXACT' | 'MATCH_ALLOWED_ANALOG' | 'MATCH_NEEDS_CONFIRMATION' | 'MATCH_UNSUITABLE' | 'MATCH_ASSIGNED'
    | 'IMPORT_UPLOADED'

export type AuditDetails = {
  /** i18n key suffix under `admin.audit.details.*`. */
  key: 'merged' | 'registry' | 'file' | 'supplier' | 'product' | null
  params: Record<string, string | number>
  /** Free text typed by the operator (a reason, a list of differences). */
  note: string | null
}

export type AdminAuditEntry = {
  id: string
  at: string
  actor: { id: string, displayName: string, role: 'OPERATOR' | 'PLATFORM_ADMIN' }
  action: AuditAction
  entityType: AuditEntityType
  entityLabel: string
  details: AuditDetails
}

/* ------------------------------------------------------------------ view meta (tone + icon; labels are in i18n) */

type Meta = { tone: StatusTone, icon: IconName }

export const supplierVerificationMeta: Record<SupplierVerification, Meta> = {
  UNVERIFIED: { tone: 'neutral', icon: 'question' },
  PENDING: { tone: 'info', icon: 'clock' },
  VERIFIED: { tone: 'success', icon: 'shield' },
  REJECTED: { tone: 'error', icon: 'x' },
}

export const requestStatusMeta: Record<VerificationRequestStatus, Meta> = {
  PENDING: { tone: 'warn', icon: 'clock' },
  APPROVED: { tone: 'success', icon: 'checkcircle' },
  REJECTED: { tone: 'error', icon: 'x' },
  WITHDRAWN: { tone: 'neutral', icon: 'minus' },
}

export const documentCheckMeta: Record<DocumentCheck, Meta> = {
  NOT_CHECKED: { tone: 'warn', icon: 'clock' },
  VERIFIED: { tone: 'success', icon: 'shield' },
  REJECTED: { tone: 'error', icon: 'x' },
}

export const importStatusMeta: Record<ImportStatus, Meta> = {
  UPLOADED: { tone: 'neutral', icon: 'upload' },
  PARSING: { tone: 'info', icon: 'loader' },
  NEEDS_MAPPING: { tone: 'warn', icon: 'sliders' },
  READY_FOR_REVIEW: { tone: 'warn', icon: 'clipboard' },
  PUBLISHING: { tone: 'info', icon: 'loader' },
  PUBLISHED: { tone: 'success', icon: 'checkcircle' },
  FAILED: { tone: 'error', icon: 'circlealert' },
  CANCELLED: { tone: 'neutral', icon: 'x' },
}

export const matchDecisionMeta: Record<MatchDecisionStatus, Meta> = {
  EXACT: { tone: 'success', icon: 'check' },
  ALLOWED_ANALOG: { tone: 'info', icon: 'compare' },
  NEEDS_CONFIRMATION: { tone: 'warn', icon: 'question' },
  UNSUITABLE: { tone: 'error', icon: 'x' },
}

export const auditEntityIcon: Record<AuditEntityType, IconName> = {
  PRODUCT: 'package',
  CATEGORY: 'grid',
  REFERENCE: 'list',
  SUPPLIER: 'store',
  VERIFICATION: 'shield',
  DOCUMENT: 'file',
  MATCH: 'compare',
  IMPORT: 'upload',
}

/* ------------------------------------------------------------------ formatting helpers */

const TZ = 'Asia/Almaty'

/** «3 нояб., 14:20» in the Almaty zone: the same text on the server and in any browser. */
export const formatStamp = (iso: string): string =>
  new Intl.DateTimeFormat('ru-RU', { timeZone: TZ, day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }).format(new Date(iso))

/** «3 ноября 2026». Accepts an Instant or a LocalDate. */
export const formatDay = (iso: string): string =>
  new Intl.DateTimeFormat('ru-RU', { timeZone: TZ, day: 'numeric', month: 'long', year: 'numeric' }).format(new Date(iso))

/** Calendar day (YYYY-MM-DD) in the Almaty zone — for period filters. */
export const dayOf = (iso: string): string =>
  new Intl.DateTimeFormat('sv-SE', { timeZone: TZ }).format(new Date(iso))

/** Display text of an attribute value; `null` when the value is unknown (never «0» or «нет»). */
export const formatAttribute = (
  def: AdminAttributeDef | undefined,
  value: string | null | undefined,
  labels: { yes: string, no: string },
): string | null => {
  if (value === null || value === undefined || value.trim() === '') {
    return null
  }
  if (!def) {
    return value
  }
  if (def.type === 'ENUM') {
    return def.options?.find(option => option.value === value)?.label ?? value
  }
  if (def.type === 'BOOLEAN') {
    return value === 'true' ? labels.yes : labels.no
  }
  if (def.type === 'NUMBER') {
    const text = value.replace('.', ',')
    return def.unit ? `${text} ${def.unit}` : text
  }
  return value
}

/* ------------------------------------------------------------------ seed: references */

const L = (ru: string, kk: string | null = null): AdminLocalized => ({ ru, kk })

const numberDef = (key: string, ru: string, kk: string | null, unit: string | null, matchRelevant: boolean): AdminAttributeDef => ({
  key, name: L(ru, kk), type: 'NUMBER', unit, options: null, filterable: true, matchRelevant,
})
const textDef = (key: string, ru: string, kk: string | null, matchRelevant: boolean): AdminAttributeDef => ({
  key, name: L(ru, kk), type: 'TEXT', unit: null, options: null, filterable: false, matchRelevant,
})
const boolDef = (key: string, ru: string, kk: string | null, matchRelevant: boolean): AdminAttributeDef => ({
  key, name: L(ru, kk), type: 'BOOLEAN', unit: null, options: null, filterable: true, matchRelevant,
})
const enumDef = (key: string, ru: string, kk: string | null, options: [string, string][], matchRelevant: boolean): AdminAttributeDef => ({
  key, name: L(ru, kk), type: 'ENUM', unit: null, options: options.map(([value, label]) => ({ value, label })), filterable: true, matchRelevant,
})

const required = (documentType: string, mandatory: boolean, note: string | null = null): AdminRequiredDocument => ({ documentType, mandatory, note })

const category = (
  id: string,
  parentId: string | null,
  slug: string,
  name: AdminLocalized,
  sortOrder: number,
  attributeDefs: AdminAttributeDef[] = [],
  requiredDocuments: AdminRequiredDocument[] = [],
): AdminCategory => ({ id, parentId, slug, name, sortOrder, attributeDefs, requiredDocuments })

// kk names are DRAFT translations: the team reviews them (D-17). A null kk shows a «нет перевода» marker.
const seedCategories: AdminCategory[] = [
  category('cat-dairy', null, 'dairy', L('Молочные продукты', 'Сүт өнімдері'), 1, [], [required('VET', true), required('CONFORMITY', true), required('SANITARY', false)]),
  category('cat-milk', 'cat-dairy', 'milk', L('Молоко', 'Сүт'), 1, [
    numberDef('fat_percent', 'Жирность', 'Майлылығы', '%', true),
    enumDef('treatment', 'Обработка', 'Өңдеу түрі', [['pasteurized', 'Пастеризованное'], ['uht', 'Ультрапастеризованное']], false),
    boolDef('lactose_free', 'Безлактозное', 'Лактозасыз', true),
  ], [required('VET', true), required('CONFORMITY', true)]),
  category('cat-cream', 'cat-dairy', 'cream', L('Сливки', 'Кілегей'), 2, [
    numberDef('fat_percent', 'Жирность', 'Майлылығы', '%', true),
  ], [required('VET', true), required('CONFORMITY', true)]),
  category('cat-coffee', null, 'coffee-tea', L('Кофе и чай', 'Кофе және шай'), 2),
  category('cat-beans', 'cat-coffee', 'coffee-beans', L('Кофе в зёрнах', 'Дәнді кофе'), 1, [
    enumDef('roast', 'Обжарка', 'Қуыру дәрежесі', [['light', 'Светлая'], ['medium', 'Средняя'], ['dark', 'Тёмная']], true),
    textDef('blend', 'Смесь', 'Қоспа', true),
  ], [required('CONFORMITY', true)]),
  category('cat-tea', 'cat-coffee', 'tea', L('Чай', 'Шай'), 2, [
    enumDef('tea_type', 'Вид чая', 'Шай түрі', [['black', 'Чёрный'], ['green', 'Зелёный'], ['herbal', 'Травяной']], true),
    enumDef('tea_format', 'Формат', 'Пішімі', [['leaf', 'Листовой'], ['bag', 'Пакетированный']], true),
  ], [required('CONFORMITY', true)]),
  category('cat-drinks', null, 'syrups-drinks', L('Сиропы и напитки', 'Сироптар мен сусындар'), 3, [
    textDef('flavor', 'Вкус', 'Дәмі', true),
    boolDef('sugar_free', 'Без сахара', 'Қантсыз', true),
  ], [required('CONFORMITY', true)]),
  category('cat-bakery', null, 'bakery', L('Выпечка', null), 4, [
    numberDef('weight_g', 'Вес единицы', null, 'г', true),
    textDef('filling', 'Начинка', null, true),
    boolDef('frozen', 'Замороженная', null, false),
  ], [required('SANITARY', true)]),
  category('cat-packaging', null, 'packaging', L('Упаковка', 'Қаптама'), 5),
  category('cat-cups', 'cat-packaging', 'cups-lids', L('Стаканы и крышки', null), 1, [
    numberDef('volume_ml', 'Объём', 'Көлемі', 'мл', true),
    numberDef('diameter_mm', 'Диаметр', 'Диаметрі', 'мм', false),
    textDef('color', 'Цвет', 'Түсі', false),
  ], [required('CONFORMITY', false, 'Если упаковка контактирует с едой')]),
  category('cat-cleaning', null, 'cleaning', L('Для чистоты', 'Тазалық құралдары'), 6, [
    boolDef('concentrate', 'Концентрат', 'Концентрат', true),
  ], [required('CONFORMITY', true)]),
]

const seedDocumentTypes: AdminDocumentType[] = [
  { code: 'REGISTRATION', name: 'Свидетельство о регистрации', description: 'Подтверждает регистрацию юридического лица или ИП.' },
  { code: 'CONFORMITY', name: 'Декларация соответствия', description: 'Подтверждает соответствие продукции требованиям.' },
  { code: 'VET', name: 'Ветеринарное свидетельство', description: 'Для продукции животного происхождения.' },
  { code: 'SANITARY', name: 'Санитарно-эпидемиологическое заключение', description: null },
]

const seedZones: AdminDeliveryZone[] = [
  { id: 'zone-almaly', name: 'Алмалинский район', description: null, sortOrder: 1 },
  { id: 'zone-bostandyk', name: 'Бостандыкский район', description: null, sortOrder: 2 },
  { id: 'zone-auezov', name: 'Ауэзовский район', description: null, sortOrder: 3 },
  { id: 'zone-medeu', name: 'Медеуский район', description: null, sortOrder: 4 },
  { id: 'zone-turksib', name: 'Турксибский район', description: null, sortOrder: 5 },
  { id: 'zone-zhetysu', name: 'Жетысуский район', description: null, sortOrder: 6 },
  { id: 'zone-alatau', name: 'Алатауский район', description: 'Окраина города, доставка по отдельным условиям поставщика.', sortOrder: 7 },
  { id: 'zone-nauryzbay', name: 'Наурызбайский район', description: null, sortOrder: 8 },
]

export const adminUnits: AdminUnit[] = [
  { code: 'L', dimension: 'VOLUME', toBase: '1' },
  { code: 'ML', dimension: 'VOLUME', toBase: '0.001' },
  { code: 'KG', dimension: 'MASS', toBase: '1' },
  { code: 'G', dimension: 'MASS', toBase: '0.001' },
  { code: 'PCS', dimension: 'COUNT', toBase: '1' },
  { code: 'BUNCH', dimension: 'COUNT', toBase: '1' },
  { code: 'BUNDLE', dimension: 'COUNT', toBase: '1' },
]

export const adminPackKinds: PackKindCode[] = ['PIECE', 'PACK', 'BOX', 'CRATE', 'BAG', 'BOTTLE', 'CAN', 'JAR', 'BUNCH', 'BUNDLE']

/** Registries offered for a manual check (D-11). The list is TEMPORARY: the real registries are not agreed yet. */
export const adminRegistries: { value: string, label: string }[] = [
  { value: 'legal-entities', label: 'Реестр юридических лиц (демо)' },
  { value: 'conformity', label: 'Реестр деклараций соответствия (демо)' },
  { value: 'vet', label: 'Ветеринарный реестр (демо)' },
  { value: 'sanitary', label: 'Реестр санитарных заключений (демо)' },
]

/* ------------------------------------------------------------------ seed: products */

const product = (
  id: string,
  nameRu: string,
  nameKk: string | null,
  categoryId: string,
  brand: string | null,
  attributes: Record<string, string>,
  baseUnit: MeasureUnit,
  offersCount: number,
  isDemo: boolean,
  synonyms: string[] = [],
): AdminProduct => ({
  id, name: L(nameRu, nameKk), categoryId, brand, attributes, synonyms, baseUnit, isDemo, offersCount, mergedInto: null, updatedAt: '2026-10-28T09:00:00Z',
})

const seedProducts: AdminProduct[] = [
  product('prd-milk-32', 'Молоко 3,2% 1 л', 'Сүт 3,2% 1 л', 'cat-milk', 'Daily', { fat_percent: '3.2', treatment: 'pasteurized' }, 'L', 5, true, ['молоко пастеризованное', 'сүт']),
  product('prd-milk-25', 'Молоко 2,5% 1 л', 'Сүт 2,5% 1 л', 'cat-milk', 'Daily', { fat_percent: '2.5', treatment: 'pasteurized' }, 'L', 3, true),
  product('prd-milk-32-dup', 'Молоко Daily 3,2% пастеризованное', null, 'cat-milk', 'Daily', { fat_percent: '3.2', treatment: 'pasteurized' }, 'L', 2, true),
  product('prd-cream-10', 'Сливки 10%', 'Кілегей 10%', 'cat-cream', 'Daily', { fat_percent: '10' }, 'L', 2, true),
  product('prd-beans-espresso', 'Кофе в зёрнах Espresso Blend 1 кг', 'Дәнді кофе Espresso Blend 1 кг', 'cat-beans', 'Roast Lab', { roast: 'dark', blend: 'Espresso Blend' }, 'KG', 4, true, ['кофе эспрессо']),
  product('prd-beans-brazil', 'Кофе в зёрнах Brazil 1 кг', null, 'cat-beans', 'Roast Lab', { roast: 'medium', blend: 'Brazil' }, 'KG', 2, false),
  product('prd-tea-black', 'Чай чёрный листовой 250 г', 'Қара шай 250 г', 'cat-tea', 'Leaf', { tea_type: 'black', tea_format: 'leaf' }, 'KG', 1, true),
  product('prd-tea-green', 'Чай зелёный листовой 250 г', null, 'cat-tea', 'Leaf', { tea_type: 'green', tea_format: 'leaf' }, 'KG', 0, false),
  product('prd-syrup-vanilla', 'Сироп ванильный 1 л', 'Ванильді сироп 1 л', 'cat-drinks', 'Flavor', { flavor: 'Ваниль', sugar_free: 'false' }, 'L', 3, true),
  product('prd-water-19', 'Вода питьевая 19 л', 'Ауыз су 19 л', 'cat-drinks', 'Aqua', {}, 'PCS', 2, true),
  product('prd-croissant', 'Круассан сливочный 70 г', null, 'cat-bakery', 'Bakery House', { weight_g: '70', filling: 'Без начинки', frozen: 'true' }, 'PCS', 2, true),
  product('prd-cups-350', 'Стакан бумажный 350 мл', 'Қағаз стақан 350 мл', 'cat-cups', 'Paper Co.', { volume_ml: '350', diameter_mm: '80', color: 'Крафт' }, 'PCS', 4, true),
  product('prd-lids-90', 'Крышка для стакана 90 мм', null, 'cat-cups', 'Paper Co.', { diameter_mm: '90', color: 'Белый' }, 'PCS', 3, true),
  product('prd-container-750', 'Контейнер бумажный 750 мл', null, 'cat-cups', 'Paper Co.', { volume_ml: '750' }, 'PCS', 0, true),
  product('prd-cleaner-5', 'Средство для посуды 5 л', 'Ыдыс жуатын құрал 5 л', 'cat-cleaning', 'Clean', { concentrate: 'true' }, 'L', 1, true),
]

/* ------------------------------------------------------------------ seed: suppliers */

const supplier = (s: Omit<AdminSupplier, 'updatedAt'>): AdminSupplier => ({ ...s, updatedAt: '2026-10-30T09:00:00Z' })

const seedSuppliers: AdminSupplier[] = [
  supplier({
    id: 'sup-a', name: 'Поставщик A', legalName: 'ТОО «Поставщик A (демо)»', bin: '000000000011', managed: true, verificationStatus: 'VERIFIED',
    categoryIds: ['cat-dairy', 'cat-coffee', 'cat-packaging'], contacts: [{ kind: 'WHATSAPP', value: '+7 700 000 00 11' }, { kind: 'EMAIL', value: 'sales-a@example.test' }],
    source: { kind: 'SUPPLIER', label: 'Прайс поставщика от 28.10.2026', url: null }, dataDate: '2026-10-28', offersCount: 42, isDemo: true,
  }),
  supplier({
    id: 'sup-b', name: 'Поставщик B', legalName: null, bin: null, managed: false, verificationStatus: 'UNVERIFIED',
    categoryIds: ['cat-dairy', 'cat-drinks', 'cat-bakery'], contacts: [{ kind: 'EMAIL', value: 'sales-b@example.test' }],
    source: { kind: 'IMPORT', label: 'Открытый прайс из источников', url: 'https://example.test/price-b' }, dataDate: '2026-10-20', offersCount: 18, isDemo: true,
  }),
  supplier({
    id: 'sup-c', name: 'Поставщик C', legalName: 'ТОО «Поставщик C (демо)»', bin: '000000000033', managed: true, verificationStatus: 'PENDING',
    categoryIds: ['cat-packaging', 'cat-cleaning', 'cat-dairy'], contacts: [{ kind: 'WHATSAPP', value: '+7 700 000 00 33' }, { kind: 'EMAIL', value: 'c@example.test' }],
    source: { kind: 'SUPPLIER', label: 'Прайс поставщика от 25.10.2026', url: null }, dataDate: '2026-10-25', offersCount: 27, isDemo: true,
  }),
  supplier({
    id: 'sup-d', name: 'Поставщик D', legalName: null, bin: null, managed: false, verificationStatus: 'UNVERIFIED',
    categoryIds: ['cat-coffee'], contacts: [{ kind: 'PHONE', value: '+7 700 000 00 44' }],
    source: { kind: 'OPERATOR', label: 'Звонок оператора, прайс по почте', url: null }, dataDate: '2026-10-15', offersCount: 6, isDemo: true,
  }),
  supplier({
    id: 'sup-e', name: 'Поставщик E', legalName: null, bin: '000000000055', managed: false, verificationStatus: 'UNVERIFIED',
    categoryIds: ['cat-bakery', 'cat-drinks'], contacts: [],
    source: { kind: 'IMPORT', label: 'Прайс на сайте поставщика', url: 'https://example.test/price-e' }, dataDate: '2026-10-22', offersCount: 12, isDemo: true,
  }),
  supplier({
    id: 'sup-f', name: 'Поставщик F', legalName: 'ИП «Поставщик F (демо)»', bin: '000000000066', managed: true, verificationStatus: 'REJECTED',
    categoryIds: ['cat-cleaning'], contacts: [{ kind: 'PHONE', value: '+7 700 000 00 66' }],
    source: { kind: 'SUPPLIER', label: 'Данные из заявки', url: null }, dataDate: '2026-10-18', offersCount: 0, isDemo: true,
  }),
  supplier({
    id: 'sup-g', name: 'Поставщик G', legalName: null, bin: null, managed: false, verificationStatus: 'UNVERIFIED',
    categoryIds: ['cat-dairy', 'cat-tea'], contacts: [{ kind: 'WEBSITE', value: 'https://example.test/g' }],
    source: { kind: 'DEMO', label: 'Демонстрационный прайс', url: null }, dataDate: '2026-10-10', offersCount: 9, isDemo: true,
  }),
  supplier({
    id: 'sup-h', name: 'Поставщик H', legalName: 'ТОО «Поставщик H (демо)»', bin: '000000000088', managed: true, verificationStatus: 'VERIFIED',
    categoryIds: ['cat-bakery'], contacts: [{ kind: 'WHATSAPP', value: '+7 700 000 00 88' }],
    source: { kind: 'SUPPLIER', label: 'Прайс поставщика от 01.11.2026', url: null }, dataDate: '2026-11-01', offersCount: 15, isDemo: true,
  }),
]

/* ------------------------------------------------------------------ seed: verification requests */

const file = (id: string, name: string, sizeKb: number, type: AdminFile['type'] = 'PDF'): AdminFile => ({ id, name, sizeKb, type })

const seedVerifications: AdminVerification[] = [
  {
    id: 'vr-1', kind: 'VERIFY_ORGANIZATION', status: 'PENDING', supplierId: 'sup-c',
    organization: { name: 'Поставщик C', legalName: 'ТОО «Поставщик C (демо)»', bin: '000000000033', address: 'Алматы, ул. Примерная, 1 (демо)', contactName: 'Асем Демо', contactEmail: 'asem@example.test', contactPhone: '+7 700 000 00 33' },
    claimedProfile: null,
    files: [file('f-1', 'registration-c.pdf', 412), file('f-2', 'founder-order.pdf', 238)],
    comment: 'Просим подтвердить организацию, чтобы опубликовать прайс.',
    submittedAt: '2026-10-30T08:20:00Z', decision: null,
  },
  {
    id: 'vr-2', kind: 'CLAIM_PROFILE', status: 'PENDING', supplierId: 'sup-b',
    organization: { name: 'Поставщик B (организация)', legalName: 'ТОО «Поставщик B (демо)»', bin: '000000000022', address: 'Алматы, пр. Примерный, 5 (демо)', contactName: 'Данияр Демо', contactEmail: 'daniyar@example.test', contactPhone: '+7 700 000 00 22' },
    claimedProfile: { id: 'sup-b', name: 'Поставщик B', bin: null, categoryNames: ['Молочные продукты', 'Сиропы и напитки', 'Выпечка'], offersCount: 18, sourceLabel: 'Открытый прайс из источников' },
    files: [file('f-3', 'registration-b.pdf', 365), file('f-4', 'power-of-attorney.pdf', 190)],
    comment: 'Это наш профиль, цены в нём взяты с нашего сайта. Хотим управлять сами.',
    submittedAt: '2026-10-31T11:05:00Z', decision: null,
  },
  {
    id: 'vr-3', kind: 'VERIFY_ORGANIZATION', status: 'PENDING', supplierId: 'sup-f',
    organization: { name: 'Поставщик F', legalName: 'ИП «Поставщик F (демо)»', bin: '000000000066', address: null, contactName: 'Нурлан Демо', contactEmail: 'nurlan@example.test', contactPhone: null },
    claimedProfile: null,
    files: [file('f-5', 'ip-certificate.jpg', 880, 'JPG')],
    comment: null,
    submittedAt: '2026-11-02T07:40:00Z', decision: null,
  },
  {
    id: 'vr-4', kind: 'CLAIM_PROFILE', status: 'PENDING', supplierId: 'sup-e',
    organization: { name: 'Выпечка Плюс (организация)', legalName: 'ТОО «Выпечка Плюс (демо)»', bin: '000000000099', address: 'Алматы, ул. Тестовая, 12 (демо)', contactName: 'Мадина Демо', contactEmail: 'madina@example.test', contactPhone: '+7 700 000 00 99' },
    claimedProfile: { id: 'sup-e', name: 'Поставщик E', bin: '000000000055', categoryNames: ['Выпечка', 'Сиропы и напитки'], offersCount: 12, sourceLabel: 'Прайс на сайте поставщика' },
    files: [file('f-6', 'registration-plus.pdf', 301)],
    comment: 'Мы работаем под названием «Поставщик E».',
    submittedAt: '2026-11-02T13:15:00Z', decision: null,
  },
  {
    id: 'vr-5', kind: 'VERIFY_ORGANIZATION', status: 'APPROVED', supplierId: 'sup-h',
    organization: { name: 'Поставщик H', legalName: 'ТОО «Поставщик H (демо)»', bin: '000000000088', address: 'Алматы, ул. Образцовая, 3 (демо)', contactName: 'Алия Демо', contactEmail: 'aliya@example.test', contactPhone: '+7 700 000 00 88' },
    claimedProfile: null,
    files: [file('f-7', 'registration-h.pdf', 402)],
    comment: null,
    submittedAt: '2026-10-28T10:00:00Z',
    decision: { decision: 'APPROVE', reason: null, decidedAt: '2026-10-29T09:30:00Z', decidedBy: 'Оператор Алия (демо)' },
  },
  {
    id: 'vr-6', kind: 'CLAIM_PROFILE', status: 'REJECTED', supplierId: 'sup-g',
    organization: { name: 'Чайный дом', legalName: 'ИП «Чайный дом (демо)»', bin: '000000000077', address: null, contactName: 'Ерлан Демо', contactEmail: 'erlan@example.test', contactPhone: null },
    claimedProfile: { id: 'sup-g', name: 'Поставщик G', bin: null, categoryNames: ['Молочные продукты', 'Чай'], offersCount: 9, sourceLabel: 'Демонстрационный прайс' },
    files: [file('f-8', 'screenshot.png', 540, 'PNG')],
    comment: 'Похоже на нас.',
    submittedAt: '2026-10-26T15:00:00Z',
    decision: { decision: 'REJECT', reason: 'В приложенном файле нет подтверждения права представлять этот профиль. Приложите доверенность или документ о регистрации.', decidedAt: '2026-10-27T08:10:00Z', decidedBy: 'Оператор Демо' },
  },
  {
    id: 'vr-7', kind: 'VERIFY_ORGANIZATION', status: 'WITHDRAWN', supplierId: 'sup-d',
    organization: { name: 'Поставщик D', legalName: 'ИП «Поставщик D (демо)»', bin: null, address: null, contactName: 'Руслан Демо', contactEmail: 'ruslan@example.test', contactPhone: '+7 700 000 00 44' },
    claimedProfile: null,
    files: [],
    comment: 'Отозвано: подам заявку позже с документами.',
    submittedAt: '2026-10-24T12:00:00Z', decision: null,
  },
]

/* ------------------------------------------------------------------ seed: documents */

const doc = (d: Omit<AdminDocument, 'verification'> & { verification?: Partial<AdminDocument['verification']> }): AdminDocument => ({
  ...d,
  verification: { status: 'NOT_CHECKED', registry: null, checkedAt: null, checkedBy: null, reason: null, ...d.verification },
})

const seedDocuments: AdminDocument[] = [
  doc({ id: 'doc-1', title: 'Свидетельство о регистрации ТОО «Поставщик C»', type: 'REGISTRATION', supplierId: 'sup-c', supplierName: 'Поставщик C', file: file('f-d1', 'registration-c.pdf', 412), categoryNames: [], issuedAt: '2024-03-12', validUntil: null, visibility: 'PUBLIC', uploadedAt: '2026-10-29T09:10:00Z' }),
  doc({ id: 'doc-2', title: 'Декларация соответствия на молочную продукцию', type: 'CONFORMITY', supplierId: 'sup-a', supplierName: 'Поставщик A', file: file('f-d2', 'conformity-dairy.pdf', 1280), categoryNames: ['Молочные продукты'], issuedAt: '2025-05-02', validUntil: '2027-05-01', visibility: 'PUBLIC', uploadedAt: '2026-10-30T10:45:00Z' }),
  doc({ id: 'doc-3', title: 'Ветеринарное свидетельство на молоко', type: 'VET', supplierId: 'sup-a', supplierName: 'Поставщик A', file: file('f-d3', 'vet-milk.jpg', 960, 'JPG'), categoryNames: ['Молоко'], issuedAt: '2026-01-10', validUntil: '2026-12-31', visibility: 'ON_REQUEST', uploadedAt: '2026-10-30T10:50:00Z' }),
  doc({ id: 'doc-4', title: 'Санитарное заключение на выпечку', type: 'SANITARY', supplierId: 'sup-h', supplierName: 'Поставщик H', file: file('f-d4', 'sanitary-bakery.pdf', 540), categoryNames: ['Выпечка'], issuedAt: '2025-11-20', validUntil: null, visibility: 'ON_REQUEST', uploadedAt: '2026-11-01T08:00:00Z' }),
  doc({ id: 'doc-5', title: 'Декларация соответствия на упаковку', type: 'CONFORMITY', supplierId: 'sup-c', supplierName: 'Поставщик C', file: file('f-d5', 'conformity-packaging.pdf', 770), categoryNames: ['Стаканы и крышки'], issuedAt: '2023-09-30', validUntil: '2026-09-30', visibility: 'PUBLIC', uploadedAt: '2026-11-02T06:30:00Z' }),
  doc({
    id: 'doc-6', title: 'Декларация соответствия на кофе', type: 'CONFORMITY', supplierId: 'sup-a', supplierName: 'Поставщик A', file: file('f-d6', 'conformity-coffee.pdf', 690), categoryNames: ['Кофе в зёрнах'], issuedAt: '2025-08-14', validUntil: '2028-08-13', visibility: 'PUBLIC', uploadedAt: '2026-10-27T09:00:00Z',
    verification: { status: 'VERIFIED', registry: 'Реестр деклараций соответствия (демо)', checkedAt: '2026-10-28T08:30:00Z', checkedBy: 'Оператор Алия (демо)', reason: null },
  }),
  doc({
    id: 'doc-7', title: 'Ветеринарное свидетельство на сливки', type: 'VET', supplierId: 'sup-g', supplierName: 'Поставщик G', file: file('f-d7', 'vet-cream.jpg', 1020, 'JPG'), categoryNames: ['Сливки'], issuedAt: '2026-02-01', validUntil: '2026-08-01', visibility: 'PUBLIC', uploadedAt: '2026-10-26T12:00:00Z',
    verification: { status: 'REJECTED', registry: 'Ветеринарный реестр (демо)', checkedAt: '2026-10-27T10:00:00Z', checkedBy: 'Оператор Демо', reason: 'Номер документа не найден в реестре. Загрузите актуальное свидетельство.' },
  }),
]

/* ------------------------------------------------------------------ seed: matching */

const pack = (count: number, size: number, unit: PackSpec['unit']): PackSpec => ({ count, size, unit })

const seedMatches: AdminMatch[] = [
  {
    offerId: 'off-101', supplierName: 'Поставщик B', title: 'Молоко 2,5% пастеризованное, ящик', brand: 'Daily',
    attributes: { fat_percent: '2.5', treatment: 'pasteurized' }, pack: pack(12, 1, 'l'),
    sourceLabel: 'Открытый прайс из источников', receivedAt: '2026-10-31T09:00:00Z',
    candidateIds: ['prd-milk-32', 'prd-milk-25'], decision: null,
  },
  {
    offerId: 'off-102', supplierName: 'Поставщик C', title: 'Кофе зерновой для эспрессо', brand: 'Roast Lab',
    attributes: { blend: 'Espresso Blend' }, pack: pack(1, 1, 'kg'),
    sourceLabel: 'Прайс поставщика от 25.10.2026', receivedAt: '2026-10-31T09:20:00Z',
    candidateIds: ['prd-beans-espresso'], decision: null,
  },
  {
    offerId: 'off-103', supplierName: 'Поставщик A', title: 'Стакан бумажный крафт 350 мл', brand: 'Paper Co.',
    attributes: { volume_ml: '350', color: 'крафт' }, pack: pack(20, 50, 'pcs'),
    sourceLabel: 'Прайс поставщика от 28.10.2026', receivedAt: '2026-11-01T10:10:00Z',
    candidateIds: ['prd-cups-350'], decision: null,
  },
  {
    offerId: 'off-104', supplierName: 'Поставщик E', title: 'Сироп «Ваниль» для кофе', brand: 'Syrup House',
    attributes: { flavor: 'Ваниль' }, pack: pack(6, 1, 'l'),
    sourceLabel: 'Прайс на сайте поставщика', receivedAt: '2026-11-01T14:00:00Z',
    candidateIds: ['prd-syrup-vanilla'], decision: null,
  },
  {
    offerId: 'off-105', supplierName: 'Поставщик B', title: 'Сливки кулинарные 20%', brand: 'Daily',
    attributes: { fat_percent: '20' }, pack: pack(12, 1, 'l'),
    sourceLabel: 'Открытый прайс из источников', receivedAt: '2026-11-02T08:30:00Z',
    candidateIds: ['prd-cream-10'], decision: null,
  },
  {
    offerId: 'off-106', supplierName: 'Поставщик D', title: 'Контейнер для еды бумажный 750 мл', brand: 'Paper Co.',
    attributes: { volume_ml: '750' }, pack: pack(10, 50, 'pcs'),
    sourceLabel: 'Звонок оператора, прайс по почте', receivedAt: '2026-11-02T09:00:00Z',
    candidateIds: [], decision: null,
  },
  {
    offerId: 'off-107', supplierName: 'Поставщик A', title: 'Вода питьевая 19 л', brand: 'Aqua',
    attributes: {}, pack: pack(1, 19, 'l'),
    sourceLabel: 'Прайс поставщика от 28.10.2026', receivedAt: '2026-10-29T09:00:00Z',
    candidateIds: ['prd-water-19'],
    decision: { status: 'EXACT', productId: 'prd-water-19', productName: 'Вода питьевая 19 л', differences: null, decidedAt: '2026-10-30T08:00:00Z', decidedBy: 'Оператор Демо' },
  },
]

/* ------------------------------------------------------------------ seed: imports */

const imp = (i: AdminImport): AdminImport => i

const seedImports: AdminImport[] = [
  imp({ id: 'imp-1', supplierId: 'sup-b', supplierName: 'Поставщик B', fileName: 'price-b-oct.xlsx', status: 'PUBLISHED', stats: { total: 120, valid: 96, warnings: 14, errors: 6, excluded: 4, published: 104 }, failure: null, createdBy: 'Оператор Демо', createdAt: '2026-10-20T09:30:00Z' }),
  imp({ id: 'imp-2', supplierId: 'sup-d', supplierName: 'Поставщик D', fileName: 'price-d.csv', status: 'READY_FOR_REVIEW', stats: { total: 30, valid: 22, warnings: 5, errors: 3, excluded: 0, published: 0 }, failure: null, createdBy: 'Оператор Алия (демо)', createdAt: '2026-10-15T11:00:00Z' }),
  imp({ id: 'imp-3', supplierId: 'sup-e', supplierName: 'Поставщик E', fileName: 'price-e.xlsx', status: 'FAILED', stats: { total: 0, valid: 0, warnings: 0, errors: 0, excluded: 0, published: 0 }, failure: { code: 'PARSE_FAILED', message: 'Не удалось прочитать файл: в первой строке нет заголовков колонок.' }, createdBy: 'Оператор Демо', createdAt: '2026-10-22T13:10:00Z' }),
  imp({ id: 'imp-4', supplierId: 'sup-g', supplierName: 'Поставщик G', fileName: 'price-g.xlsx', status: 'NEEDS_MAPPING', stats: { total: 48, valid: 0, warnings: 0, errors: 0, excluded: 0, published: 0 }, failure: null, createdBy: 'Оператор Демо', createdAt: '2026-10-10T16:00:00Z' }),
  imp({ id: 'imp-5', supplierId: 'sup-d', supplierName: 'Поставщик D', fileName: 'price-d-old.csv', status: 'CANCELLED', stats: { total: 12, valid: 9, warnings: 1, errors: 2, excluded: 0, published: 0 }, failure: null, createdBy: 'Оператор Алия (демо)', createdAt: '2026-10-12T08:45:00Z' }),
  imp({ id: 'imp-6', supplierId: 'sup-b', supplierName: 'Поставщик B', fileName: 'price-b-nov.xlsx', status: 'PARSING', stats: { total: 0, valid: 0, warnings: 0, errors: 0, excluded: 0, published: 0 }, failure: null, createdBy: 'Оператор Демо', createdAt: '2026-11-03T08:50:00Z' }),
]

/* ------------------------------------------------------------------ seed: audit log */

const OP1 = { id: 'usr-op-1', displayName: 'Оператор Демо', role: 'OPERATOR' as const }
const OP2 = { id: 'usr-op-2', displayName: 'Оператор Алия (демо)', role: 'OPERATOR' as const }
const ADM = { id: 'usr-adm-1', displayName: 'Администратор платформы (демо)', role: 'PLATFORM_ADMIN' as const }

const none: AuditDetails = { key: null, params: {}, note: null }
const audit = (
  n: number,
  at: string,
  actor: AdminAuditEntry['actor'],
  action: AuditAction,
  entityType: AuditEntityType,
  entityLabel: string,
  details: Partial<AuditDetails> = {},
): AdminAuditEntry => ({ id: `a-${String(n).padStart(2, '0')}`, at, actor, action, entityType, entityLabel, details: { ...none, ...details } })

const seedAudit: AdminAuditEntry[] = [
  audit(1, '2026-11-02T15:40:00Z', OP1, 'MATCH_EXACT', 'MATCH', 'Вода питьевая 19 л · Поставщик A', { key: 'product', params: { product: 'Вода питьевая 19 л' } }),
  audit(2, '2026-11-02T11:05:00Z', OP2, 'PRODUCT_UPDATED', 'PRODUCT', 'Сливки 10%'),
  audit(3, '2026-11-02T09:20:00Z', OP1, 'SUPPLIER_UPDATED', 'SUPPLIER', 'Поставщик D'),
  audit(4, '2026-11-01T16:30:00Z', OP2, 'REFERENCE_SAVED', 'REFERENCE', 'Алатауский район'),
  audit(5, '2026-11-01T12:00:00Z', OP1, 'IMPORT_UPLOADED', 'IMPORT', 'price-d.csv', { key: 'supplier', params: { supplier: 'Поставщик D' } }),
  audit(6, '2026-10-31T14:10:00Z', ADM, 'REQUIRED_DOCUMENTS_CHANGED', 'CATEGORY', 'Выпечка'),
  audit(7, '2026-10-30T08:00:00Z', OP1, 'MATCH_EXACT', 'MATCH', 'Вода питьевая 19 л · Поставщик A', { key: 'product', params: { product: 'Вода питьевая 19 л' } }),
  audit(8, '2026-10-29T09:30:00Z', OP2, 'VERIFICATION_APPROVED', 'VERIFICATION', 'Поставщик H'),
  audit(9, '2026-10-28T08:30:00Z', OP2, 'DOCUMENT_VERIFIED', 'DOCUMENT', 'Декларация соответствия на кофе', { key: 'registry', params: { registry: 'Реестр деклараций соответствия (демо)' } }),
  audit(10, '2026-10-27T10:00:00Z', OP1, 'DOCUMENT_REJECTED', 'DOCUMENT', 'Ветеринарное свидетельство на сливки', { key: 'registry', params: { registry: 'Ветеринарный реестр (демо)' }, note: 'Номер документа не найден в реестре. Загрузите актуальное свидетельство.' }),
  audit(11, '2026-10-27T08:10:00Z', OP1, 'VERIFICATION_REJECTED', 'VERIFICATION', 'Чайный дом → Поставщик G', { note: 'В приложенном файле нет подтверждения права представлять этот профиль.' }),
  audit(12, '2026-10-26T13:00:00Z', OP2, 'PRODUCTS_MERGED', 'PRODUCT', 'Сироп ванильный 1 л', { key: 'merged', params: { count: 2, target: 'Сироп ванильный 1 л' } }),
  audit(13, '2026-10-25T10:20:00Z', OP1, 'PRODUCT_CREATED', 'PRODUCT', 'Контейнер бумажный 750 мл'),
  audit(14, '2026-10-24T09:00:00Z', OP1, 'CATEGORY_UPDATED', 'CATEGORY', 'Стаканы и крышки'),
  audit(15, '2026-10-22T13:10:00Z', OP1, 'IMPORT_UPLOADED', 'IMPORT', 'price-e.xlsx', { key: 'supplier', params: { supplier: 'Поставщик E' } }),
  audit(16, '2026-10-22T09:00:00Z', OP2, 'ATTRIBUTE_SAVED', 'CATEGORY', 'Молоко'),
  audit(17, '2026-10-20T09:30:00Z', OP1, 'IMPORT_UPLOADED', 'IMPORT', 'price-b-oct.xlsx', { key: 'supplier', params: { supplier: 'Поставщик B' } }),
  audit(18, '2026-10-20T09:10:00Z', OP1, 'SUPPLIER_CREATED', 'SUPPLIER', 'Поставщик B'),
  audit(19, '2026-10-18T15:45:00Z', OP2, 'MATCH_ALLOWED_ANALOG', 'MATCH', 'Молоко 1,5% · Поставщик G', { key: 'product', params: { product: 'Молоко 2,5% 1 л' }, note: 'Жирность: 1,5 % вместо 2,5 %' }),
  audit(20, '2026-10-16T10:00:00Z', OP1, 'MATCH_UNSUITABLE', 'MATCH', 'Сливки 33% · Поставщик B', { note: 'Другая жирность и назначение — к сливкам 10% не относится.' }),
  audit(21, '2026-10-15T11:00:00Z', OP2, 'IMPORT_UPLOADED', 'IMPORT', 'price-d.csv', { key: 'supplier', params: { supplier: 'Поставщик D' } }),
  audit(22, '2026-10-14T12:30:00Z', OP1, 'CATEGORY_CREATED', 'CATEGORY', 'Чай'),
]

/* ------------------------------------------------------------------ in-memory state */

const clone = <T>(value: T): T => structuredClone(value)

export type ProductInput = {
  nameRu: string
  nameKk: string
  categoryId: string
  brand: string
  attributes: Record<string, string>
  synonyms: string[]
  baseUnit: MeasureUnit
  isDemo: boolean
}

export type CategoryInput = { nameRu: string, nameKk: string, parentId: string | null, slug: string }

export type SupplierInput = {
  name: string
  legalName: string
  bin: string
  categoryIds: string[]
  contacts: { kind: AdminContactKind, value: string }[]
  sourceLabel: string
  sourceUrl: string
  dataDate: string
}

export type DocumentCheckInput = { result: 'VERIFIED' | 'REJECTED', registry: string, comment: string }
export type MatchDecisionInput = { status: MatchDecisionStatus, productId: string | null, differences: string | null }

const stamp = () => new Date().toISOString()
const uid = (prefix: string) => `${prefix}-${Date.now().toString(36)}${Math.floor(Math.random() * 1000).toString(36)}`

export const useAdminData = () => {
  const session = useDemoSession()

  const categories = useState<AdminCategory[]>('admin:categories', () => clone(seedCategories))
  const documentTypes = useState<AdminDocumentType[]>('admin:document-types', () => clone(seedDocumentTypes))
  const zones = useState<AdminDeliveryZone[]>('admin:zones', () => clone(seedZones))
  const products = useState<AdminProduct[]>('admin:products', () => clone(seedProducts))
  const suppliers = useState<AdminSupplier[]>('admin:suppliers', () => clone(seedSuppliers))
  const verifications = useState<AdminVerification[]>('admin:verifications', () => clone(seedVerifications))
  const documents = useState<AdminDocument[]>('admin:documents', () => clone(seedDocuments))
  const matches = useState<AdminMatch[]>('admin:matches', () => clone(seedMatches))
  const imports = useState<AdminImport[]>('admin:imports', () => clone(seedImports))
  const auditLog = useState<AdminAuditEntry[]>('admin:audit', () => clone(seedAudit))

  const actorName = () => session.me.value.displayName

  /** Every change is written to the audit log: who, what, when (F-OPS-06). */
  const record = (action: AuditAction, entityType: AuditEntityType, entityLabel: string, details: Partial<AuditDetails> = {}) => {
    auditLog.value = [
      {
        id: uid('a'),
        at: stamp(),
        actor: { id: 'usr-op-1', displayName: actorName(), role: 'OPERATOR' },
        action,
        entityType,
        entityLabel,
        details: { ...none, ...details },
      },
      ...auditLog.value,
    ]
  }

  const categoryById = (id: string | null | undefined) => categories.value.find(item => item.id === id)
  const productById = (id: string | null | undefined) => products.value.find(item => item.id === id)

  const saveProduct = (input: ProductInput, id: string | null): AdminProduct => {
    const base = {
      name: { ru: input.nameRu.trim(), kk: input.nameKk.trim() || null },
      categoryId: input.categoryId,
      brand: input.brand.trim() || null,
      attributes: Object.fromEntries(Object.entries(input.attributes).filter(([, value]) => String(value ?? '').trim() !== '')),
      synonyms: input.synonyms,
      baseUnit: input.baseUnit,
      isDemo: input.isDemo,
      updatedAt: stamp(),
    }
    const existing = id ? productById(id) : undefined
    if (existing) {
      const updated: AdminProduct = { ...existing, ...base }
      products.value = products.value.map(item => (item.id === existing.id ? updated : item))
      record('PRODUCT_UPDATED', 'PRODUCT', updated.name.ru)
      return updated
    }
    const created: AdminProduct = { id: uid('prd'), offersCount: 0, mergedInto: null, ...base }
    products.value = [created, ...products.value]
    record('PRODUCT_CREATED', 'PRODUCT', created.name.ru)
    return created
  }

  /** Moves PUBLIC offers to the target; the source stays as a hidden record (provenance is kept). */
  const mergeProducts = (sourceId: string, targetId: string) => {
    const source = productById(sourceId)
    const target = productById(targetId)
    if (!source || !target || source.id === target.id) {
      return
    }
    products.value = products.value.map((item) => {
      if (item.id === source.id) {
        return { ...item, mergedInto: target.id, offersCount: 0, updatedAt: stamp() }
      }
      if (item.id === target.id) {
        return { ...item, offersCount: item.offersCount + source.offersCount, updatedAt: stamp() }
      }
      return item
    })
    record('PRODUCTS_MERGED', 'PRODUCT', source.name.ru, { key: 'merged', params: { count: source.offersCount, target: target.name.ru } })
  }

  const saveCategory = (input: CategoryInput, id: string | null) => {
    const name = { ru: input.nameRu.trim(), kk: input.nameKk.trim() || null }
    if (id) {
      categories.value = categories.value.map(item => (item.id === id ? { ...item, name, parentId: input.parentId, slug: input.slug.trim() } : item))
      record('CATEGORY_UPDATED', 'CATEGORY', name.ru)
      return id
    }
    const created: AdminCategory = {
      id: uid('cat'), parentId: input.parentId, slug: input.slug.trim(), name,
      sortOrder: categories.value.filter(item => item.parentId === input.parentId).length + 1, attributeDefs: [], requiredDocuments: [],
    }
    categories.value = [...categories.value, created]
    record('CATEGORY_CREATED', 'CATEGORY', name.ru)
    return created.id
  }

  const saveAttributeDef = (categoryId: string, def: AdminAttributeDef, originalKey: string | null) => {
    const owner = categoryById(categoryId)
    if (!owner) {
      return
    }
    const defs = originalKey
      ? owner.attributeDefs.map(item => (item.key === originalKey ? def : item))
      : [...owner.attributeDefs, def]
    categories.value = categories.value.map(item => (item.id === categoryId ? { ...item, attributeDefs: defs } : item))
    record('ATTRIBUTE_SAVED', 'CATEGORY', `${owner.name.ru} · ${def.name.ru}`)
  }

  const setRequiredDocuments = (categoryId: string, list: AdminRequiredDocument[]) => {
    const owner = categoryById(categoryId)
    if (!owner) {
      return
    }
    categories.value = categories.value.map(item => (item.id === categoryId ? { ...item, requiredDocuments: list } : item))
    record('REQUIRED_DOCUMENTS_CHANGED', 'CATEGORY', owner.name.ru)
  }

  const saveZone = (input: { name: string, description: string }, id: string | null) => {
    const description = input.description.trim() || null
    if (id) {
      zones.value = zones.value.map(item => (item.id === id ? { ...item, name: input.name.trim(), description } : item))
    }
    else {
      zones.value = [...zones.value, { id: uid('zone'), name: input.name.trim(), description, sortOrder: zones.value.length + 1 }]
    }
    record('REFERENCE_SAVED', 'REFERENCE', input.name.trim())
  }

  const saveDocumentType = (input: { code: string, name: string, description: string }, originalCode: string | null) => {
    const next: AdminDocumentType = { code: input.code.trim().toUpperCase(), name: input.name.trim(), description: input.description.trim() || null }
    documentTypes.value = originalCode
      ? documentTypes.value.map(item => (item.code === originalCode ? next : item))
      : [...documentTypes.value, next]
    record('REFERENCE_SAVED', 'REFERENCE', next.name)
  }

  const saveSupplier = (input: SupplierInput, id: string | null): AdminSupplier => {
    const contacts = input.contacts.filter(contact => contact.value.trim() !== '')
    const fields = {
      name: input.name.trim(),
      legalName: input.legalName.trim() || null,
      bin: input.bin.trim() || null,
      categoryIds: input.categoryIds,
      contacts,
      source: { kind: 'OPERATOR' as const, label: input.sourceLabel.trim(), url: input.sourceUrl.trim() || null },
      dataDate: input.dataDate,
      updatedAt: stamp(),
    }
    const existing = id ? suppliers.value.find(item => item.id === id) : undefined
    if (existing) {
      const updated: AdminSupplier = { ...existing, ...fields }
      suppliers.value = suppliers.value.map(item => (item.id === existing.id ? updated : item))
      record('SUPPLIER_UPDATED', 'SUPPLIER', updated.name)
      return updated
    }
    const created: AdminSupplier = { id: uid('sup'), managed: false, verificationStatus: 'UNVERIFIED', offersCount: 0, isDemo: false, ...fields }
    suppliers.value = [created, ...suppliers.value]
    record('SUPPLIER_CREATED', 'SUPPLIER', created.name)
    return created
  }

  const decideVerification = (id: string, decision: 'APPROVE' | 'REJECT', reason: string) => {
    const request = verifications.value.find(item => item.id === id)
    if (!request || request.status !== 'PENDING') {
      return
    }
    const trimmed = reason.trim() || null
    verifications.value = verifications.value.map(item => (item.id === id
      ? {
          ...item,
          status: decision === 'APPROVE' ? 'APPROVED' : 'REJECTED',
          decision: { decision, reason: trimmed, decidedAt: stamp(), decidedBy: actorName() },
        }
      : item))
    suppliers.value = suppliers.value.map((item) => {
      if (item.id !== request.supplierId) {
        return item
      }
      if (decision === 'APPROVE') {
        return { ...item, verificationStatus: 'VERIFIED', managed: request.kind === 'CLAIM_PROFILE' ? true : item.managed }
      }
      return request.kind === 'VERIFY_ORGANIZATION' ? { ...item, verificationStatus: 'REJECTED' } : item
    })
    record(decision === 'APPROVE' ? 'VERIFICATION_APPROVED' : 'VERIFICATION_REJECTED', 'VERIFICATION', request.organization.name, { note: trimmed })
  }

  const verifyDocument = (id: string, input: DocumentCheckInput) => {
    const target = documents.value.find(item => item.id === id)
    if (!target || target.verification.status !== 'NOT_CHECKED') {
      return
    }
    const comment = input.comment.trim() || null
    documents.value = documents.value.map(item => (item.id === id
      ? { ...item, verification: { status: input.result, registry: input.registry, checkedAt: stamp(), checkedBy: actorName(), reason: comment } }
      : item))
    record(input.result === 'VERIFIED' ? 'DOCUMENT_VERIFIED' : 'DOCUMENT_REJECTED', 'DOCUMENT', target.title, { key: 'registry', params: { registry: input.registry }, note: comment })
  }

  const decideMatch = (offerId: string, input: MatchDecisionInput) => {
    const target = matches.value.find(item => item.offerId === offerId)
    if (!target) {
      return
    }
    const productName = productById(input.productId)?.name.ru ?? null
    matches.value = matches.value.map(item => (item.offerId === offerId
      ? { ...item, decision: { status: input.status, productId: input.productId, productName, differences: input.differences?.trim() || null, decidedAt: stamp(), decidedBy: actorName() } }
      : item))
    const action = `MATCH_${input.status}` as AuditAction
    record(action, 'MATCH', `${target.title} · ${target.supplierName}`, {
      key: productName ? 'product' : null,
      params: productName ? { product: productName } : {},
      note: input.differences?.trim() || null,
    })
  }

  const addMatchCandidate = (offerId: string, productId: string) => {
    matches.value = matches.value.map(item => (item.offerId === offerId && !item.candidateIds.includes(productId)
      ? { ...item, candidateIds: [...item.candidateIds, productId] }
      : item))
  }

  const addImport = (supplierId: string, fileName: string): AdminImport | undefined => {
    const owner = suppliers.value.find(item => item.id === supplierId)
    if (!owner) {
      return undefined
    }
    const created: AdminImport = {
      id: uid('imp'), supplierId, supplierName: owner.name, fileName, status: 'PARSING',
      stats: { total: 0, valid: 0, warnings: 0, errors: 0, excluded: 0, published: 0 }, failure: null, createdBy: actorName(), createdAt: stamp(),
    }
    imports.value = [created, ...imports.value]
    record('IMPORT_UPLOADED', 'IMPORT', fileName, { key: 'supplier', params: { supplier: owner.name } })
    return created
  }

  return {
    categories, documentTypes, zones, products, suppliers, verifications, documents, matches, imports, auditLog,
    categoryById, productById,
    saveProduct, mergeProducts, saveCategory, saveAttributeDef, setRequiredDocuments, saveZone, saveDocumentType,
    saveSupplier, decideVerification, verifyDocument, decideMatch, addMatchCandidate, addImport,
  }
}

/* ------------------------------------------------------------------ matching helpers */

export type ComparisonState = 'same' | 'different' | 'missing' | 'extra'

export type ComparisonRow = {
  key: string
  name: string
  /** What the supplier's offer says (`null` — not stated). */
  offer: string | null
  /** What the catalogue product says (`null` — not set). */
  candidate: string | null
  state: ComparisonState
  matchRelevant: boolean
}

const normalise = (value: string | null | undefined) => (value ?? '').trim().toLowerCase().replace(',', '.')

/**
 * Attribute-by-attribute comparison of a supplier offer with one catalogue product.
 * `different` and `missing` (the supplier does not say) in a match-relevant attribute — and a
 * different brand — block «Точное совпадение»: unknown is not «same». `extra` (only the offer says)
 * is shown but does not block.
 */
export const compareOfferWithProduct = (
  offer: Pick<AdminMatch, 'brand' | 'attributes'>,
  candidate: AdminProduct,
  candidateCategory: AdminCategory | undefined,
  labels: { brand: string, yes: string, no: string },
): ComparisonRow[] => {
  const rows: ComparisonRow[] = []
  if (offer.brand || candidate.brand) {
    const same = normalise(offer.brand) === normalise(candidate.brand)
    rows.push({
      key: 'brand',
      name: labels.brand,
      offer: offer.brand,
      candidate: candidate.brand,
      state: same ? 'same' : !offer.brand ? 'missing' : !candidate.brand ? 'extra' : 'different',
      matchRelevant: true,
    })
  }
  for (const def of candidateCategory?.attributeDefs ?? []) {
    const offerRaw = offer.attributes[def.key]
    const candidateRaw = candidate.attributes[def.key]
    const hasOffer = normalise(offerRaw) !== ''
    const hasCandidate = normalise(candidateRaw) !== ''
    if (!hasOffer && !hasCandidate) {
      continue
    }
    let state: ComparisonState
    if (hasOffer && hasCandidate) {
      state = normalise(offerRaw) === normalise(candidateRaw) ? 'same' : 'different'
    }
    else {
      state = hasCandidate ? 'missing' : 'extra'
    }
    rows.push({
      key: def.key,
      name: def.name.ru,
      offer: formatAttribute(def, offerRaw, labels),
      candidate: formatAttribute(def, candidateRaw, labels),
      state,
      matchRelevant: def.matchRelevant,
    })
  }
  return rows
}

/** «Точное совпадение» is allowed only when nothing relevant differs or is unknown. */
export const canBeExact = (rows: ComparisonRow[]): boolean =>
  rows.every(row => row.state === 'same' || row.state === 'extra' || !row.matchRelevant)

/* ------------------------------------------------------------------ overview */

export const IMPORT_ATTENTION: ImportStatus[] = ['READY_FOR_REVIEW', 'NEEDS_MAPPING']

/** Imports that need the operator: failed ones and ones waiting for review with row errors. */
export const importNeedsAttention = (item: AdminImport): boolean =>
  item.status === 'FAILED' || (IMPORT_ATTENTION.includes(item.status) && item.stats.errors > 0)
