/**
 * Synthetic price-list import for the mockups (docs/api/06-supplier.md → «Импорт»). The same flow
 * serves the supplier's public price list (`SUPPLIER_PUBLIC`) and the cafe's private one
 * (`CAFE_PRIVATE`), so this module is exported for both. The file, rows, prices and brands are invented.
 *
 * `applyRowPatch` imitates what the server does on `PATCH …/rows/{rowId}`: it recomputes issues and
 * status. Rules (S-02, §9): a missing price is never 0, a pack price is never a unit price, ERROR and
 * EXCLUDED rows are never published, an uncertain match goes to review.
 */
import {
  isPackValid,
  kzt,
  type Availability,
  type OfferPack,
  type OfferPrice,
} from '~/mocks/supplier'

export type ImportStatus
  = | 'UPLOADED' | 'PARSING' | 'NEEDS_MAPPING' | 'READY_FOR_REVIEW'
    | 'PUBLISHING' | 'PUBLISHED' | 'FAILED' | 'CANCELLED'

export type ImportTarget = 'SUPPLIER_PUBLIC' | 'CAFE_PRIVATE'

/** Index of a column in the file, from 0. */
export type ColumnRef = number

export type ColumnMapping = {
  title: ColumnRef
  sku?: ColumnRef
  brand?: ColumnRef
  category?: ColumnRef
  /** Free text «6х1 л», «мешок 25 кг» — parsed by the server. */
  packText?: ColumnRef
  packKind?: ColumnRef
  innerCount?: ColumnRef
  contentValue?: ColumnRef
  contentUnit?: ColumnRef
  price: ColumnRef
  /** A column, or one value for the whole file. */
  pricePer?: ColumnRef | { fixed: 'PACK' | 'L' | 'ML' | 'KG' | 'G' | 'PCS' | 'BUNCH' | 'BUNDLE' }
  availability?: ColumnRef
}

export type MappingUpdate = {
  sheet: string | null
  headerRow: number | null
  mapping: ColumnMapping
}

export type ImportColumn = { index: number, header: string, samples: string[] }

export type ImportStats = {
  total: number
  valid: number
  warnings: number
  errors: number
  excluded: number
  published: number
}

export type PriceImport = {
  id: string
  target: ImportTarget
  status: ImportStatus
  file: { name: string, size: number }
  sheets: string[]
  sheet: string | null
  headerRow: number | null
  columns: ImportColumn[]
  /** The server proposes it automatically; the user confirms. */
  mapping: ColumnMapping | null
  stats: ImportStats
  failure: { code: string, message: string } | null
  createdBy: string
  createdAt: string
  publishedAt: string | null
  version: number
}

export type RowIssueCode
  = | 'PRICE_MISSING' | 'PRICE_NOT_NUMBER' | 'PRICE_BASIS_AMBIGUOUS'
    | 'PACK_UNPARSED' | 'UNIT_UNKNOWN' | 'CATEGORY_UNKNOWN'
    | 'DUPLICATE_ROW' | 'MATCH_UNCERTAIN' | 'VALUE_SUSPICIOUS'

/** Extension: the contract does not say which issue blocks the row; the mock makes it explicit. */
export type RowIssue = { code: RowIssueCode, field: string | null, message: string, severity: 'ERROR' | 'WARNING' }

export type ImportRowStatus = 'VALID' | 'WARNING' | 'ERROR' | 'EXCLUDED'
export type ImportMatchStatus = 'EXACT' | 'ALLOWED_ANALOG' | 'NEEDS_CONFIRMATION' | 'UNSUITABLE'
export type ImportRowAction = 'CREATE' | 'UPDATE' | 'SKIP'

export type ParsedRow = {
  title: string | null
  brand: string | null
  categoryId: string | null
  pack: OfferPack | null
  /** `null` — the price was not recognized (error). An object with `amount: null` is «цена по запросу». */
  price: OfferPrice | null
  availability: Availability
}

export type ImportRow = {
  id: string
  rowNumber: number
  raw: Record<string, string>
  parsed: ParsedRow
  status: ImportRowStatus
  issues: RowIssue[]
  match: {
    productId: string | null
    productName: string | null
    status: ImportMatchStatus
    candidates: { productId: string, name: string }[]
  }
  action: ImportRowAction
  existingOfferId: string | null
  /** A warning was looked at and accepted. */
  acknowledged: boolean
  version: number
}

export type RowPatch = {
  parsed?: Partial<ParsedRow>
  productId?: string | null
  action?: ImportRowAction
  acknowledged?: boolean
}

export type BulkOperation = 'EXCLUDE' | 'INCLUDE' | 'ACKNOWLEDGE'

/* ------------------------------------------------------------------ row logic (server imitation) */

const hasIssue = (row: ImportRow, code: RowIssueCode) => row.issues.some(issue => issue.code === code)

const nameOf = (row: ImportRow, productId: string | null): string | null =>
  productId === null ? null : row.match.candidates.find(item => item.productId === productId)?.name ?? row.match.productName

/** Recomputes issues and status from the parsed values. EXCLUDED rows keep their issues. */
export const recomputeRow = (row: ImportRow): ImportRow => {
  if (row.action === 'SKIP') {
    return { ...row, status: 'EXCLUDED' }
  }
  const issues: RowIssue[] = []
  const { price, pack } = row.parsed

  if (price === null) {
    issues.push(hasIssue(row, 'PRICE_NOT_NUMBER')
      ? { code: 'PRICE_NOT_NUMBER', field: 'price', message: 'В колонке цены не число. Цена не станет нулём.', severity: 'ERROR' }
      : { code: 'PRICE_MISSING', field: 'price', message: 'В колонке цены пусто. Цена не станет нулём.', severity: 'ERROR' })
  }
  else if (price.amount === null) {
    issues.push({ code: 'PRICE_MISSING', field: 'price', message: 'Цена не указана: предложение будет опубликовано как «цена по запросу».', severity: 'WARNING' })
  }
  else if (price.per === null) {
    issues.push({ code: 'PRICE_BASIS_AMBIGUOUS', field: 'price', message: 'Из файла не ясно, цена за упаковку или за единицу.', severity: 'WARNING' })
  }

  if (pack === null || !isPackValid(pack)) {
    issues.push({ code: 'PACK_UNPARSED', field: 'pack', message: 'Фасовка не распознана или указана неверно.', severity: 'ERROR' })
  }

  if (row.match.productId !== null && row.match.status === 'NEEDS_CONFIRMATION') {
    issues.push({
      code: 'MATCH_UNCERTAIN',
      field: 'match',
      message: row.issues.find(issue => issue.code === 'MATCH_UNCERTAIN')?.message
        ?? `Ближайший товар каталога — «${row.match.productName}». Соответствие не подтверждено.`,
      severity: 'WARNING',
    })
  }

  const status: ImportRowStatus = issues.some(issue => issue.severity === 'ERROR')
    ? 'ERROR'
    : issues.length > 0 ? 'WARNING' : 'VALID'
  return { ...row, issues, status }
}

export const applyRowPatch = (row: ImportRow, patch: RowPatch): ImportRow => {
  const next: ImportRow = {
    ...row,
    parsed: { ...row.parsed, ...patch.parsed },
    action: patch.action ?? row.action,
    acknowledged: patch.acknowledged ?? row.acknowledged,
    version: row.version + 1,
  }
  if (patch.productId !== undefined) {
    next.match = { ...row.match, productId: patch.productId, productName: nameOf(row, patch.productId) }
  }
  return recomputeRow(next)
}

/** The patch that a bulk operation applies to one row (`POST …/rows/bulk`). */
export const bulkPatch = (row: ImportRow, operation: BulkOperation): RowPatch | null => {
  if (operation === 'EXCLUDE') {
    return row.action === 'SKIP' ? null : { action: 'SKIP' }
  }
  if (operation === 'INCLUDE') {
    return row.action === 'SKIP' ? { action: row.existingOfferId ? 'UPDATE' : 'CREATE' } : null
  }
  return row.status === 'WARNING' && !row.acknowledged && !hasAmbiguousBasis(row) ? { acknowledged: true } : null
}

/** A known price without «за что» (упаковку или единицу) is never published, even when acknowledged. */
export const hasAmbiguousBasis = (row: ImportRow): boolean => hasIssue(row, 'PRICE_BASIS_AMBIGUOUS')

/** Published: VALID rows and acknowledged WARNING rows. ERROR, EXCLUDED and unclear price basis never. */
export const isPublishable = (row: ImportRow): boolean =>
  (row.status === 'VALID' || (row.status === 'WARNING' && row.acknowledged)) && !hasAmbiguousBasis(row)

export const summarizeRows = (rows: ImportRow[]) => {
  const count = (status: ImportRowStatus) => rows.filter(row => row.status === status).length
  const publishable = rows.filter(isPublishable)
  return {
    total: rows.length,
    valid: count('VALID'),
    warnings: count('WARNING'),
    errors: count('ERROR'),
    excluded: count('EXCLUDED'),
    publishable: publishable.length,
    toCreate: publishable.filter(row => row.action === 'CREATE').length,
    toUpdate: publishable.filter(row => row.action === 'UPDATE').length,
    toReview: publishable.filter(row => hasIssue(row, 'MATCH_UNCERTAIN')).length,
    unacknowledged: rows.filter(row => row.status === 'WARNING' && !row.acknowledged && !hasAmbiguousBasis(row)).length,
    unclearBasis: rows.filter(row => row.status === 'WARNING' && hasAmbiguousBasis(row)).length,
  }
}

/* ------------------------------------------------------------------ demo import */

const HEADERS = ['Артикул', 'Наименование', 'Фасовка', 'Цена', 'Ед.', 'Бренд', 'Группа', 'Остаток'] as const
type Header = (typeof HEADERS)[number]

const raw = (values: Record<Header, string>): Record<string, string> => ({ ...values })

type RowSeed = Omit<ImportRow, 'version' | 'acknowledged' | 'issues' | 'status'> & {
  issues?: RowIssue[]
  acknowledged?: boolean
}

const makeRow = (seed: RowSeed): ImportRow => {
  const base: ImportRow = { issues: [], acknowledged: false, status: 'VALID', version: 1, ...seed }
  // The seed's issues carry the server's wording (match explanation); the status comes from the same rules.
  return recomputeRow(base)
}

const noMatch = { productId: null, productName: null, status: 'NEEDS_CONFIRMATION' as const, candidates: [] }

export const demoImportRows = (): ImportRow[] => [
  makeRow({
    id: 'ir-1', rowNumber: 2,
    raw: raw({ 'Артикул': 'DA-0301', 'Наименование': 'Молоко 3,2% 1л', 'Фасовка': '6х1л', 'Цена': '3 900', 'Ед.': 'кор.', 'Бренд': 'Daily', 'Группа': 'Молочные', 'Остаток': 'есть' }),
    parsed: { title: 'Молоко 3,2% 1 л', brand: 'Daily', categoryId: 'dairy', pack: { kind: 'CRATE', innerCount: 6, content: { value: '1', unit: 'L' } }, price: { amount: kzt(3900), per: 'PACK' }, availability: 'CONFIRMED' },
    match: { productId: 'milk', productName: 'Молоко 3,2%', status: 'EXACT', candidates: [{ productId: 'milk', name: 'Молоко 3,2%' }] },
    action: 'CREATE', existingOfferId: null,
  }),
  makeRow({
    id: 'ir-2', rowNumber: 3,
    raw: raw({ 'Артикул': 'DA-0410', 'Наименование': 'Сливки 10% 1л', 'Фасовка': '10х1л', 'Цена': '8 900', 'Ед.': 'кор.', 'Бренд': 'Daily', 'Группа': 'Молочные', 'Остаток': 'есть' }),
    parsed: { title: 'Сливки 10% 1 л', brand: 'Daily', categoryId: 'dairy', pack: { kind: 'CRATE', innerCount: 10, content: { value: '1', unit: 'L' } }, price: { amount: kzt(8900), per: 'PACK' }, availability: 'CONFIRMED' },
    match: { productId: 'cream', productName: 'Сливки 10%', status: 'EXACT', candidates: [{ productId: 'cream', name: 'Сливки 10%' }] },
    action: 'UPDATE', existingOfferId: 'off-02',
  }),
  makeRow({
    id: 'ir-3', rowNumber: 4,
    raw: raw({ 'Артикул': 'RL-100', 'Наименование': 'Кофе Espresso Blend 1кг', 'Фасовка': '1 кг', 'Цена': '8 900', 'Ед.': 'кг', 'Бренд': 'Roast Lab', 'Группа': 'Кофе', 'Остаток': 'есть' }),
    parsed: { title: 'Кофе в зёрнах Espresso Blend', brand: 'Roast Lab', categoryId: 'coffee', pack: { kind: 'BAG', innerCount: 1, content: { value: '1', unit: 'KG' } }, price: { amount: kzt(8900), per: 'KG' }, availability: 'CONFIRMED' },
    match: { productId: 'coffee', productName: 'Кофе в зёрнах', status: 'EXACT', candidates: [{ productId: 'coffee', name: 'Кофе в зёрнах' }] },
    action: 'UPDATE', existingOfferId: 'off-03',
  }),
  makeRow({
    id: 'ir-4', rowNumber: 5,
    raw: raw({ 'Артикул': 'PT-25', 'Наименование': 'Сахар белый, мешок 25кг', 'Фасовка': 'мешок 25 кг', 'Цена': '19 500', 'Ед.': 'меш.', 'Бренд': 'Pantry', 'Группа': 'Бакалея', 'Остаток': 'нет' }),
    parsed: { title: 'Сахар белый, мешок', brand: 'Pantry', categoryId: 'coffee', pack: { kind: 'BAG', innerCount: 1, content: { value: '25', unit: 'KG' } }, price: { amount: kzt(19500), per: 'PACK' }, availability: 'ABSENT' },
    match: { productId: 'sugar', productName: 'Сахар белый', status: 'EXACT', candidates: [{ productId: 'sugar', name: 'Сахар белый' }] },
    action: 'UPDATE', existingOfferId: 'off-13',
  }),
  makeRow({
    id: 'ir-5', rowNumber: 6,
    raw: raw({ 'Артикул': 'PC-L90', 'Наименование': 'Крышки для стаканов 90мм', 'Фасовка': '20х50шт', 'Цена': '18 500', 'Ед.': '', 'Бренд': 'Paper Co.', 'Группа': 'Упаковка', 'Остаток': '' }),
    parsed: { title: 'Крышки для стаканов 90 мм', brand: 'Paper Co.', categoryId: 'packaging', pack: { kind: 'BOX', innerCount: 20, content: { value: '50', unit: 'PCS' } }, price: { amount: kzt(18500), per: null }, availability: 'UNKNOWN' },
    match: { productId: 'lids', productName: 'Крышки для стаканов', status: 'EXACT', candidates: [{ productId: 'lids', name: 'Крышки для стаканов' }] },
    action: 'UPDATE', existingOfferId: 'off-07',
  }),
  makeRow({
    id: 'ir-6', rowNumber: 7,
    raw: raw({ 'Артикул': 'DA-0325', 'Наименование': 'Молоко 2,5% 1л', 'Фасовка': '12х1л', 'Цена': '6 800', 'Ед.': 'кор.', 'Бренд': 'Daily', 'Группа': 'Молочные', 'Остаток': 'есть' }),
    parsed: { title: 'Молоко 2,5% 1 л', brand: 'Daily', categoryId: 'dairy', pack: { kind: 'CRATE', innerCount: 12, content: { value: '1', unit: 'L' } }, price: { amount: kzt(6800), per: 'PACK' }, availability: 'CONFIRMED' },
    match: { productId: 'milk', productName: 'Молоко 3,2%', status: 'NEEDS_CONFIRMATION', candidates: [{ productId: 'milk', name: 'Молоко 3,2%' }, { productId: 'cream', name: 'Сливки 10%' }] },
    issues: [{ code: 'MATCH_UNCERTAIN', field: 'match', message: 'В файле «Молоко 2,5% 1 л». Ближайшее в каталоге — «Молоко 3,2%»: жирность отличается, соответствие не подтверждено.', severity: 'WARNING' }],
    action: 'CREATE', existingOfferId: null,
  }),
  makeRow({
    id: 'ir-7', rowNumber: 8,
    raw: raw({ 'Артикул': 'BR-021', 'Наименование': 'Сироп Ваниль 1л Barista', 'Фасовка': '1 л', 'Цена': '4 600', 'Ед.': 'бут.', 'Бренд': 'Barista', 'Группа': 'Сиропы', 'Остаток': 'под заказ' }),
    parsed: { title: 'Сироп ваниль 1 л', brand: 'Barista', categoryId: 'syrup', pack: { kind: 'BOTTLE', innerCount: 1, content: { value: '1', unit: 'L' } }, price: { amount: kzt(4600), per: 'PACK' }, availability: 'UNKNOWN' },
    match: { productId: 'syrup', productName: 'Сироп ванильный', status: 'NEEDS_CONFIRMATION', candidates: [{ productId: 'syrup', name: 'Сироп ванильный' }] },
    issues: [{ code: 'MATCH_UNCERTAIN', field: 'match', message: 'Ближайший товар — «Сироп ванильный» другого бренда (Flavor). Бренд различается, соответствие не подтверждено.', severity: 'WARNING' }],
    action: 'CREATE', existingOfferId: null,
  }),
  makeRow({
    id: 'ir-8', rowNumber: 9,
    raw: raw({ 'Артикул': 'FL-022', 'Наименование': 'Сироп карамельный 1л', 'Фасовка': '1л', 'Цена': '', 'Ед.': 'бут.', 'Бренд': 'Flavor', 'Группа': 'Сиропы', 'Остаток': 'есть' }),
    parsed: { title: 'Сироп карамельный 1 л', brand: 'Flavor', categoryId: 'syrup', pack: { kind: 'BOTTLE', innerCount: 1, content: { value: '1', unit: 'L' } }, price: null, availability: 'CONFIRMED' },
    match: noMatch,
    action: 'UPDATE', existingOfferId: 'off-05',
  }),
  makeRow({
    id: 'ir-9', rowNumber: 10,
    raw: raw({ 'Артикул': 'AQ-19', 'Наименование': 'Вода питьевая 19л', 'Фасовка': 'бут?', 'Цена': '1 100', 'Ед.': 'бут.', 'Бренд': 'Aqua', 'Группа': 'Напитки', 'Остаток': 'есть' }),
    parsed: { title: 'Вода питьевая 19 л', brand: 'Aqua', categoryId: 'syrup', pack: null, price: { amount: kzt(1100), per: 'PACK' }, availability: 'CONFIRMED' },
    match: { productId: 'water', productName: 'Вода питьевая', status: 'EXACT', candidates: [{ productId: 'water', name: 'Вода питьевая' }] },
    action: 'UPDATE', existingOfferId: 'off-09',
  }),
  makeRow({
    id: 'ir-10', rowNumber: 11,
    raw: raw({ 'Артикул': 'PC-C750', 'Наименование': 'Контейнер бумажный 750мл', 'Фасовка': '25х1шт', 'Цена': 'уточняйте', 'Ед.': 'уп.', 'Бренд': 'Paper Co.', 'Группа': 'Упаковка', 'Остаток': '' }),
    parsed: { title: 'Контейнер бумажный 750 мл', brand: 'Paper Co.', categoryId: 'packaging', pack: { kind: 'PACK', innerCount: 25, content: { value: '1', unit: 'PCS' } }, price: null, availability: 'UNKNOWN' },
    match: { productId: 'container', productName: 'Контейнер бумажный', status: 'EXACT', candidates: [{ productId: 'container', name: 'Контейнер бумажный' }] },
    issues: [{ code: 'PRICE_NOT_NUMBER', field: 'price', message: 'В колонке цены текст «уточняйте», а не число.', severity: 'ERROR' }],
    action: 'UPDATE', existingOfferId: 'off-11',
  }),
  makeRow({
    id: 'ir-11', rowNumber: 12,
    raw: raw({ 'Артикул': 'PC-250', 'Наименование': 'Стаканы бумажные 250 мл', 'Фасовка': '50шт', 'Цена': '1 900', 'Ед.': 'уп.', 'Бренд': 'Paper Co.', 'Группа': 'Упаковка', 'Остаток': 'есть' }),
    parsed: { title: 'Стаканы бумажные 250 мл', brand: 'Paper Co.', categoryId: 'packaging', pack: { kind: 'PACK', innerCount: 50, content: { value: '1', unit: 'PCS' } }, price: { amount: kzt(1900), per: 'PACK' }, availability: 'CONFIRMED' },
    match: { productId: null, productName: null, status: 'NEEDS_CONFIRMATION', candidates: [] },
    action: 'SKIP', existingOfferId: null,
  }),
  makeRow({
    id: 'ir-12', rowNumber: 13,
    raw: raw({ 'Артикул': 'CL-5', 'Наименование': 'Средство для посуды 5л', 'Фасовка': '5 л', 'Цена': '3 100', 'Ед.': 'кан.', 'Бренд': 'Clean', 'Группа': 'Химия', 'Остаток': 'есть' }),
    parsed: { title: 'Средство для посуды 5 л', brand: 'Clean', categoryId: 'cleaning', pack: { kind: 'CAN', innerCount: 1, content: { value: '5', unit: 'L' } }, price: { amount: kzt(3100), per: 'PACK' }, availability: 'CONFIRMED' },
    match: { productId: 'cleaner', productName: 'Средство для посуды', status: 'EXACT', candidates: [{ productId: 'cleaner', name: 'Средство для посуды' }] },
    action: 'UPDATE', existingOfferId: 'off-12',
  }),
]

const demoColumns = (): ImportColumn[] => {
  const sample = demoImportRows().slice(0, 3)
  return HEADERS.map((header, index) => ({
    index,
    header,
    samples: sample.map(row => row.raw[header] ?? '').filter(value => value !== ''),
  }))
}

/** What the server proposes: title, price and «за что цена» from the columns «Наименование», «Цена», «Ед.». */
export const demoSuggestedMapping = (): ColumnMapping => ({
  title: 1, sku: 0, brand: 5, category: 6, packText: 2, price: 3, pricePer: 4, availability: 7,
})

const statsOf = (rows: ImportRow[], published = 0): ImportStats => {
  const summary = summarizeRows(rows)
  return { total: summary.total, valid: summary.valid, warnings: summary.warnings, errors: summary.errors, excluded: summary.excluded, published }
}

export const DEMO_IMPORT_ID = 'imp-demo'

/** The import the demo opens: columns are suggested, rows are waiting for the user. */
export const demoImport = (target: ImportTarget = 'SUPPLIER_PUBLIC'): PriceImport => ({
  id: DEMO_IMPORT_ID,
  target,
  status: 'NEEDS_MAPPING',
  file: { name: 'prajs-noyabr.xlsx', size: 184_320 },
  sheets: ['Прайс', 'Условия'],
  sheet: 'Прайс',
  headerRow: 1,
  columns: demoColumns(),
  mapping: demoSuggestedMapping(),
  stats: statsOf(demoImportRows()),
  failure: null,
  createdBy: 'Ержан Демо',
  createdAt: '2026-11-03T08:20:00Z',
  publishedAt: null,
  version: 1,
})

/** All imports of the list page; the first one is the open demo import. */
export const demoImports = (): PriceImport[] => [
  demoImport(),
  {
    id: 'imp-101', target: 'SUPPLIER_PUBLIC', status: 'PUBLISHED',
    file: { name: 'prajs-oktyabr.xlsx', size: 211_456 }, sheets: ['Прайс'], sheet: 'Прайс', headerRow: 1,
    columns: [], mapping: null,
    stats: { total: 48, valid: 41, warnings: 5, errors: 2, excluded: 0, published: 44 },
    failure: null, createdBy: 'Ержан Демо', createdAt: '2026-10-19T12:00:00Z', publishedAt: '2026-10-19T12:25:00Z', version: 6,
  },
  {
    id: 'imp-100', target: 'SUPPLIER_PUBLIC', status: 'FAILED',
    file: { name: 'prajs-test.csv', size: 9_800 }, sheets: [], sheet: null, headerRow: null,
    columns: [], mapping: null,
    stats: { total: 0, valid: 0, warnings: 0, errors: 0, excluded: 0, published: 0 },
    failure: { code: 'FILE_UNREADABLE', message: 'Не удалось прочитать файл: кодировка не распознана. Сохраните CSV в UTF-8 и загрузите снова.' },
    createdBy: 'Ержан Демо', createdAt: '2026-10-15T09:10:00Z', publishedAt: null, version: 1,
  },
]

export const importRowsFor = (importId: string): ImportRow[] => (importId === DEMO_IMPORT_ID ? demoImportRows() : [])
