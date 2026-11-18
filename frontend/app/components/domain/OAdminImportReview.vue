<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import { toApiError } from '~/utils/api-client'
import type { OfferPackSpec } from '~/utils/api-types-catalog'
import type {
  BulkOperation,
  ColumnMapping,
  ImportRow,
  ImportStatus,
  Page,
  PriceImport,
  RowIssueCode,
  RowPatch,
  RowStatus,
} from '~/utils/api-types-supplier'
import { formatDate } from '~/utils/format'
import { createAttemptKey } from '~/utils/session'
import type { AdminImportApi } from '~/utils/supplier-api'
import {
  MEASURE_UNITS,
  NONE,
  PACK_KINDS,
  PRICE_BASES,
  contentNumber,
  hasValidDecimals,
  isPackValid,
  kzt,
  moneyNumber,
  optionalColumn,
  priceBasisProp,
} from '~/utils/supplier-view'
import type { StatusTone } from '~/utils/status'

/**
 * Operator review of one price import (F-OPS-05, F-SUP-06): columns → rows → publication, on the real
 * API. The upload is synchronous on the backend, so the import comes already parsed
 * (NEEDS_MAPPING / READY_FOR_REVIEW / FAILED) and nothing is polled. Every change goes to the server and
 * the server's answer is what is shown: row status is recalculated there.
 *
 * Rules kept visible: a missing price never becomes 0 («цена по запросу» is accepted explicitly);
 * a price per pack is never turned into a unit price (the basis is chosen, never inferred); ERROR and
 * EXCLUDED rows are never published; publishing sends ONE Idempotency-Key per attempt.
 * Imported cells are data, shown as text only.
 */
const props = defineProps<{
  api: AdminImportApi
  priceImport: PriceImport
}>()

const emit = defineEmits<{
  'update:priceImport': [value: PriceImport]
  'cancelled': []
}>()

const { t, te } = useI18n()
const { toast } = useToast()
const { handle } = useErrorHandling()
const format = useSupplierFormat()
const categories = useCategories()

const status = computed<ImportStatus>(() => props.priceImport.status)
const importId = computed(() => props.priceImport.id)
const busy = ref(false)

const STATUS_TONES: Record<ImportStatus, StatusTone> = {
  UPLOADED: 'neutral', PARSING: 'info', NEEDS_MAPPING: 'warn', READY_FOR_REVIEW: 'warn',
  PUBLISHING: 'info', PUBLISHED: 'success', FAILED: 'error', CANCELLED: 'neutral',
}
const stats = computed(() => props.priceImport.stats)
const canEditRows = computed(() => status.value === 'READY_FOR_REVIEW')
const canEditMapping = computed(() => status.value === 'NEEDS_MAPPING' || status.value === 'READY_FOR_REVIEW')
const canCancel = computed(() => status.value !== 'PUBLISHED' && status.value !== 'CANCELLED' && status.value !== 'PUBLISHING')

/* ------------------------------------------------------------------ columns (mapping) */

type FieldKey = 'title' | 'price' | 'pricePerColumn' | 'packText' | 'packKind' | 'innerCount' | 'contentValue' | 'contentUnit' | 'sku' | 'brand' | 'category' | 'availability'
type Draft = Record<FieldKey, string | null>

const columnOf = (value: number | undefined): string | null => (value === undefined ? null : String(value))

const draft = reactive<Draft>({
  title: null, price: null, pricePerColumn: null, packText: null, packKind: null, innerCount: null,
  contentValue: null, contentUnit: null, sku: null, brand: null, category: null, availability: null,
})
const packMode = ref<string>('text')
const perMode = ref<string>('column')
const perFixed = ref<string | null>(null)
const sheet = ref<string | null>(null)
const headerRow = ref<string | number | null>(null)
const mappingAttempted = ref(false)

/** Fills the draft from what the server suggested; the operator confirms or fixes it. */
const loadDraft = (value: PriceImport) => {
  const mapping = value.mapping
  const perRaw = mapping?.pricePer
  draft.title = columnOf(mapping?.title)
  draft.price = columnOf(mapping?.price)
  draft.pricePerColumn = typeof perRaw === 'number' ? String(perRaw) : null
  draft.packText = columnOf(mapping?.packText)
  draft.packKind = columnOf(mapping?.packKind)
  draft.innerCount = columnOf(mapping?.innerCount)
  draft.contentValue = columnOf(mapping?.contentValue)
  draft.contentUnit = columnOf(mapping?.contentUnit)
  draft.sku = columnOf(mapping?.sku)
  draft.brand = columnOf(mapping?.brand)
  draft.category = columnOf(mapping?.category)
  draft.availability = columnOf(mapping?.availability)
  perFixed.value = typeof perRaw === 'object' && perRaw !== null ? perRaw.fixed : null
  perMode.value = perFixed.value ? 'fixed' : 'column'
  packMode.value = mapping && mapping.packText === undefined && (mapping.innerCount !== undefined || mapping.contentValue !== undefined || mapping.packKind !== undefined) ? 'parts' : 'text'
  sheet.value = value.sheet
  headerRow.value = value.headerRow
  mappingAttempted.value = false
}
watch(() => props.priceImport.id + ':' + props.priceImport.version, () => loadDraft(props.priceImport), { immediate: true })

const requiredOptions = computed(() => props.priceImport.columns.map(column => ({
  value: String(column.index),
  label: column.samples[0] ? `${column.header} · ${column.samples[0]}` : column.header,
})))
const optionalOptions = computed(() => [{ value: NONE, label: t('supplierCabinet.importFlow.mapping.notUsed') }, ...requiredOptions.value])
const sheetOptions = computed(() => props.priceImport.sheets.map(name => ({ value: name, label: name })))
const perFixedOptions = computed(() => PRICE_BASES.map(basis => ({ value: basis, label: t(`supplierCabinet.importFlow.mapping.perFixedOption.${basis}`) })))
const packModeOptions = computed(() => (['text', 'parts'] as const).map(mode => ({ value: mode, label: t(`supplierCabinet.importFlow.mapping.packMode.${mode}`) })))
const perModeOptions = computed(() => (['column', 'fixed'] as const).map(mode => ({ value: mode, label: t(`supplierCabinet.importFlow.mapping.perMode.${mode}`) })))

const samplesText = (value: string | null): string => {
  if (value === null || value === NONE) {
    return ''
  }
  const column = props.priceImport.columns.find(item => String(item.index) === value)
  return column?.samples.length ? t('supplierCabinet.importFlow.mapping.samples', { samples: column.samples.join(' · ') }) : t('supplierCabinet.importFlow.mapping.noSamples')
}

const mappingErrors = computed(() => ({
  title: draft.title === null ? t('supplierCabinet.importFlow.mapping.errors.title') : undefined,
  price: draft.price === null ? t('supplierCabinet.importFlow.mapping.errors.price') : undefined,
  // The basis of the price is never guessed: a column or one value for the whole file must be chosen.
  per: (perMode.value === 'column' ? draft.pricePerColumn === null : perFixed.value === null) ? t('supplierCabinet.importFlow.mapping.errors.per') : undefined,
}))
const mappingValid = computed(() => !mappingErrors.value.title && !mappingErrors.value.price && !mappingErrors.value.per)
const shownError = (key: 'title' | 'price' | 'per') => (mappingAttempted.value ? mappingErrors.value[key] : undefined)

const buildMapping = (): ColumnMapping => {
  const mapping: ColumnMapping = { title: Number(draft.title), price: Number(draft.price) }
  mapping.pricePer = perMode.value === 'column' ? Number(draft.pricePerColumn) : { fixed: perFixed.value ?? 'PACK' }
  const optional: Record<'sku' | 'brand' | 'category' | 'availability', number | undefined> = {
    sku: optionalColumn(draft.sku ?? NONE),
    brand: optionalColumn(draft.brand ?? NONE),
    category: optionalColumn(draft.category ?? NONE),
    availability: optionalColumn(draft.availability ?? NONE),
  }
  for (const [key, value] of Object.entries(optional)) {
    if (value !== undefined) {
      (mapping as Record<string, unknown>)[key] = value
    }
  }
  const packFields = packMode.value === 'text'
    ? { packText: optionalColumn(draft.packText ?? NONE) }
    : {
        packKind: optionalColumn(draft.packKind ?? NONE),
        innerCount: optionalColumn(draft.innerCount ?? NONE),
        contentValue: optionalColumn(draft.contentValue ?? NONE),
        contentUnit: optionalColumn(draft.contentUnit ?? NONE),
      }
  for (const [key, value] of Object.entries(packFields)) {
    if (value !== undefined) {
      (mapping as Record<string, unknown>)[key] = value
    }
  }
  return mapping
}

const confirmMapping = async () => {
  mappingAttempted.value = true
  if (!mappingValid.value || busy.value) {
    return
  }
  busy.value = true
  try {
    const row = headerRow.value === null || headerRow.value === '' ? null : Number(headerRow.value)
    const updated = await props.api.putMapping(importId.value, buildMapping(), props.priceImport.version, sheet.value, row)
    emit('update:priceImport', updated)
    await loadRows()
  }
  catch (error) {
    handle(error)
  }
  finally {
    busy.value = false
  }
}

/* ------------------------------------------------------------------ rows */

const ROW_PAGE_SIZE = 25
const ALL = 'all'
const statusFilter = ref<string | null>(ALL)
const issueFilter = ref<string | null>(ALL)
const pageIndex = ref(0)
const rowsPage = shallowRef<Page<ImportRow> | null>(null)
const rowsPending = ref(false)
const rowsError = ref(false)
const selected = ref<string[]>([])

const rows = computed<ImportRow[]>(() => rowsPage.value?.items ?? [])
const statusOptions = computed(() => [
  { value: ALL, label: t('supplierCabinet.importFlow.review.tabs.all') },
  ...(['VALID', 'WARNING', 'ERROR', 'EXCLUDED'] as const).map(value => ({ value, label: t(`supplierCabinet.importFlow.review.tabs.${value}`) })),
])
const ISSUES: RowIssueCode[] = ['PRICE_MISSING', 'PRICE_NOT_NUMBER', 'PRICE_BASIS_AMBIGUOUS', 'PACK_UNPARSED', 'UNIT_UNKNOWN', 'CATEGORY_UNKNOWN', 'DUPLICATE_ROW', 'MATCH_UNCERTAIN', 'VALUE_SUSPICIOUS']
const issueOptions = computed(() => [
  { value: ALL, label: t('admin.imports.review.allIssues') },
  ...ISSUES.map(code => ({ value: code, label: t(`supplierCabinet.importFlow.issue.${code}`) })),
])

let rowsTicket = 0
const loadRows = async (): Promise<void> => {
  if (status.value !== 'READY_FOR_REVIEW' && status.value !== 'PUBLISHED') {
    rowsPage.value = null
    return
  }
  rowsTicket += 1
  const mine = rowsTicket
  rowsPending.value = true
  rowsError.value = false
  try {
    const result = await props.api.rows(importId.value, {
      status: statusFilter.value === ALL || statusFilter.value === null ? undefined : [statusFilter.value as RowStatus],
      issue: issueFilter.value === ALL || issueFilter.value === null ? undefined : issueFilter.value as RowIssueCode,
      page: pageIndex.value,
      size: ROW_PAGE_SIZE,
    })
    if (mine === rowsTicket) {
      rowsPage.value = result
    }
  }
  catch (error) {
    if (mine === rowsTicket) {
      rowsError.value = true
      handle(error)
    }
  }
  finally {
    if (mine === rowsTicket) {
      rowsPending.value = false
    }
  }
}
watch([statusFilter, issueFilter], () => {
  pageIndex.value = 0
  selected.value = []
})
watch([importId, status, statusFilter, issueFilter, pageIndex], () => {
  void loadRows()
}, { immediate: true })

const allChecked = computed<boolean | 'indeterminate'>(() => {
  const count = rows.value.filter(row => selected.value.includes(row.id)).length
  return count === 0 ? false : count === rows.value.length ? true : 'indeterminate'
})
const toggleAll = (value: boolean | 'indeterminate') => {
  selected.value = value === true ? rows.value.map(row => row.id) : []
}
const toggleRow = (id: string, value: boolean | 'indeterminate') => {
  selected.value = value === true ? [...new Set([...selected.value, id])] : selected.value.filter(item => item !== id)
}

const runBulk = async (operation: BulkOperation) => {
  if (selected.value.length === 0 || busy.value) {
    return
  }
  busy.value = true
  try {
    const result = await props.api.bulk(importId.value, selected.value, operation)
    selected.value = []
    toast({ title: t(`supplierCabinet.importFlow.review.bulkDone.${operation}`, { count: result.updated }), tone: 'success' })
    await refreshAll()
  }
  catch (error) {
    handle(error)
  }
  finally {
    busy.value = false
  }
}

/** Row counters live on the import: re-read it after every change of rows. */
const refreshAll = async () => {
  emit('update:priceImport', await props.api.get(importId.value))
  await loadRows()
}

const ROW_TONES: Record<RowStatus, StatusTone> = { VALID: 'success', WARNING: 'warn', ERROR: 'error', EXCLUDED: 'neutral' }

const rowPrice = (row: ImportRow) => row.parsed.price
const rowPack = (row: ImportRow): string | null => (row.parsed.pack ? format.packLabel(row.parsed.pack) : null)
const issueLabel = (code: string) => (te(`supplierCabinet.importFlow.issue.${code}`) ? t(`supplierCabinet.importFlow.issue.${code}`) : code)

/* ------------------------------------------------------------------ row editor */

const editorOpen = ref(false)
const editing = shallowRef<ImportRow | null>(null)

type EditValues = {
  title: string
  brand: string
  categoryId: string
  packKind: string
  innerCount: number | null
  contentValue: string
  contentUnit: string
  onRequest: boolean
  amount: number | null
  basis: string
  productId: string
  acknowledged: boolean
}

const blankEdit = (): EditValues => ({
  title: '', brand: '', categoryId: NONE, packKind: 'CRATE', innerCount: 1, contentValue: '', contentUnit: 'L',
  onRequest: false, amount: null, basis: NONE, productId: NONE, acknowledged: false,
})

const editValuesOf = (row: ImportRow): EditValues => {
  const price = row.parsed.price
  const pack = row.parsed.pack
  return {
    title: row.parsed.title ?? '',
    brand: row.parsed.brand ?? '',
    categoryId: row.parsed.categoryId ?? NONE,
    packKind: pack?.kind ?? 'CRATE',
    innerCount: pack?.innerCount ?? 1,
    contentValue: pack ? String(pack.content.value) : '',
    contentUnit: pack?.content.unit ?? 'L',
    onRequest: price !== null && price.amount === null,
    amount: moneyNumber(price?.amount ?? null),
    // The basis shown is the server's own; the operator is never given a guess.
    basis: price ? price.per : NONE,
    productId: row.match.productId ?? NONE,
    acknowledged: row.acknowledged,
  }
}

const editSchema = z.object({
  title: z.string().trim().min(1, t('supplierCabinet.importFlow.edit.errors.title')),
  brand: z.string(),
  categoryId: z.string(),
  packKind: z.string(),
  innerCount: z.number().int(t('supplierCabinet.importFlow.edit.errors.innerCount')).min(1, t('supplierCabinet.importFlow.edit.errors.innerCount')).nullable(),
  contentValue: z.string(),
  contentUnit: z.string(),
  onRequest: z.boolean(),
  amount: z.number().positive(t('supplierCabinet.importFlow.edit.errors.amount')).refine(hasValidDecimals, t('supplierCabinet.importFlow.edit.errors.amount')).nullable(),
  basis: z.string(),
  productId: z.string(),
  acknowledged: z.boolean(),
}).superRefine((value, ctx) => {
  if (value.contentValue.trim() !== '' && !(Number(value.contentValue.replace(',', '.')) > 0)) {
    ctx.addIssue({ code: 'custom', path: ['contentValue'], message: t('supplierCabinet.importFlow.edit.errors.contentValue') })
  }
  if (!value.onRequest && value.amount === null && editing.value?.parsed.price?.amount) {
    ctx.addIssue({ code: 'custom', path: ['amount'], message: t('supplierCabinet.importFlow.edit.errors.amount') })
  }
  if (!value.onRequest && value.amount !== null && value.basis === NONE) {
    ctx.addIssue({ code: 'custom', path: ['basis'], message: t('supplierCabinet.importFlow.review.row.needsBasis') })
  }
})

/** Form → PATCH body. Only what makes sense is sent: no pack without a content, no price without a decision. */
const toPatch = (value: EditValues): RowPatch => {
  const patch: RowPatch = {
    parsed: { title: value.title.trim(), brand: value.brand.trim() || null, categoryId: value.categoryId === NONE ? null : value.categoryId },
    productId: value.productId === NONE ? null : value.productId,
    acknowledged: value.acknowledged,
  }
  if (value.contentValue.trim() !== '') {
    const pack: OfferPackSpec = {
      kind: value.packKind as OfferPackSpec['kind'],
      innerCount: value.innerCount ?? 1,
      content: { value: value.contentValue.trim().replace(',', '.'), unit: value.contentUnit as OfferPackSpec['content']['unit'] },
      label: null,
    }
    if (isPackValid(pack)) {
      patch.parsed!.pack = pack
    }
  }
  if (value.onRequest) {
    patch.parsed!.price = { amount: null, per: (value.basis === NONE ? 'PACK' : value.basis) as 'PACK' }
  }
  else if (value.amount !== null && value.basis !== NONE) {
    patch.parsed!.price = { amount: kzt(value.amount), per: value.basis as 'PACK' }
  }
  return patch
}

const editForm = useForm({
  defaultValues: blankEdit(),
  validators: { onBlur: editSchema, onSubmit: editSchema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    const row = editing.value
    if (!row) {
      return
    }
    try {
      await props.api.patchRow(importId.value, row.id, toPatch(value), row.version)
      editorOpen.value = false
      toast({ title: t('supplierCabinet.importFlow.edit.saved'), tone: 'success' })
      await refreshAll()
    }
    catch (error) {
      const apiError = toApiError(error)
      handle(apiError, { form: editForm, mapField: field => field.replace(/^parsed\./, '').replace(/^price\.amount.*/, 'amount').replace(/^price\.per.*/, 'basis').replace(/^pack\..*/, 'contentValue') })
      if (apiError.code === 'CONCURRENT_MODIFICATION') {
        editorOpen.value = false
        await loadRows()
      }
    }
  },
})

const onRequestValue = useSelector(editForm.store, state => state.values.onRequest)
const packSignature = useSelector(editForm.store, state => `${state.values.packKind}|${state.values.innerCount}|${state.values.contentValue}|${state.values.contentUnit}`)
const packPreview = computed(() => {
  const [kind, count, value, unit] = packSignature.value.split('|')
  const pack = { kind: kind as OfferPackSpec['kind'], innerCount: Number(count), content: { value: value ?? '', unit: unit as OfferPackSpec['content']['unit'] }, label: null }
  return value && isPackValid(pack) && Number.isFinite(contentNumber(pack)) ? format.packEquation(pack) : t('supplierCabinet.offers.form.packIncomplete')
})

const openEditor = (row: ImportRow) => {
  editing.value = row
  editForm.reset(editValuesOf(row))
  editorOpen.value = true
}

const kindOptions = computed(() => PACK_KINDS.map(kind => ({ value: kind, label: format.kindLabel(kind) })))
const unitOptions = computed(() => MEASURE_UNITS.map(unit => ({ value: unit, label: format.unitLabel(unit) })))
const basisOptions = computed(() => [
  { value: NONE, label: t('supplierCabinet.importFlow.edit.basisPlaceholder') },
  ...PRICE_BASES.map(basis => ({ value: basis, label: format.perLabel(basis) })),
])
const categoryOptions = computed(() => [
  { value: NONE, label: t('supplierCabinet.offers.form.categoryNone') },
  ...categories.categories.value.map(category => ({ value: category.id, label: category.name })),
])
const productOptions = computed(() => {
  const row = editing.value
  if (!row) {
    return []
  }
  const known = new Map<string, string>()
  if (row.match.productId) {
    known.set(row.match.productId, row.match.productName ?? row.match.productId)
  }
  for (const candidate of row.match.candidates) {
    known.set(candidate.productId, candidate.name)
  }
  return [
    { value: NONE, label: t('supplierCabinet.importFlow.edit.matchNone') },
    ...[...known.entries()].map(([value, label]) => ({ value, label })),
  ]
})

/* ------------------------------------------------------------------ publish and cancel */

const publishOpen = ref(false)
const cancelOpen = ref(false)
const attempt = createAttemptKey()

const publish = async () => {
  if (busy.value) {
    return
  }
  busy.value = true
  try {
    // The same key for the same import version: a double click or a retry repeats the request, it does not publish twice.
    const key = attempt.keyFor({ id: importId.value, version: props.priceImport.version })
    const published = await props.api.publish(importId.value, props.priceImport.version, key)
    attempt.done()
    publishOpen.value = false
    emit('update:priceImport', published)
    toast({ title: t('supplierCabinet.importFlow.publish.successTitle'), description: t('supplierCabinet.importFlow.publish.successBody.SUPPLIER_PUBLIC', { count: published.stats.published }), tone: 'success' })
  }
  catch (error) {
    publishOpen.value = false
    handle(error, { messages: { NOTHING_TO_PUBLISH: `${t('supplierCabinet.importFlow.publish.nothingTitle')}. ${t('supplierCabinet.importFlow.publish.nothingBody')}` } })
    if (toApiError(error).code === 'CONCURRENT_MODIFICATION') {
      await refreshAll()
    }
  }
  finally {
    busy.value = false
  }
}

const cancel = async () => {
  if (busy.value) {
    return
  }
  busy.value = true
  try {
    await props.api.cancel(importId.value)
    cancelOpen.value = false
    emit('cancelled')
  }
  catch (error) {
    cancelOpen.value = false
    handle(error)
  }
  finally {
    busy.value = false
  }
}
</script>

<template>
  <section
    class="flex min-w-0 flex-col gap-6"
    :aria-label="priceImport.file.name"
    :aria-busy="busy"
  >
    <OCard>
      <div class="flex min-w-0 flex-wrap items-start justify-between gap-3">
        <div class="min-w-0">
          <h2 class="font-display text-base font-semibold wrap-break-word text-ink">
            {{ priceImport.file.name }}
          </h2>
          <p class="text-xs text-muted">
            {{ $t('supplierCabinet.importFlow.file.sizeKb', { size: Math.max(1, Math.round(priceImport.file.size / 1024)) }) }}
            · {{ formatDate(priceImport.createdAt) }}
          </p>
        </div>
        <OBadge :tone="STATUS_TONES[status]">
          {{ $t(`admin.enums.importStatus.${status}`) }}
        </OBadge>
      </div>
      <ul
        v-if="status !== 'FAILED' && status !== 'UPLOADED' && status !== 'PARSING' && status !== 'NEEDS_MAPPING'"
        class="flex flex-wrap gap-2"
      >
        <li>
          <OBadge tone="neutral">
            {{ $t('admin.imports.stats.total', { count: stats.total }) }}
          </OBadge>
        </li>
        <li>
          <OBadge tone="success">
            {{ $t('admin.imports.stats.valid', { count: stats.valid }) }}
          </OBadge>
        </li>
        <li>
          <OBadge tone="warn">
            {{ $t('admin.imports.stats.warnings', { count: stats.warnings }) }}
          </OBadge>
        </li>
        <li>
          <OBadge tone="error">
            {{ $t('admin.imports.stats.errors', { count: stats.errors }) }}
          </OBadge>
        </li>
        <li v-if="stats.excluded > 0">
          <OBadge tone="neutral">
            {{ $t('admin.imports.stats.excluded', { count: stats.excluded }) }}
          </OBadge>
        </li>
        <li v-if="status === 'PUBLISHED'">
          <OBadge tone="success">
            {{ $t('admin.imports.stats.published', { count: stats.published }) }}
          </OBadge>
        </li>
      </ul>
      <OAlert
        v-if="status === 'FAILED'"
        tone="error"
        :title="$t('supplierCabinet.importFlow.file.failed')"
      >
        {{ priceImport.failure?.message ?? $t('supplierCabinet.importFlow.mapping.noColumnsHint') }}
        <span
          v-if="priceImport.failure?.code"
          class="block text-xs"
        >{{ priceImport.failure.code }}</span>
      </OAlert>
      <OAlert
        v-else-if="status === 'PUBLISHED'"
        tone="success"
        :title="$t('supplierCabinet.importFlow.publish.successTitle')"
      >
        {{ $t('supplierCabinet.importFlow.publish.successBody.SUPPLIER_PUBLIC', { count: stats.published }) }}
        {{ $t('supplierCabinet.importFlow.publish.savedCalcNote') }}
      </OAlert>
      <template
        v-if="canCancel"
        #footer
      >
        <OButton
          variant="ghost"
          size="sm"
          icon-left="x"
          @click="cancelOpen = true"
        >
          {{ $t('supplierCabinet.importFlow.nav.cancel') }}
        </OButton>
      </template>
    </OCard>

    <!-- колонки -->
    <OCard
      v-if="canEditMapping"
      as="section"
    >
      <h3 class="font-display text-base font-semibold text-ink">
        {{ $t('supplierCabinet.importFlow.mapping.title') }}
      </h3>
      <p class="text-sm text-muted">
        {{ priceImport.mapping ? $t('supplierCabinet.importFlow.mapping.suggested') : $t('supplierCabinet.importFlow.mapping.intro') }}
      </p>
      <OAlert
        v-if="priceImport.columns.length === 0"
        tone="error"
        :title="$t('supplierCabinet.importFlow.mapping.noColumns')"
      >
        {{ $t('supplierCabinet.importFlow.mapping.noColumnsHint') }}
      </OAlert>
      <form
        v-else
        class="flex flex-col gap-4"
        novalidate
        @submit.prevent="confirmMapping"
      >
        <div
          v-if="priceImport.sheets.length > 1 || headerRow !== null"
          class="grid grid-cols-1 gap-3 @3xl:grid-cols-2"
        >
          <OSelect
            v-if="priceImport.sheets.length > 1"
            v-model="sheet"
            :options="sheetOptions"
            :label="$t('supplierCabinet.importFlow.file.sheet')"
          />
          <OInput
            v-model="headerRow"
            type="number"
            inputmode="numeric"
            :label="$t('supplierCabinet.importFlow.file.headerRow')"
            :hint="$t('supplierCabinet.importFlow.file.headerRowHint')"
          />
        </div>

        <div class="grid grid-cols-1 gap-4 @3xl:grid-cols-2">
          <OSelect
            v-model="draft.title"
            :options="requiredOptions"
            :label="$t('supplierCabinet.importFlow.mapping.fields.title')"
            :placeholder="$t('supplierCabinet.importFlow.edit.basisPlaceholder')"
            :hint="samplesText(draft.title)"
            :error="shownError('title')"
            required
          />
          <OSelect
            v-model="draft.price"
            :options="requiredOptions"
            :label="$t('supplierCabinet.importFlow.mapping.fields.price')"
            :placeholder="$t('supplierCabinet.importFlow.edit.basisPlaceholder')"
            :hint="samplesText(draft.price) || $t('supplierCabinet.importFlow.mapping.priceHint')"
            :error="shownError('price')"
            required
          />
        </div>

        <fieldset class="flex min-w-0 flex-col gap-3 rounded-field border border-line p-3">
          <legend class="px-1 text-xs font-semibold text-ink">
            {{ $t('supplierCabinet.importFlow.mapping.fields.per') }}
          </legend>
          <OSegmented
            v-model="perMode"
            :options="perModeOptions"
            :label="$t('supplierCabinet.importFlow.mapping.fields.per')"
          />
          <OSelect
            v-if="perMode === 'column'"
            v-model="draft.pricePerColumn"
            :options="requiredOptions"
            :label="$t('supplierCabinet.importFlow.mapping.perColumnLabel')"
            :placeholder="$t('supplierCabinet.importFlow.edit.basisPlaceholder')"
            :hint="samplesText(draft.pricePerColumn) || $t('supplierCabinet.importFlow.mapping.perHint')"
            :error="shownError('per')"
          />
          <OSelect
            v-else
            v-model="perFixed"
            :options="perFixedOptions"
            :label="$t('supplierCabinet.importFlow.mapping.perFixedLabel')"
            :placeholder="$t('supplierCabinet.importFlow.edit.basisPlaceholder')"
            :hint="$t('supplierCabinet.importFlow.mapping.perFixedHint')"
            :error="shownError('per')"
          />
        </fieldset>

        <fieldset class="flex min-w-0 flex-col gap-3 rounded-field border border-line p-3">
          <legend class="px-1 text-xs font-semibold text-ink">
            {{ $t('supplierCabinet.importFlow.mapping.packTitle') }}
          </legend>
          <p class="text-xs text-muted">
            {{ $t('supplierCabinet.importFlow.mapping.packHint') }}
          </p>
          <OSegmented
            v-model="packMode"
            :options="packModeOptions"
            :label="$t('supplierCabinet.importFlow.mapping.packTitle')"
          />
          <OSelect
            v-if="packMode === 'text'"
            v-model="draft.packText"
            :options="optionalOptions"
            :label="$t('supplierCabinet.importFlow.mapping.fields.packText')"
            :hint="samplesText(draft.packText)"
          />
          <div
            v-else
            class="grid grid-cols-1 gap-3 @3xl:grid-cols-2"
          >
            <OSelect
              v-model="draft.packKind"
              :options="optionalOptions"
              :label="$t('supplierCabinet.importFlow.mapping.fields.packKind')"
              :hint="samplesText(draft.packKind)"
            />
            <OSelect
              v-model="draft.innerCount"
              :options="optionalOptions"
              :label="$t('supplierCabinet.importFlow.mapping.fields.innerCount')"
              :hint="samplesText(draft.innerCount)"
            />
            <OSelect
              v-model="draft.contentValue"
              :options="optionalOptions"
              :label="$t('supplierCabinet.importFlow.mapping.fields.contentValue')"
              :hint="samplesText(draft.contentValue)"
            />
            <OSelect
              v-model="draft.contentUnit"
              :options="optionalOptions"
              :label="$t('supplierCabinet.importFlow.mapping.fields.contentUnit')"
              :hint="samplesText(draft.contentUnit)"
            />
          </div>
        </fieldset>

        <fieldset class="flex min-w-0 flex-col gap-3 rounded-field border border-line p-3">
          <legend class="px-1 text-xs font-semibold text-ink">
            {{ $t('supplierCabinet.importFlow.mapping.optionalTitle') }}
          </legend>
          <div class="grid grid-cols-1 gap-3 @3xl:grid-cols-2">
            <OSelect
              v-model="draft.sku"
              :options="optionalOptions"
              :label="$t('supplierCabinet.importFlow.mapping.fields.sku')"
            />
            <OSelect
              v-model="draft.brand"
              :options="optionalOptions"
              :label="$t('supplierCabinet.importFlow.mapping.fields.brand')"
            />
            <OSelect
              v-model="draft.category"
              :options="optionalOptions"
              :label="$t('supplierCabinet.importFlow.mapping.fields.category')"
            />
            <OSelect
              v-model="draft.availability"
              :options="optionalOptions"
              :label="$t('supplierCabinet.importFlow.mapping.fields.availability')"
            />
          </div>
        </fieldset>

        <p
          v-if="mappingAttempted && !mappingValid"
          class="text-sm text-error"
          role="alert"
        >
          {{ $t('supplierCabinet.importFlow.mapping.fixErrors') }}
        </p>
        <div>
          <OButton
            type="submit"
            icon-left="check"
            :loading="busy"
          >
            {{ $t('supplierCabinet.importFlow.nav.confirmMapping') }}
          </OButton>
        </div>
      </form>
    </OCard>

    <!-- строки -->
    <section
      v-if="status === 'READY_FOR_REVIEW' || status === 'PUBLISHED'"
      class="flex min-w-0 flex-col gap-4"
      aria-labelledby="import-rows"
    >
      <h3
        id="import-rows"
        class="font-display text-base font-semibold text-ink"
      >
        {{ $t('supplierCabinet.importFlow.review.title') }}
      </h3>
      <OCard>
        <h4 class="text-sm font-semibold text-ink">
          {{ $t('supplierCabinet.importFlow.review.rulesTitle') }}
        </h4>
        <ul class="flex list-disc flex-col gap-1 pl-4 text-sm text-muted">
          <li>{{ $t('supplierCabinet.importFlow.review.rules.price') }}</li>
          <li>{{ $t('supplierCabinet.importFlow.review.rules.basis') }}</li>
          <li>{{ $t('supplierCabinet.importFlow.review.rules.error') }}</li>
          <li>{{ $t('supplierCabinet.importFlow.review.rules.match') }}</li>
        </ul>
      </OCard>

      <div class="grid grid-cols-1 gap-3 @3xl:grid-cols-2">
        <OSelect
          v-model="statusFilter"
          :options="statusOptions"
          :label="$t('supplierCabinet.importFlow.review.tabsLabel')"
        />
        <OSelect
          v-model="issueFilter"
          :options="issueOptions"
          :label="$t('admin.imports.review.issueFilter')"
        />
      </div>

      <div
        v-if="canEditRows && rows.length > 0"
        class="flex flex-wrap items-center gap-x-4 gap-y-2"
      >
        <OCheckbox
          :model-value="allChecked"
          :label="$t('supplierCabinet.importFlow.review.selectAll', { count: rows.length })"
          @update:model-value="toggleAll"
        />
        <template v-if="selected.length > 0">
          <span
            class="text-sm text-muted"
            role="status"
          >{{ $t('supplierCabinet.importFlow.review.selected', { count: selected.length }) }}</span>
          <OButton
            size="sm"
            variant="secondary"
            :loading="busy"
            @click="runBulk('ACKNOWLEDGE')"
          >
            {{ $t('supplierCabinet.importFlow.review.bulk.ACKNOWLEDGE') }}
          </OButton>
          <OButton
            size="sm"
            variant="secondary"
            :loading="busy"
            @click="runBulk('EXCLUDE')"
          >
            {{ $t('supplierCabinet.importFlow.review.bulk.EXCLUDE') }}
          </OButton>
          <OButton
            size="sm"
            variant="secondary"
            :loading="busy"
            @click="runBulk('INCLUDE')"
          >
            {{ $t('supplierCabinet.importFlow.review.bulk.INCLUDE') }}
          </OButton>
        </template>
      </div>

      <div
        v-if="rowsPending && rowsPage === null"
        class="flex flex-col gap-3"
        aria-busy="true"
      >
        <OSkeleton
          v-for="index in 3"
          :key="index"
          shape="block"
          height="6rem"
        />
        <p
          class="sr-only"
          role="status"
        >
          {{ $t('common.loading') }}
        </p>
      </div>
      <OAlert
        v-else-if="rowsError"
        tone="error"
        :title="$t('supplierCabinet.common.errorTitle')"
      >
        {{ $t('supplierCabinet.common.errorBody') }}
        <template #actions>
          <OButton
            variant="secondary"
            size="sm"
            icon-left="refresh"
            @click="loadRows()"
          >
            {{ $t('supplierCabinet.common.retry') }}
          </OButton>
        </template>
      </OAlert>
      <OEmptyState
        v-else-if="rows.length === 0"
        kind="nothing-found"
        :title="$t(`supplierCabinet.importFlow.review.empty.${statusFilter === ALL || statusFilter === null ? 'all' : statusFilter}`)"
        :description="$t('supplierCabinet.importFlow.review.emptyHint')"
      />
      <ul
        v-else
        class="grid grid-cols-1 gap-3 @4xl:grid-cols-2"
      >
        <li
          v-for="row in rows"
          :key="row.id"
          class="min-w-0"
        >
          <OCard as="article">
            <div class="flex min-w-0 items-start justify-between gap-3">
              <OCheckbox
                v-if="canEditRows"
                :model-value="selected.includes(row.id)"
                :label="row.parsed.title ?? $t('supplierCabinet.importFlow.review.row.untitled', { n: row.rowNumber })"
                :description="$t('supplierCabinet.importFlow.review.row.line', { n: row.rowNumber })"
                @update:model-value="toggleRow(row.id, $event)"
              />
              <div
                v-else
                class="min-w-0"
              >
                <h4 class="text-sm font-semibold wrap-break-word text-ink">
                  {{ row.parsed.title ?? $t('supplierCabinet.importFlow.review.row.untitled', { n: row.rowNumber }) }}
                </h4>
                <p class="text-xs text-muted">
                  {{ $t('supplierCabinet.importFlow.review.row.line', { n: row.rowNumber }) }}
                </p>
              </div>
              <OBadge
                :tone="ROW_TONES[row.status]"
                size="sm"
                class="shrink-0"
              >
                {{ $t(`supplierCabinet.importFlow.review.status.${row.status}`) }}
              </OBadge>
            </div>
            <dl class="grid grid-cols-[auto_minmax(0,1fr)] gap-x-4 gap-y-1.5 text-sm">
              <dt class="text-muted">
                {{ $t('supplierCabinet.importFlow.review.cols.pack') }}
              </dt>
              <dd class="text-right wrap-break-word text-ink">
                {{ rowPack(row) ?? $t('supplierCabinet.importFlow.review.row.packMissing') }}
              </dd>
              <dt class="text-muted">
                {{ $t('supplierCabinet.importFlow.review.cols.price') }}
              </dt>
              <dd class="flex flex-col items-end gap-1">
                <OPrice
                  v-if="rowPrice(row)"
                  :value="rowPrice(row)?.amount ?? null"
                  :basis="priceBasisProp(rowPrice(row)?.per ?? null)"
                  size="sm"
                  :unknown-label="$t('supplierCabinet.importFlow.review.row.priceOnRequest')"
                />
                <span
                  v-else
                  class="text-sm text-muted"
                >{{ $t('supplierCabinet.importFlow.review.row.priceMissing') }}</span>
              </dd>
            </dl>
            <ul
              v-if="row.issues.length > 0"
              class="flex flex-col gap-0.5 text-xs"
              :class="row.status === 'ERROR' ? 'text-error' : 'text-warn'"
            >
              <li
                v-for="issue in row.issues"
                :key="`${issue.code}-${issue.field}`"
                class="wrap-break-word"
              >
                {{ issueLabel(issue.code) }}
              </li>
            </ul>
            <div class="flex flex-wrap items-center gap-1.5">
              <OBadge
                tone="neutral"
                size="sm"
              >
                {{ $t(`supplierCabinet.importFlow.review.row.action.${row.action}`) }}
              </OBadge>
              <OBadge
                v-if="row.acknowledged"
                tone="info"
                size="sm"
                icon="check"
              >
                {{ $t('supplierCabinet.importFlow.review.row.acknowledged') }}
              </OBadge>
              <span
                v-if="!row.match.productId"
                class="text-xs text-muted"
              >{{ $t('supplierCabinet.importFlow.review.row.matchNone') }}</span>
            </div>
            <template
              v-if="canEditRows"
              #footer
            >
              <OButton
                variant="secondary"
                size="sm"
                icon-left="settings"
                :aria-label="$t('supplierCabinet.importFlow.review.row.editFor', { title: row.parsed.title ?? row.rowNumber })"
                @click="openEditor(row)"
              >
                {{ $t('supplierCabinet.importFlow.review.row.edit') }}
              </OButton>
            </template>
          </OCard>
        </li>
      </ul>
      <OPagination
        v-if="rowsPage && rowsPage.totalElements > ROW_PAGE_SIZE"
        :page="pageIndex"
        :size="ROW_PAGE_SIZE"
        :total-elements="rowsPage.totalElements"
        @update:page="pageIndex = $event"
      />
    </section>

    <!-- публикация -->
    <OCard
      v-if="status === 'READY_FOR_REVIEW'"
      as="section"
    >
      <h3 class="font-display text-base font-semibold text-ink">
        {{ $t('supplierCabinet.importFlow.publish.title') }}
      </h3>
      <p class="text-sm text-muted">
        {{ $t('admin.imports.review.publishIntro') }}
      </p>
      <p class="text-xs text-muted">
        {{ $t('supplierCabinet.importFlow.publish.savedCalcNote') }}
      </p>
      <div>
        <OButton
          icon-left="eye"
          :loading="busy"
          @click="publishOpen = true"
        >
          {{ $t('supplierCabinet.importFlow.publish.confirmAction') }}
        </OButton>
      </div>
    </OCard>

    <!-- редактор строки -->
    <OSheet
      v-model:open="editorOpen"
      :title="$t('supplierCabinet.importFlow.edit.title')"
      :description="$t('supplierCabinet.importFlow.edit.description')"
    >
      <div
        v-if="editing && Object.keys(editing.raw).length > 0"
        class="rounded-field bg-canvas p-3 text-xs text-muted"
      >
        <p class="mb-1 font-semibold text-ink">
          {{ $t('admin.imports.review.rawTitle') }}
        </p>
        <dl class="grid grid-cols-[auto_minmax(0,1fr)] gap-x-3 gap-y-0.5">
          <template
            v-for="(value, key) in editing.raw"
            :key="key"
          >
            <dt class="wrap-break-word">
              {{ key }}
            </dt>
            <dd class="wrap-break-word text-ink">
              {{ value === '' ? '—' : value }}
            </dd>
          </template>
        </dl>
      </div>
      <OForm
        id="import-row-form"
        :form="editForm"
      >
        <OFormInput
          name="title"
          :label="$t('supplierCabinet.importFlow.edit.fields.title')"
          required
        />
        <OFormInput
          name="brand"
          :label="$t('supplierCabinet.importFlow.edit.fields.brand')"
        />
        <OFormSelect
          name="categoryId"
          :label="$t('supplierCabinet.offers.form.category')"
          :options="categoryOptions"
        />
        <fieldset class="flex min-w-0 flex-col gap-3 rounded-field border border-line p-3">
          <legend class="px-1 text-xs font-semibold text-ink">
            {{ $t('supplierCabinet.importFlow.edit.packLegend') }}
          </legend>
          <OFormSelect
            name="packKind"
            :label="$t('supplierCabinet.importFlow.edit.fields.packKind')"
            :options="kindOptions"
          />
          <div class="grid grid-cols-2 gap-3">
            <OFormInput
              name="innerCount"
              type="number"
              inputmode="numeric"
              :min="1"
              :label="$t('supplierCabinet.importFlow.edit.fields.innerCount')"
            />
            <OFormInput
              name="contentValue"
              inputmode="decimal"
              :label="$t('supplierCabinet.importFlow.edit.fields.contentValue')"
            />
          </div>
          <OFormSelect
            name="contentUnit"
            :label="$t('supplierCabinet.importFlow.edit.fields.contentUnit')"
            :options="unitOptions"
          />
          <p
            class="rounded-field bg-mint px-3 py-2 text-sm font-semibold text-action"
            aria-live="polite"
          >
            {{ packPreview }}
          </p>
        </fieldset>
        <fieldset class="flex min-w-0 flex-col gap-3 rounded-field border border-line p-3">
          <legend class="px-1 text-xs font-semibold text-ink">
            {{ $t('supplierCabinet.importFlow.edit.priceLegend') }}
          </legend>
          <OFormSwitch
            name="onRequest"
            :label="$t('supplierCabinet.importFlow.edit.fields.onRequest')"
            :hint="$t('supplierCabinet.importFlow.edit.onRequestHint')"
          />
          <OFormInput
            v-if="!onRequestValue"
            name="amount"
            type="number"
            inputmode="decimal"
            suffix="₸"
            :min="0"
            :label="$t('supplierCabinet.importFlow.edit.fields.amount')"
          />
          <OFormSelect
            name="basis"
            :label="$t('supplierCabinet.importFlow.edit.fields.basis')"
            :hint="$t('supplierCabinet.importFlow.edit.basisHint')"
            :options="basisOptions"
          />
        </fieldset>
        <OFormSelect
          v-if="productOptions.length > 1"
          name="productId"
          :label="$t('supplierCabinet.importFlow.edit.fields.productId')"
          :hint="$t('supplierCabinet.importFlow.edit.matchHint')"
          :options="productOptions"
        />
        <OFormSwitch
          name="acknowledged"
          :label="$t('supplierCabinet.importFlow.edit.fields.acknowledged')"
          :hint="$t('supplierCabinet.importFlow.edit.acknowledgeHint')"
        />
      </OForm>
      <template #footer>
        <OButton
          variant="secondary"
          @click="editorOpen = false"
        >
          {{ $t('supplierCabinet.common.cancel') }}
        </OButton>
        <OButton
          type="submit"
          form="import-row-form"
        >
          {{ $t('supplierCabinet.importFlow.edit.save') }}
        </OButton>
      </template>
    </OSheet>

    <ODialog
      v-model:open="publishOpen"
      :title="$t('admin.imports.review.confirmTitle')"
      :description="$t('supplierCabinet.importFlow.publish.confirmBody.SUPPLIER_PUBLIC')"
    >
      <template #footer>
        <OButton
          variant="secondary"
          @click="publishOpen = false"
        >
          {{ $t('supplierCabinet.common.cancel') }}
        </OButton>
        <OButton
          :loading="busy"
          icon-left="eye"
          @click="publish"
        >
          {{ $t('supplierCabinet.importFlow.publish.confirmAction') }}
        </OButton>
      </template>
    </ODialog>

    <ODialog
      v-model:open="cancelOpen"
      :title="$t('supplierCabinet.importFlow.cancel.title')"
      :description="$t('supplierCabinet.importFlow.cancel.body')"
    >
      <template #footer>
        <OButton
          variant="secondary"
          @click="cancelOpen = false"
        >
          {{ $t('supplierCabinet.importFlow.nav.keep') }}
        </OButton>
        <OButton
          variant="danger"
          :loading="busy"
          @click="cancel"
        >
          {{ $t('supplierCabinet.importFlow.cancel.confirm') }}
        </OButton>
      </template>
    </ODialog>
  </section>
</template>
