<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import {
  applyRowPatch,
  bulkPatch,
  hasAmbiguousBasis,
  isPublishable,
  summarizeRows,
  type BulkOperation,
  type ColumnMapping,
  type ImportRow,
  type ImportRowStatus,
  type ImportStatus,
  type ImportTarget,
  type MappingUpdate,
  type PriceImport,
  type RowPatch,
} from '~/mocks/imports'
import {
  MEASURE_UNITS,
  PACK_KINDS,
  PRICE_BASES,
  kzt,
  priceBasisProp,
  useSupplierFormat,
  type MeasureUnit,
  type OfferPack,
  type PackKind,
  type PriceBasis,
} from '~/mocks/supplier'
import { formatDate } from '~/utils/format'
import type { IconName } from '~/utils/icons'
import type { StatusTone } from '~/utils/status'

/**
 * Price-list import, step by step (S-02, F-SUP-06): Файл → Колонки → Проверка строк → Публикация.
 * One flow for the supplier's public price list (`SUPPLIER_PUBLIC`) and the cafe's private one
 * (`CAFE_PRIVATE`); only the wording about who sees the result differs.
 *
 * Rules the screen keeps visible: a missing price never becomes 0; a pack price never becomes a unit
 * price (a row with an unclear price basis is not published at all); ERROR and EXCLUDED rows are
 * never published; an uncertain match goes to review. Nothing is published without the user's
 * confirmation. The component keeps a working copy of the rows and applies edits itself
 * (`applyRowPatch` imitates the server), and also emits every change so the parent can persist it.
 */
const props = defineProps<{
  target: ImportTarget
  priceImport: PriceImport
  rows: ImportRow[]
  /** Where «Перейти к предложениям» leads after publication. */
  resultTo?: string
}>()

const emit = defineEmits<{
  'update:mapping': [update: MappingUpdate]
  'update:row': [change: { rowId: string, patch: RowPatch }]
  'publish': [rowIds: string[]]
  'cancel': []
}>()

type StepId = 'file' | 'mapping' | 'review' | 'publish'

const { t } = useI18n()
const { toast } = useToast()
const format = useSupplierFormat()

/* ------------------------------------------------------------------ steps */

const STEP_BY_STATUS: Record<ImportStatus, StepId> = {
  UPLOADED: 'file',
  PARSING: 'file',
  NEEDS_MAPPING: 'mapping',
  READY_FOR_REVIEW: 'review',
  PUBLISHING: 'publish',
  PUBLISHED: 'publish',
  FAILED: 'file',
  CANCELLED: 'file',
}

const step = ref<StepId>(STEP_BY_STATUS[props.priceImport.status])
const steps = computed(() => (['file', 'mapping', 'review', 'publish'] as const).map(id => ({
  id,
  label: t(`supplierCabinet.importFlow.steps.${id}`),
  description: t(`supplierCabinet.importFlow.stepHints.${id}`),
})))
const stepOrder: StepId[] = ['file', 'mapping', 'review', 'publish']
const goBack = () => {
  const index = stepOrder.indexOf(step.value)
  if (index > 0) {
    step.value = stepOrder[index - 1]!
  }
}

/* ------------------------------------------------------------------ rows (working copy) */

const rows = ref<ImportRow[]>([...props.rows])
watch(() => props.rows, (next) => {
  rows.value = [...next]
})
const summary = computed(() => summarizeRows(rows.value))

const commitPatch = (rowId: string, patch: RowPatch) => {
  rows.value = rows.value.map(row => (row.id === rowId ? applyRowPatch(row, patch) : row))
  emit('update:row', { rowId, patch })
}

/* ------------------------------------------------------------------ step 1: file */

const isPublished = ref(props.priceImport.status === 'PUBLISHED')
const sheet = ref<string | null>(props.priceImport.sheet)
const headerRow = ref<number | null>(props.priceImport.headerRow)
const sheetOptions = computed(() => props.priceImport.sheets.map(name => ({ value: name, label: name })))
const sizeText = computed(() => t('supplierCabinet.importFlow.file.sizeKb', { size: Math.max(1, Math.round(props.priceImport.file.size / 1024)) }))

const fileColumns = computed(() => [
  { key: 'header', label: t('supplierCabinet.importFlow.file.columnHeader') },
  { key: 'samples', label: t('supplierCabinet.importFlow.file.columnSamples') },
])

/* ------------------------------------------------------------------ step 2: mapping */

const NONE = 'none'
type FieldKey = 'title' | 'price' | 'pricePerColumn' | 'packText' | 'packKind' | 'innerCount' | 'contentValue' | 'contentUnit' | 'sku' | 'brand' | 'category' | 'availability'
type Draft = Record<FieldKey, string | null>

const columnOf = (value: number | undefined): string | null => (value === undefined ? null : String(value))

const initialDraft = (): { draft: Draft, packMode: 'text' | 'parts', perMode: 'column' | 'fixed', perFixed: string | null } => {
  const mapping = props.priceImport.mapping
  const perRaw = mapping?.pricePer
  const perFixed = typeof perRaw === 'object' ? perRaw.fixed : null
  const hasParts = mapping !== null && mapping.packText === undefined
    && (mapping.innerCount !== undefined || mapping.contentValue !== undefined || mapping.packKind !== undefined)
  return {
    draft: {
      title: columnOf(mapping?.title),
      price: columnOf(mapping?.price),
      pricePerColumn: typeof perRaw === 'number' ? String(perRaw) : null,
      packText: columnOf(mapping?.packText),
      packKind: columnOf(mapping?.packKind),
      innerCount: columnOf(mapping?.innerCount),
      contentValue: columnOf(mapping?.contentValue),
      contentUnit: columnOf(mapping?.contentUnit),
      sku: columnOf(mapping?.sku),
      brand: columnOf(mapping?.brand),
      category: columnOf(mapping?.category),
      availability: columnOf(mapping?.availability),
    },
    packMode: hasParts ? 'parts' : 'text',
    perMode: perFixed ? 'fixed' : 'column',
    perFixed,
  }
}

const initial = initialDraft()
const draft = reactive<Draft>(initial.draft)
// Plain strings: <OSegmented> v-model is a string.
const packMode = ref<string>(initial.packMode)
const perMode = ref<string>(initial.perMode)
const perFixed = ref<string | null>(initial.perFixed)
const mappingAttempted = ref(false)

const requiredOptions = computed(() => props.priceImport.columns.map(column => ({
  value: String(column.index),
  label: column.samples[0] ? `${column.header} · ${column.samples[0]}` : column.header,
})))
const optionalOptions = computed(() => [{ value: NONE, label: t('supplierCabinet.importFlow.mapping.notUsed') }, ...requiredOptions.value])

const samplesText = (value: string | null): string => {
  if (value === null || value === NONE) {
    return ''
  }
  const column = props.priceImport.columns.find(item => String(item.index) === value)
  return column?.samples.length ? t('supplierCabinet.importFlow.mapping.samples', { samples: column.samples.join(' · ') }) : t('supplierCabinet.importFlow.mapping.noSamples')
}

const setField = (key: FieldKey, value: string | null) => {
  draft[key] = value
}

const perFixedOptions = computed(() => PRICE_BASES.map(basis => ({ value: basis, label: t(`supplierCabinet.importFlow.mapping.perFixedOption.${basis}`) })))
const packModeOptions = computed(() => (['text', 'parts'] as const).map(mode => ({ value: mode, label: t(`supplierCabinet.importFlow.mapping.packMode.${mode}`) })))
const perModeOptions = computed(() => (['column', 'fixed'] as const).map(mode => ({ value: mode, label: t(`supplierCabinet.importFlow.mapping.perMode.${mode}`) })))

const mappingErrors = computed(() => ({
  title: draft.title === null ? t('supplierCabinet.importFlow.mapping.errors.title') : undefined,
  price: draft.price === null ? t('supplierCabinet.importFlow.mapping.errors.price') : undefined,
  per: (perMode.value === 'column' ? draft.pricePerColumn === null : perFixed.value === null) ? t('supplierCabinet.importFlow.mapping.errors.per') : undefined,
}))
const mappingValid = computed(() => !mappingErrors.value.title && !mappingErrors.value.price && !mappingErrors.value.per)
const shownError = (key: 'title' | 'price' | 'per') => (mappingAttempted.value ? mappingErrors.value[key] : undefined)

const optionalRef = (value: string | null): number | undefined => (value === null || value === NONE ? undefined : Number(value))

const buildMapping = (): ColumnMapping => {
  const mapping: ColumnMapping = { title: Number(draft.title), price: Number(draft.price) }
  mapping.pricePer = perMode.value === 'column'
    ? Number(draft.pricePerColumn)
    : { fixed: (perFixed.value ?? 'PACK') as 'PACK' | 'L' | 'KG' | 'PCS' }
  const optional = { sku: optionalRef(draft.sku), brand: optionalRef(draft.brand), category: optionalRef(draft.category), availability: optionalRef(draft.availability) }
  Object.assign(mapping, Object.fromEntries(Object.entries(optional).filter(([, value]) => value !== undefined)))
  if (packMode.value === 'text') {
    const packText = optionalRef(draft.packText)
    if (packText !== undefined) {
      mapping.packText = packText
    }
  }
  else {
    const parts = { packKind: optionalRef(draft.packKind), innerCount: optionalRef(draft.innerCount), contentValue: optionalRef(draft.contentValue), contentUnit: optionalRef(draft.contentUnit) }
    Object.assign(mapping, Object.fromEntries(Object.entries(parts).filter(([, value]) => value !== undefined)))
  }
  return mapping
}

const confirmMapping = () => {
  mappingAttempted.value = true
  if (!mappingValid.value) {
    return
  }
  emit('update:mapping', { sheet: sheet.value, headerRow: headerRow.value, mapping: buildMapping() })
  step.value = 'review'
}

/* ------------------------------------------------------------------ step 3: review */

// A plain string: <OTabs> v-model is a string («all» or a row status).
const statusTab = ref<string>('all')
const selected = ref<string[]>([])

const tabItems = computed(() => [
  { value: 'all', label: t('supplierCabinet.importFlow.review.tabs.all'), count: summary.value.total },
  { value: 'VALID', label: t('supplierCabinet.importFlow.review.tabs.VALID'), count: summary.value.valid },
  { value: 'WARNING', label: t('supplierCabinet.importFlow.review.tabs.WARNING'), count: summary.value.warnings },
  { value: 'ERROR', label: t('supplierCabinet.importFlow.review.tabs.ERROR'), count: summary.value.errors },
  { value: 'EXCLUDED', label: t('supplierCabinet.importFlow.review.tabs.EXCLUDED'), count: summary.value.excluded },
])
const visibleRows = computed(() => (statusTab.value === 'all' ? rows.value : rows.value.filter(row => row.status === statusTab.value)))
watch(statusTab, () => {
  selected.value = []
})

const allChecked = computed<boolean | 'indeterminate'>(() => {
  const ids = visibleRows.value.map(row => row.id)
  const count = ids.filter(id => selected.value.includes(id)).length
  return count === 0 ? false : count === ids.length ? true : 'indeterminate'
})
const toggleAll = (value: boolean | 'indeterminate') => {
  selected.value = value === true ? visibleRows.value.map(row => row.id) : []
}
const toggleRow = (id: string, value: boolean | 'indeterminate') => {
  selected.value = value === true ? [...new Set([...selected.value, id])] : selected.value.filter(item => item !== id)
}

const selectedRows = computed(() => rows.value.filter(row => selected.value.includes(row.id)))
const can = (operation: BulkOperation) => selectedRows.value.some(row => bulkPatch(row, operation) !== null)

const runBulk = (operation: BulkOperation) => {
  let changed = 0
  for (const row of selectedRows.value) {
    const patch = bulkPatch(row, operation)
    if (patch) {
      commitPatch(row.id, patch)
      changed += 1
    }
  }
  selected.value = []
  toast({ title: t(`supplierCabinet.importFlow.review.bulkDone.${operation}`, { count: changed }), tone: 'success' })
}

const rowTitle = (row: ImportRow) => row.parsed.title ?? t('supplierCabinet.importFlow.review.row.untitled', { n: row.rowNumber })

/** What the file said, next to what we understood from it: title, pack and price as written. */
const rawValue = (row: ImportRow, column: number | { fixed: string } | undefined): string => {
  if (typeof column !== 'number') {
    return ''
  }
  const header = props.priceImport.columns.find(item => item.index === column)?.header
  return header ? (row.raw[header] ?? '') : ''
}
const rawLine = (row: ImportRow): string => {
  const mapping = props.priceImport.mapping
  return mapping ? [rawValue(row, mapping.title), rawValue(row, mapping.packText), rawValue(row, mapping.price)].filter(Boolean).join(' · ') : ''
}

const statusMeta: Record<ImportRowStatus, { tone: StatusTone, icon: IconName }> = {
  VALID: { tone: 'success', icon: 'check' },
  WARNING: { tone: 'warn', icon: 'question' },
  ERROR: { tone: 'error', icon: 'x' },
  EXCLUDED: { tone: 'neutral', icon: 'minus' },
}

const matchValue = (row: ImportRow) => row.match.status.toLowerCase()

/* row editor */

const editingId = ref<string | null>(null)
const editOpen = ref(false)
const editingRow = computed(() => rows.value.find(row => row.id === editingId.value) ?? null)

const CONTENT_UNITS = MEASURE_UNITS
const editSchema = z.object({
  title: z.string().trim().min(1, t('supplierCabinet.importFlow.edit.errors.title')),
  brand: z.string(),
  packKind: z.string(),
  innerCount: z.number({ error: t('supplierCabinet.importFlow.edit.errors.innerCount') }).int(t('supplierCabinet.importFlow.edit.errors.innerCount')).min(1, t('supplierCabinet.importFlow.edit.errors.innerCount')).nullable()
    .refine(value => value !== null, t('supplierCabinet.importFlow.edit.errors.innerCount')),
  contentValue: z.string().refine(value => Number(value.replace(',', '.')) > 0, t('supplierCabinet.importFlow.edit.errors.contentValue')),
  contentUnit: z.string(),
  onRequest: z.boolean(),
  amount: z.number().nullable(),
  basis: z.string().nullable(),
  productId: z.string(),
  acknowledged: z.boolean(),
}).superRefine((value, ctx) => {
  if (!value.onRequest && (value.amount === null || value.amount <= 0)) {
    ctx.addIssue({ code: 'custom', path: ['amount'], message: t('supplierCabinet.importFlow.edit.errors.amount') })
  }
})

type EditValues = z.input<typeof editSchema>

const editValues = (row: ImportRow): EditValues => ({
  title: row.parsed.title ?? '',
  brand: row.parsed.brand ?? '',
  packKind: row.parsed.pack?.kind ?? 'CRATE',
  innerCount: row.parsed.pack?.innerCount ?? 1,
  contentValue: row.parsed.pack?.content.value ?? '',
  contentUnit: row.parsed.pack?.content.unit ?? 'L',
  onRequest: row.parsed.price !== null && row.parsed.price.amount === null,
  amount: row.parsed.price?.amount ? Number(row.parsed.price.amount.amount) : null,
  basis: row.parsed.price?.per ?? null,
  productId: row.match.productId ?? NONE,
  acknowledged: row.acknowledged,
})

const blankEdit: EditValues = {
  title: '',
  brand: '',
  packKind: 'CRATE',
  innerCount: 1,
  contentValue: '',
  contentUnit: 'L',
  onRequest: false,
  amount: null,
  basis: null,
  productId: NONE,
  acknowledged: false,
}

const editForm = useForm({
  defaultValues: blankEdit,
  validators: { onBlur: editSchema, onSubmit: editSchema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    const row = editingRow.value
    if (!row) {
      return
    }
    const pack: OfferPack = {
      kind: value.packKind as PackKind,
      innerCount: value.innerCount ?? 1,
      content: { value: value.contentValue.replace(',', '.'), unit: value.contentUnit as MeasureUnit },
    }
    const patch: RowPatch = {
      parsed: {
        title: value.title.trim(),
        brand: value.brand.trim() || null,
        pack,
        price: { amount: value.onRequest || value.amount === null ? null : kzt(value.amount), per: (value.basis as PriceBasis | null) ?? null },
      },
      productId: value.productId === NONE ? null : value.productId,
      acknowledged: value.acknowledged,
    }
    commitPatch(row.id, patch)
    editOpen.value = false
    toast({ title: t('supplierCabinet.importFlow.edit.saved'), tone: 'success' })
  },
})

const onRequestValue = useSelector(editForm.store, state => state.values.onRequest)
const editPack = useSelector(editForm.store, state => `${state.values.packKind}|${state.values.innerCount}|${state.values.contentValue}|${state.values.contentUnit}`)

const packPreview = computed(() => {
  const [kind, count, value, unit] = editPack.value.split('|')
  const pack: OfferPack = { kind: kind as PackKind, innerCount: Number(count), content: { value: value ?? '', unit: unit as MeasureUnit } }
  return format.packEquation(pack)
})

const openEditor = (row: ImportRow) => {
  editingId.value = row.id
  editForm.reset(editValues(row))
  editOpen.value = true
}

const excludeFromEditor = () => {
  if (editingRow.value) {
    commitPatch(editingRow.value.id, { action: 'SKIP' })
  }
  editOpen.value = false
}

const kindOptions = computed(() => PACK_KINDS.map(kind => ({ value: kind, label: format.kindLabel(kind) })))
const unitOptions = computed(() => CONTENT_UNITS.map(unit => ({ value: unit, label: format.unitLabel(unit) })))
const basisOptions = computed(() => PRICE_BASES.map(basis => ({ value: basis, label: format.perLabel(basis) })))
const matchOptions = computed(() => {
  const row = editingRow.value
  if (!row) {
    return []
  }
  const options = row.match.candidates.map(candidate => ({ value: candidate.productId, label: candidate.name }))
  return [...options, { value: NONE, label: t('supplierCabinet.importFlow.edit.matchNone') }]
})
const editingNeedsAck = computed(() => editingRow.value?.status === 'WARNING' && !hasAmbiguousBasis(editingRow.value))

/* ------------------------------------------------------------------ step 4: publish */

const confirmOpen = ref(false)
const cancelOpen = ref(false)
const publishedCount = ref(props.priceImport.stats.published)

const publishableIds = computed(() => rows.value.filter(isPublishable).map(row => row.id))
const skipped = computed(() => summary.value.total - summary.value.publishable)

const publish = () => {
  emit('publish', publishableIds.value)
  publishedCount.value = publishableIds.value.length
  isPublished.value = true
  confirmOpen.value = false
}

const resultTo = computed(() => props.resultTo ?? (props.target === 'SUPPLIER_PUBLIC' ? '/supplier/offers' : '/my-suppliers'))

const publishFacts = computed(() => [
  { term: t('supplierCabinet.importFlow.publish.facts.create'), value: String(summary.value.toCreate) },
  { term: t('supplierCabinet.importFlow.publish.facts.update'), value: String(summary.value.toUpdate) },
  { term: t('supplierCabinet.importFlow.publish.facts.review'), value: String(summary.value.toReview), hint: t('supplierCabinet.importFlow.publish.facts.reviewHint') },
])
const skippedFacts = computed(() => [
  { term: t('supplierCabinet.importFlow.publish.skipped.errors'), value: String(summary.value.errors) },
  { term: t('supplierCabinet.importFlow.publish.skipped.excluded'), value: String(summary.value.excluded) },
  { term: t('supplierCabinet.importFlow.publish.skipped.unacknowledged'), value: String(summary.value.unacknowledged) },
  { term: t('supplierCabinet.importFlow.publish.skipped.unclearBasis'), value: String(summary.value.unclearBasis) },
])

const fileFacts = computed(() => [
  { term: t('supplierCabinet.importFlow.file.name'), value: props.priceImport.file.name },
  { term: t('supplierCabinet.importFlow.file.size'), value: sizeText.value },
  { term: t('supplierCabinet.importFlow.file.rowsFound'), value: props.priceImport.stats.total > 0 ? String(props.priceImport.stats.total) : null },
  { term: t('supplierCabinet.importFlow.file.uploaded'), value: `${formatDate(props.priceImport.createdAt)}, ${props.priceImport.createdBy}` },
])

const ruleKeys = ['price', 'basis', 'error', 'match'] as const

/* primary action of the current step (desktop footer and OMobileAction share it) */
const goToMapping = () => {
  step.value = 'mapping'
}
const goToPublish = () => {
  step.value = 'publish'
}
const askToPublish = () => {
  confirmOpen.value = true
}

const primary = computed(() => {
  switch (step.value) {
    case 'file': return { label: t('supplierCabinet.importFlow.nav.toMapping'), run: goToMapping, disabled: props.priceImport.columns.length === 0 }
    case 'mapping': return { label: t('supplierCabinet.importFlow.nav.confirmMapping'), run: confirmMapping, disabled: false }
    case 'review': return { label: t('supplierCabinet.importFlow.nav.toPublish'), run: goToPublish, disabled: false }
    default: return isPublished.value
      ? null
      : { label: t('supplierCabinet.importFlow.nav.publish', { count: summary.value.publishable }), run: askToPublish, disabled: summary.value.publishable === 0 }
  }
})
</script>

<template>
  <div class="flex min-w-0 flex-col gap-6">
    <OStepper
      :steps="steps"
      :current="step"
      :completed="isPublished ? stepOrder : undefined"
    />

    <OAlert
      v-if="props.priceImport.status === 'FAILED' && props.priceImport.failure"
      tone="error"
      :title="$t('supplierCabinet.importFlow.file.failed')"
    >
      {{ props.priceImport.failure.message }}
    </OAlert>

    <!-- 1. Файл -->
    <section
      v-if="step === 'file'"
      class="flex min-w-0 flex-col gap-4"
      aria-labelledby="flow-file"
    >
      <h2
        id="flow-file"
        class="font-display text-lg font-semibold text-ink"
      >
        {{ $t('supplierCabinet.importFlow.file.title') }}
      </h2>
      <p class="text-sm text-muted">
        {{ $t('supplierCabinet.importFlow.file.hint') }}
      </p>
      <OProgress
        v-if="props.priceImport.status === 'PARSING'"
        :value="null"
        :label="$t('supplierCabinet.importFlow.file.parsing')"
      />
      <div class="grid grid-cols-1 gap-4 @3xl:grid-cols-2">
        <OCard>
          <h3 class="text-sm font-semibold text-ink">
            {{ $t('supplierCabinet.importFlow.file.factsTitle') }}
          </h3>
          <ODescriptionList :items="fileFacts" />
        </OCard>
        <OCard v-if="props.priceImport.sheets.length > 0">
          <h3 class="text-sm font-semibold text-ink">
            {{ $t('supplierCabinet.importFlow.file.readTitle') }}
          </h3>
          <OSelect
            v-if="props.priceImport.sheets.length > 1"
            v-model="sheet"
            :options="sheetOptions"
            :label="$t('supplierCabinet.importFlow.file.sheet')"
          />
          <OInput
            :model-value="headerRow"
            type="number"
            inputmode="numeric"
            :min="1"
            :label="$t('supplierCabinet.importFlow.file.headerRow')"
            :hint="$t('supplierCabinet.importFlow.file.headerRowHint')"
            @update:model-value="headerRow = $event === null || $event === '' ? null : Number($event)"
          />
        </OCard>
      </div>
      <div class="flex min-w-0 flex-col gap-2">
        <h3 class="text-sm font-semibold text-ink">
          {{ $t('supplierCabinet.importFlow.file.columnsTitle') }}
        </h3>
        <OTable
          :columns="fileColumns"
          :rows="props.priceImport.columns"
          :row-key="column => String(column.index)"
          :caption="$t('supplierCabinet.importFlow.file.columnsCaption')"
        >
          <template #empty>
            {{ $t('supplierCabinet.importFlow.file.columnsEmpty') }}
          </template>
          <template #cell-header="{ row }">
            <span class="font-semibold">{{ row.header }}</span>
          </template>
          <template #cell-samples="{ row }">
            <span class="text-muted">{{ row.samples.join(' · ') }}</span>
          </template>
        </OTable>
      </div>
    </section>

    <!-- 2. Колонки -->
    <section
      v-else-if="step === 'mapping'"
      class="flex min-w-0 flex-col gap-5"
      aria-labelledby="flow-mapping"
    >
      <div class="flex flex-col gap-2">
        <h2
          id="flow-mapping"
          class="font-display text-lg font-semibold text-ink"
        >
          {{ $t('supplierCabinet.importFlow.mapping.title') }}
        </h2>
        <p class="text-sm text-muted">
          {{ $t('supplierCabinet.importFlow.mapping.intro') }}
        </p>
      </div>
      <OAlert
        v-if="props.priceImport.mapping"
        tone="info"
      >
        {{ $t('supplierCabinet.importFlow.mapping.suggested') }}
      </OAlert>
      <OEmptyState
        v-if="props.priceImport.columns.length === 0"
        kind="no-data"
        :title="$t('supplierCabinet.importFlow.mapping.noColumns')"
        :description="$t('supplierCabinet.importFlow.mapping.noColumnsHint')"
      />
      <template v-else>
        <OCard>
          <h3 class="text-sm font-semibold text-ink">
            {{ $t('supplierCabinet.importFlow.mapping.requiredTitle') }}
          </h3>
          <div class="grid grid-cols-1 gap-4 @3xl:grid-cols-2">
            <div class="flex min-w-0 flex-col gap-1">
              <OSelect
                :model-value="draft.title"
                :options="requiredOptions"
                :label="$t('supplierCabinet.importFlow.mapping.fields.title')"
                :error="shownError('title')"
                required
                @update:model-value="setField('title', $event)"
              />
              <p class="text-xs text-muted">
                {{ samplesText(draft.title) }}
              </p>
            </div>
            <div class="flex min-w-0 flex-col gap-1">
              <OSelect
                :model-value="draft.price"
                :options="requiredOptions"
                :label="$t('supplierCabinet.importFlow.mapping.fields.price')"
                :hint="$t('supplierCabinet.importFlow.mapping.priceHint')"
                :error="shownError('price')"
                required
                @update:model-value="setField('price', $event)"
              />
              <p class="text-xs text-muted">
                {{ samplesText(draft.price) }}
              </p>
            </div>
          </div>
          <div class="flex min-w-0 flex-col gap-3">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <p class="text-xs font-semibold text-ink">
                {{ $t('supplierCabinet.importFlow.mapping.fields.per') }}<span
                  aria-hidden="true"
                  class="text-error"
                > *</span>
              </p>
              <OSegmented
                v-model="perMode"
                :options="perModeOptions"
                :label="$t('supplierCabinet.importFlow.mapping.fields.per')"
              />
            </div>
            <div class="flex min-w-0 flex-col gap-1">
              <OSelect
                v-if="perMode === 'column'"
                :model-value="draft.pricePerColumn"
                :options="requiredOptions"
                :label="$t('supplierCabinet.importFlow.mapping.perColumnLabel')"
                :hint="$t('supplierCabinet.importFlow.mapping.perHint')"
                :error="shownError('per')"
                @update:model-value="setField('pricePerColumn', $event)"
              />
              <OSelect
                v-else
                v-model="perFixed"
                :options="perFixedOptions"
                :label="$t('supplierCabinet.importFlow.mapping.perFixedLabel')"
                :hint="$t('supplierCabinet.importFlow.mapping.perFixedHint')"
                :error="shownError('per')"
              />
              <p
                v-if="perMode === 'column'"
                class="text-xs text-muted"
              >
                {{ samplesText(draft.pricePerColumn) }}
              </p>
            </div>
          </div>
        </OCard>

        <OCard>
          <div class="flex flex-wrap items-center justify-between gap-2">
            <h3 class="text-sm font-semibold text-ink">
              {{ $t('supplierCabinet.importFlow.mapping.packTitle') }}
            </h3>
            <OSegmented
              v-model="packMode"
              :options="packModeOptions"
              :label="$t('supplierCabinet.importFlow.mapping.packTitle')"
            />
          </div>
          <p class="text-xs text-muted">
            {{ $t('supplierCabinet.importFlow.mapping.packHint') }}
          </p>
          <div
            v-if="packMode === 'text'"
            class="flex min-w-0 flex-col gap-1"
          >
            <OSelect
              :model-value="draft.packText"
              :options="optionalOptions"
              :label="$t('supplierCabinet.importFlow.mapping.fields.packText')"
              @update:model-value="setField('packText', $event)"
            />
            <p class="text-xs text-muted">
              {{ samplesText(draft.packText) }}
            </p>
          </div>
          <div
            v-else
            class="grid grid-cols-1 gap-4 @3xl:grid-cols-2"
          >
            <OSelect
              v-for="key in (['packKind', 'innerCount', 'contentValue', 'contentUnit'] as const)"
              :key="key"
              :model-value="draft[key]"
              :options="optionalOptions"
              :label="$t(`supplierCabinet.importFlow.mapping.fields.${key}`)"
              @update:model-value="setField(key, $event)"
            />
          </div>
        </OCard>

        <OCard>
          <h3 class="text-sm font-semibold text-ink">
            {{ $t('supplierCabinet.importFlow.mapping.optionalTitle') }}
          </h3>
          <div class="grid grid-cols-1 gap-4 @3xl:grid-cols-2">
            <div
              v-for="key in (['sku', 'brand', 'category', 'availability'] as const)"
              :key="key"
              class="flex min-w-0 flex-col gap-1"
            >
              <OSelect
                :model-value="draft[key]"
                :options="optionalOptions"
                :label="$t(`supplierCabinet.importFlow.mapping.fields.${key}`)"
                @update:model-value="setField(key, $event)"
              />
              <p class="text-xs text-muted">
                {{ samplesText(draft[key]) }}
              </p>
            </div>
          </div>
        </OCard>
        <p
          v-if="mappingAttempted && !mappingValid"
          class="text-sm text-error"
          role="alert"
        >
          {{ $t('supplierCabinet.importFlow.mapping.fixErrors') }}
        </p>
      </template>
    </section>

    <!-- 3. Проверка строк -->
    <section
      v-else-if="step === 'review'"
      class="flex min-w-0 flex-col gap-4"
      aria-labelledby="flow-review"
    >
      <div class="flex flex-col gap-2">
        <h2
          id="flow-review"
          class="font-display text-lg font-semibold text-ink"
        >
          {{ $t('supplierCabinet.importFlow.review.title') }}
        </h2>
        <p
          class="text-sm font-semibold"
          role="status"
        >
          <span class="text-success">{{ $t('supplierCabinet.importFlow.review.summary.ready', { count: summary.valid }) }}</span>
          <span class="text-muted"> · </span>
          <span class="text-warn">{{ $t('supplierCabinet.importFlow.review.summary.warnings', { count: summary.warnings }) }}</span>
          <span class="text-muted"> · </span>
          <span class="text-error">{{ $t('supplierCabinet.importFlow.review.summary.errors', { count: summary.errors }) }}</span>
          <span class="text-muted"> · </span>
          <span class="text-muted">{{ $t('supplierCabinet.importFlow.review.summary.excluded', { count: summary.excluded }) }}</span>
        </p>
      </div>

      <OAlert
        tone="info"
        :title="$t('supplierCabinet.importFlow.review.rulesTitle')"
      >
        <ul class="flex list-disc flex-col gap-1 pl-4">
          <li
            v-for="key in ruleKeys"
            :key="key"
          >
            {{ $t(`supplierCabinet.importFlow.review.rules.${key}`) }}
          </li>
        </ul>
      </OAlert>

      <OTabs
        v-model="statusTab"
        :items="tabItems"
        :label="$t('supplierCabinet.importFlow.review.tabsLabel')"
      >
        <template
          v-for="tab in tabItems"
          :key="tab.value"
          #[`panel-${tab.value}`]
        >
          <div class="flex min-w-0 flex-col gap-3">
            <div
              v-if="visibleRows.length > 0"
              class="flex flex-wrap items-center gap-x-4 gap-y-2"
            >
              <OCheckbox
                :model-value="allChecked"
                :label="$t('supplierCabinet.importFlow.review.selectAll', { count: visibleRows.length })"
                @update:model-value="toggleAll"
              />
              <template v-if="selected.length > 0">
                <span
                  class="text-sm text-muted"
                  role="status"
                >{{ $t('supplierCabinet.importFlow.review.selected', { count: selected.length }) }}</span>
                <OButton
                  v-if="can('EXCLUDE')"
                  variant="secondary"
                  size="sm"
                  icon-left="minus"
                  @click="runBulk('EXCLUDE')"
                >
                  {{ $t('supplierCabinet.importFlow.review.bulk.EXCLUDE') }}
                </OButton>
                <OButton
                  v-if="can('INCLUDE')"
                  variant="secondary"
                  size="sm"
                  icon-left="refresh"
                  @click="runBulk('INCLUDE')"
                >
                  {{ $t('supplierCabinet.importFlow.review.bulk.INCLUDE') }}
                </OButton>
                <OButton
                  v-if="can('ACKNOWLEDGE')"
                  variant="tonal"
                  size="sm"
                  icon-left="check"
                  @click="runBulk('ACKNOWLEDGE')"
                >
                  {{ $t('supplierCabinet.importFlow.review.bulk.ACKNOWLEDGE') }}
                </OButton>
              </template>
            </div>

            <OEmptyState
              v-if="visibleRows.length === 0"
              kind="no-data"
              :title="$t(`supplierCabinet.importFlow.review.empty.${statusTab}`)"
              :description="$t('supplierCabinet.importFlow.review.emptyHint')"
            />
            <ul
              v-else
              class="flex min-w-0 flex-col gap-3"
            >
              <li
                v-for="row in visibleRows"
                :key="row.id"
                class="grid min-w-0 grid-cols-1 gap-3 rounded-component border border-line bg-surface p-4 @3xl:grid-cols-[minmax(0,2.2fr)_minmax(0,1.2fr)_minmax(0,1.3fr)_minmax(0,2.4fr)_auto] @3xl:items-start"
                :class="row.status === 'EXCLUDED' && 'opacity-70'"
              >
                <div class="min-w-0">
                  <OCheckbox
                    :model-value="selected.includes(row.id)"
                    :label="rowTitle(row)"
                    :description="$t('supplierCabinet.importFlow.review.row.line', { n: row.rowNumber }) + (row.parsed.brand ? ` · ${row.parsed.brand}` : '')"
                    @update:model-value="toggleRow(row.id, $event)"
                  />
                  <p
                    v-if="rawLine(row)"
                    class="mt-1 ps-8 text-xs wrap-break-word text-muted"
                  >
                    {{ $t('supplierCabinet.importFlow.review.row.inFile', { value: rawLine(row) }) }}
                  </p>
                </div>

                <div class="min-w-0 text-sm">
                  <p class="text-xs text-muted @3xl:sr-only">
                    {{ $t('supplierCabinet.importFlow.review.cols.pack') }}
                  </p>
                  <p
                    v-if="row.parsed.pack"
                    class="text-ink"
                  >
                    {{ format.packEquation(row.parsed.pack) }}
                  </p>
                  <p
                    v-else
                    class="text-error"
                  >
                    {{ $t('supplierCabinet.importFlow.review.row.packMissing') }}
                  </p>
                </div>

                <div class="flex min-w-0 flex-col items-start gap-1 text-sm">
                  <p class="text-xs text-muted @3xl:sr-only">
                    {{ $t('supplierCabinet.importFlow.review.cols.price') }}
                  </p>
                  <OPrice
                    :value="row.parsed.price?.amount"
                    :basis="priceBasisProp(row.parsed.price?.per ?? null)"
                    size="sm"
                    :unknown-label="row.parsed.price === null ? $t('supplierCabinet.importFlow.review.row.priceMissing') : $t('supplierCabinet.importFlow.review.row.priceOnRequest')"
                  />
                  <OBadge
                    v-if="row.parsed.price?.amount && row.parsed.price.per === null"
                    tone="warn"
                    icon="question"
                    size="sm"
                  >
                    {{ $t('supplierCabinet.importFlow.review.row.priceBasisUnknown') }}
                  </OBadge>
                  <p
                    v-if="row.parsed.price?.per && !['PACK', 'L', 'ML', 'KG', 'G', 'PCS'].includes(row.parsed.price.per)"
                    class="text-xs text-muted"
                  >
                    {{ format.perLabel(row.parsed.price.per) }}
                  </p>
                </div>

                <div class="flex min-w-0 flex-col items-start gap-1.5">
                  <div class="flex flex-wrap items-center gap-1.5">
                    <OBadge
                      :tone="statusMeta[row.status].tone"
                      :icon="statusMeta[row.status].icon"
                      size="sm"
                    >
                      {{ $t(`supplierCabinet.importFlow.review.status.${row.status}`) }}
                    </OBadge>
                    <OBadge
                      v-if="row.status === 'WARNING' && row.acknowledged && !hasAmbiguousBasis(row)"
                      tone="info"
                      icon="check"
                      size="sm"
                    >
                      {{ $t('supplierCabinet.importFlow.review.row.acknowledged') }}
                    </OBadge>
                    <OBadge
                      size="sm"
                      tone="neutral"
                    >
                      {{ $t(`supplierCabinet.importFlow.review.row.action.${row.action}`) }}
                    </OBadge>
                  </div>
                  <div
                    v-if="row.match.productId"
                    class="flex flex-wrap items-center gap-1.5 text-xs text-muted"
                  >
                    <ODataStatus
                      kind="match"
                      :value="matchValue(row)"
                      size="sm"
                    />
                    <span class="min-w-0 wrap-break-word">{{ row.match.productName }}</span>
                  </div>
                  <p
                    v-else
                    class="text-xs text-muted"
                  >
                    {{ $t('supplierCabinet.importFlow.review.row.matchNone') }}
                  </p>
                  <ul
                    v-if="row.issues.length > 0"
                    class="flex flex-col gap-1 text-xs"
                  >
                    <li
                      v-for="issue in row.issues"
                      :key="issue.code"
                      class="leading-relaxed"
                    >
                      <span :class="issue.severity === 'ERROR' ? 'font-semibold text-error' : 'font-semibold text-warn'">{{ $t(`supplierCabinet.importFlow.issue.${issue.code}`) }}</span>
                      <span class="block text-muted">{{ issue.message }}</span>
                    </li>
                  </ul>
                  <p
                    v-if="hasAmbiguousBasis(row)"
                    class="text-xs font-semibold text-ink"
                  >
                    {{ $t('supplierCabinet.importFlow.review.row.needsBasis') }}
                  </p>
                </div>

                <OButton
                  variant="secondary"
                  size="sm"
                  icon-left="settings"
                  :aria-label="$t('supplierCabinet.importFlow.review.row.editFor', { title: rowTitle(row) })"
                  @click="openEditor(row)"
                >
                  {{ $t('supplierCabinet.importFlow.review.row.edit') }}
                </OButton>
              </li>
            </ul>
          </div>
        </template>
      </OTabs>
    </section>

    <!-- 4. Публикация -->
    <section
      v-else
      class="flex min-w-0 flex-col gap-4"
      aria-labelledby="flow-publish"
    >
      <h2
        id="flow-publish"
        class="font-display text-lg font-semibold text-ink"
      >
        {{ $t('supplierCabinet.importFlow.publish.title') }}
      </h2>

      <template v-if="isPublished">
        <OAlert
          tone="success"
          :title="$t('supplierCabinet.importFlow.publish.successTitle')"
        >
          {{ $t(`supplierCabinet.importFlow.publish.successBody.${props.target}`, { count: publishedCount }) }}
        </OAlert>
        <div class="flex flex-wrap gap-2">
          <OButton
            :to="resultTo"
            icon-right="arrow"
          >
            {{ $t(`supplierCabinet.importFlow.publish.goTo.${props.target}`) }}
          </OButton>
        </div>
      </template>

      <template v-else>
        <p class="text-sm text-muted">
          {{ $t(`supplierCabinet.importFlow.publish.intro.${props.target}`) }}
        </p>
        <div class="grid grid-cols-1 gap-4 @3xl:grid-cols-3">
          <OStatCard
            :label="$t('supplierCabinet.importFlow.publish.willPublish')"
            :value="summary.publishable"
            icon="upload"
            tone="success"
          />
          <OStatCard
            :label="$t('supplierCabinet.importFlow.publish.willSkip')"
            :value="skipped"
            icon="minus"
            :tone="skipped > 0 ? 'warn' : 'neutral'"
          />
          <OStatCard
            :label="$t('supplierCabinet.importFlow.publish.willReview')"
            :value="summary.toReview"
            icon="question"
            tone="info"
            :hint="$t('supplierCabinet.importFlow.publish.facts.reviewHint')"
          />
        </div>
        <OAlert
          v-if="summary.publishable === 0"
          tone="warn"
          :title="$t('supplierCabinet.importFlow.publish.nothingTitle')"
        >
          {{ $t('supplierCabinet.importFlow.publish.nothingBody') }}
        </OAlert>
        <div class="grid grid-cols-1 gap-4 @3xl:grid-cols-2">
          <OCard>
            <h3 class="text-sm font-semibold text-ink">
              {{ $t('supplierCabinet.importFlow.publish.publishedTitle') }}
            </h3>
            <ODescriptionList :items="publishFacts" />
          </OCard>
          <OCard>
            <h3 class="text-sm font-semibold text-ink">
              {{ $t('supplierCabinet.importFlow.publish.skippedTitle') }}
            </h3>
            <ODescriptionList :items="skippedFacts" />
          </OCard>
        </div>
        <p class="text-xs text-muted">
          {{ $t('supplierCabinet.importFlow.publish.savedCalcNote') }}
        </p>
      </template>
    </section>

    <!-- навигация шага -->
    <div class="flex flex-wrap items-center justify-between gap-3 border-t border-line pt-4">
      <div class="flex flex-wrap items-center gap-2">
        <OButton
          v-if="step !== 'file' && !isPublished"
          variant="ghost"
          icon-left="back"
          @click="goBack"
        >
          {{ $t('supplierCabinet.importFlow.nav.back') }}
        </OButton>
        <OButton
          v-if="!isPublished && props.priceImport.status !== 'FAILED'"
          variant="ghost"
          @click="cancelOpen = true"
        >
          {{ $t('supplierCabinet.importFlow.nav.cancel') }}
        </OButton>
      </div>
      <OButton
        v-if="primary"
        class="max-md:hidden"
        :disabled="primary.disabled"
        @click="primary.run()"
      >
        {{ primary.label }}
      </OButton>
    </div>

    <OMobileAction v-if="primary">
      <OButton
        block
        :disabled="primary.disabled"
        @click="primary.run()"
      >
        {{ primary.label }}
      </OButton>
    </OMobileAction>

    <!-- правка строки -->
    <OSheet
      v-model:open="editOpen"
      :title="$t('supplierCabinet.importFlow.edit.title')"
      :description="$t('supplierCabinet.importFlow.edit.description')"
    >
      <OForm
        id="flow-row-form"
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
            :description="$t('supplierCabinet.importFlow.edit.onRequestHint')"
          />
          <template v-if="!onRequestValue">
            <OFormInput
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
              :placeholder="$t('supplierCabinet.importFlow.edit.basisPlaceholder')"
            />
          </template>
        </fieldset>

        <OFormSelect
          name="productId"
          :label="$t('supplierCabinet.importFlow.edit.fields.productId')"
          :hint="$t('supplierCabinet.importFlow.edit.matchHint')"
          :options="matchOptions"
        />
        <OFormSwitch
          v-if="editingNeedsAck"
          name="acknowledged"
          :label="$t('supplierCabinet.importFlow.edit.fields.acknowledged')"
          :description="$t('supplierCabinet.importFlow.edit.acknowledgeHint')"
        />
      </OForm>
      <template #footer>
        <OButton
          variant="ghost"
          @click="excludeFromEditor"
        >
          {{ $t('supplierCabinet.importFlow.edit.exclude') }}
        </OButton>
        <OButton
          type="submit"
          form="flow-row-form"
        >
          {{ $t('supplierCabinet.importFlow.edit.save') }}
        </OButton>
      </template>
    </OSheet>

    <ODialog
      v-model:open="confirmOpen"
      :title="$t('supplierCabinet.importFlow.publish.confirmTitle', { count: summary.publishable })"
      :description="$t(`supplierCabinet.importFlow.publish.confirmBody.${props.target}`)"
    >
      <template #footer>
        <OButton
          variant="secondary"
          @click="confirmOpen = false"
        >
          {{ $t('supplierCabinet.importFlow.nav.keep') }}
        </OButton>
        <OButton
          icon-left="upload"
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
          @click="emit('cancel')"
        >
          {{ $t('supplierCabinet.importFlow.cancel.confirm') }}
        </OButton>
      </template>
    </ODialog>
  </div>
</template>
