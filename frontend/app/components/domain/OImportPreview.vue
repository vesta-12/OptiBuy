<script setup lang="ts">
import { isKnownAmount, unitLabel } from '~/utils/format'
import {
  effectiveRowStatus,
  publishableRows,
  ruPluralForm,
  summarizeImport,
  type ImportRow,
  type ImportRowStatus,
} from '~/utils/purchase-view'
import type { IconName } from '~/utils/icons'
import type { StatusTone } from '~/utils/status'

/**
 * Price-list import preview (S-02, O-02). Nothing is published automatically: only rows that are
 * fully OK go into `publish`, and only on the user's click. A row with a missing price shows
 * «Цена не указана» (never 0), and a price is labelled «за упаковку» or «за <единицу>» — when the
 * file does not say which, the row is flagged instead of guessing. Rows with a doubtful match or
 * an error are listed with their message and are not published.
 */
const props = withDefaults(defineProps<{
  rows: ImportRow[]
  /** The file is still being parsed: progress bar instead of the summary and the button. */
  parsing?: boolean
  /** 0–100 while parsing, or `null` when the amount of progress is unknown. */
  progress?: number | null
}>(), {
  parsing: false,
  progress: null,
})

const emit = defineEmits<{ publish: [rows: ImportRow[]] }>()

const { t } = useI18n()
const noteId = useId()

const columns = computed(() => [
  { key: 'line', label: t('purchase.import.columns.line'), class: 'whitespace-nowrap' },
  { key: 'name', label: t('purchase.import.columns.name') },
  { key: 'unit', label: t('purchase.import.columns.unit'), class: 'whitespace-nowrap' },
  { key: 'pack', label: t('purchase.import.columns.pack'), class: 'whitespace-nowrap' },
  { key: 'price', label: t('purchase.import.columns.price'), align: 'end' as const },
  { key: 'status', label: t('purchase.import.columns.status') },
])

const summary = computed(() => summarizeImport(props.rows))
const ready = computed(() => publishableRows(props.rows))
const readyForm = computed(() => ruPluralForm(summary.value.ready))
const reviewForm = computed(() => (ruPluralForm(summary.value.review) === 'one' ? 'one' : 'many'))
const errorsForm = computed(() => (ruPluralForm(summary.value.errors) === 'one' ? 'one' : 'many'))
const notPublished = computed(() => summary.value.review + summary.value.errors > 0)

const statusMeta: Record<ImportRowStatus, { tone: StatusTone, icon: IconName }> = {
  ok: { tone: 'success', icon: 'check' },
  warning: { tone: 'warn', icon: 'question' },
  error: { tone: 'error', icon: 'x' },
}

const basisKnown = (row: ImportRow) => row.priceBasis === 'pack' || (row.priceBasis === 'unit' && row.unit !== null)
const priceBasis = (row: ImportRow) => {
  if (row.priceBasis === 'pack') {
    return 'pack'
  }
  return row.priceBasis === 'unit' && row.unit ? row.unit : 'total'
}
// An «ok» row downgraded for missing data still explains itself.
const messageOf = (row: ImportRow) =>
  row.message ?? (row.status === 'ok' && effectiveRowStatus(row) !== 'ok' ? t('purchase.import.incomplete') : undefined)
</script>

<template>
  <section class="flex min-w-0 flex-col gap-4">
    <OProgress
      v-if="props.parsing"
      :value="props.progress"
      :label="$t('purchase.import.parsing')"
    />

    <p
      v-else-if="summary.total > 0"
      class="text-sm font-semibold"
      role="status"
    >
      <span class="text-success">{{ $t(`purchase.import.summary.ready.${readyForm}`, { count: summary.ready }) }}</span>
      <template v-if="summary.review > 0">
        <span class="text-muted"> · </span>
        <span class="text-warn">{{ $t(`purchase.import.summary.review.${reviewForm}`, { count: summary.review }) }}</span>
      </template>
      <template v-if="summary.errors > 0">
        <span class="text-muted"> · </span>
        <span class="text-error">{{ $t(`purchase.import.summary.errors.${errorsForm}`, { count: summary.errors }) }}</span>
      </template>
      <span
        v-if="notPublished"
        class="text-ink"
      > — {{ $t('purchase.import.summary.notPublished') }}</span>
    </p>

    <OTable
      :columns="columns"
      :rows="props.rows"
      :row-key="(row: ImportRow) => row.id"
      :caption="$t('purchase.import.caption')"
      :loading="props.parsing"
    >
      <template #empty>
        {{ $t('purchase.import.empty') }}
      </template>
      <template #cell-line="{ row }">
        <span class="text-muted tabular-nums">{{ row.line }}</span>
      </template>
      <template #cell-name="{ row }">
        <span
          v-if="row.name"
          class="font-semibold"
        >{{ row.name }}</span>
        <span
          v-else
          class="text-muted"
        >{{ $t('purchase.import.nameMissing') }}</span>
      </template>
      <template #cell-unit="{ row }">
        <span v-if="row.unit">{{ unitLabel(row.unit) }}</span>
        <span
          v-else
          class="text-muted"
        >{{ $t('purchase.import.unitMissing') }}</span>
      </template>
      <template #cell-pack="{ row }">
        <span v-if="row.pack">{{ row.pack }}</span>
        <span
          v-else
          class="text-muted"
        >{{ $t('purchase.import.packMissing') }}</span>
      </template>
      <template #cell-price="{ row }">
        <div class="flex flex-col items-end gap-1">
          <OPrice
            :value="row.price"
            :basis="priceBasis(row)"
            :unknown-label="$t('purchase.import.priceMissing')"
            size="sm"
          />
          <OBadge
            v-if="isKnownAmount(row.price) && !basisKnown(row)"
            tone="warn"
            icon="question"
            size="sm"
          >
            {{ $t('purchase.import.priceBasisUnknown') }}
          </OBadge>
        </div>
      </template>
      <template #cell-status="{ row }">
        <div class="flex min-w-48 flex-col items-start gap-1">
          <OBadge
            :tone="statusMeta[effectiveRowStatus(row)].tone"
            :icon="statusMeta[effectiveRowStatus(row)].icon"
            size="sm"
          >
            {{ $t(`purchase.import.status.${effectiveRowStatus(row)}`) }}
          </OBadge>
          <p
            v-if="messageOf(row)"
            class="max-w-xs text-xs leading-relaxed whitespace-normal text-muted"
          >
            {{ messageOf(row) }}
          </p>
        </div>
      </template>
    </OTable>

    <div
      v-if="!props.parsing"
      class="flex flex-col items-start gap-1.5"
    >
      <OButton
        variant="primary"
        icon-left="upload"
        :disabled="ready.length === 0"
        :aria-describedby="noteId"
        @click="emit('publish', ready)"
      >
        {{ $t('purchase.import.publish', { count: ready.length }) }}
      </OButton>
      <p
        :id="noteId"
        class="text-xs text-muted"
      >
        {{ ready.length === 0 ? $t('purchase.import.publishDisabled') : $t('purchase.import.publishNote') }}
      </p>
    </div>
  </section>
</template>
