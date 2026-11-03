<script setup lang="ts">
import {
  buildSpendReport,
  reportPresets,
  type ReportGroupBy,
  type ReportPresetKey,
  type SpendRow,
} from '~/mocks/relationships'
import { useDemoSession } from '~/mocks/session'
import { useDemoViewState } from '~/mocks/state'
import { formatDate, formatMoney, type MoneyValue } from '~/utils/format'

/**
 * Spend report (P1, F-REP-01, F-REP-02; decision D-14). One task: see how much the cafe spent with
 * each supplier, category, branch or month over a period. Only requests the USER marked as
 * «подтверждено» count; an incomplete total is counted separately and never as 0; there is no
 * «экономия» without an explicitly chosen comparable basis (docs/api/09-reports.md).
 * MOCKUP: numbers come from `~/mocks/relationships`; the CSV button only shows a toast.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
useHead({ title: () => t('reports.title') })

const route = useRoute()
const router = useRouter()
const { toast } = useToast()
const { can, branches } = useDemoSession()
const viewState = useDemoViewState()

const canRead = computed(() => can('REPORTS_READ'))

/* ---------------------------------------------------------------- filters */

const from = ref<string | number | null>(reportPresets.quarter.from)
const to = ref<string | number | null>(reportPresets.quarter.to)
const groupBy = ref<string>('SUPPLIER')
const branchId = ref<string | null>('all')

const fromDate = computed(() => String(from.value ?? ''))
const toDate = computed(() => String(to.value ?? ''))

const PRESETS = Object.keys(reportPresets) as ReportPresetKey[]
const activePreset = computed(() =>
  PRESETS.find(key => reportPresets[key].from === fromDate.value && reportPresets[key].to === toDate.value) ?? null)
const applyPreset = (key: ReportPresetKey) => {
  from.value = reportPresets[key].from
  to.value = reportPresets[key].to
}

const rangeError = computed(() => {
  if (!fromDate.value || !toDate.value) {
    return t('reports.filters.errors.required')
  }
  return fromDate.value > toDate.value ? t('reports.filters.errors.order') : undefined
})

const groupOptions = computed(() => (['SUPPLIER', 'CATEGORY', 'BRANCH', 'MONTH'] as const)
  .map(value => ({ value, label: t(`reports.groupBy.${value}`) })))
const branchOptions = computed(() => [
  { value: 'all', label: t('reports.filters.allBranches') },
  ...branches.value.map(branch => ({ value: branch.id, label: branch.name })),
])

const branchLabel = computed(() =>
  branchOptions.value.find(option => option.value === (branchId.value ?? 'all'))?.label ?? '')

/* ---------------------------------------------------------------- report */

const report = computed(() => (rangeError.value
  ? null
  : buildSpendReport({
      from: fromDate.value,
      to: toDate.value,
      groupBy: groupBy.value as ReportGroupBy,
      branchId: branchId.value && branchId.value !== 'all' ? branchId.value : null,
    })))

const rows = computed<SpendRow[]>(() => report.value?.rows ?? [])
const summary = computed(() => report.value?.summary ?? null)

/** A sum exists only when at least one confirmed sub-order has a known total. */
const hasKnownTotals = computed(() => (summary.value ? summary.value.confirmedCount - summary.value.withUnknownTotal > 0 : false))
const summaryTotal = computed(() => (summary.value && hasKnownTotals.value ? formatMoney(summary.value.confirmedTotal) : null))

const rowTotal = (row: SpendRow): MoneyValue | null =>
  row.subOrdersCount - row.withUnknownTotal > 0 ? row.confirmedTotal : null

const maxTotal = computed(() => rows.value.reduce((max, row) => Math.max(max, Number(row.confirmedTotal.amount)), 0))
const barWidth = (row: SpendRow): string => {
  const amount = rowTotal(row) ? Number(row.confirmedTotal.amount) : 0
  if (amount <= 0 || maxTotal.value <= 0) {
    return '0%'
  }
  return `${Math.max(2, Math.round((amount / maxTotal.value) * 100))}%`
}

const columns = computed(() => [
  { key: 'label', label: t(`reports.columns.${groupBy.value}`) },
  { key: 'confirmedTotal', label: t('reports.columns.confirmedTotal'), class: 'min-w-64' },
  { key: 'subOrdersCount', label: t('reports.columns.subOrdersCount'), align: 'end' as const },
  { key: 'withUnknownTotal', label: t('reports.columns.withUnknownTotal'), align: 'end' as const },
])

const periodText = computed(() => (rangeError.value
  ? ''
  : t('reports.period', { from: formatDate(fromDate.value), to: formatDate(toDate.value), branch: branchLabel.value })))

const downloadCsv = () => {
  toast({ title: t('reports.csv.toastTitle'), description: t('reports.csv.toastText'), tone: 'info' })
}

const retry = () => router.replace({ query: { ...route.query, state: undefined } })
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="t('reports.eyebrow')"
      :title="t('reports.title')"
      :description="t('reports.description')"
    />

    <OEmptyState
      v-if="!canRead"
      icon="lock"
      :title="t('reports.noAccessTitle')"
      :description="t('reports.noAccessText')"
    >
      <template #actions>
        <OButton
          variant="secondary"
          to="/"
        >
          {{ t('reports.toHome') }}
        </OButton>
      </template>
    </OEmptyState>

    <div
      v-else
      class="flex flex-col gap-6"
    >
      <!-- parameters -->
      <OCard
        as="section"
        aria-labelledby="report-filters"
      >
        <h2
          id="report-filters"
          class="font-display text-base font-semibold text-ink"
        >
          {{ t('reports.filters.heading') }}
        </h2>
        <div class="grid grid-cols-[minmax(0,1fr)] gap-4 @3xl:grid-cols-3">
          <OInput
            v-model="from"
            type="date"
            :label="t('reports.filters.from')"
            :error="rangeError && !fromDate ? rangeError : undefined"
          />
          <OInput
            v-model="to"
            type="date"
            :label="t('reports.filters.to')"
            :error="rangeError"
          />
          <OSelect
            v-model="branchId"
            :options="branchOptions"
            :label="t('reports.filters.branch')"
          />
        </div>
        <div
          class="flex flex-wrap items-center gap-2"
          role="group"
          :aria-label="t('reports.filters.presets')"
        >
          <span class="text-xs font-semibold text-muted">{{ t('reports.filters.presets') }}</span>
          <OChip
            v-for="key in PRESETS"
            :key="key"
            :pressed="activePreset === key"
            @update:pressed="applyPreset(key)"
          >
            {{ t(`reports.presets.${key}`) }}
          </OChip>
        </div>
        <div class="flex flex-col items-start gap-2">
          <span
            class="text-xs font-semibold text-muted"
          >{{ t('reports.filters.groupBy') }}</span>
          <OSegmented
            v-model="groupBy"
            :options="groupOptions"
            :label="t('reports.filters.groupBy')"
            class="max-w-full overflow-x-auto"
          />
        </div>
      </OCard>

      <!-- how the numbers are counted -->
      <OCard
        as="section"
        variant="mint"
        aria-labelledby="report-basis"
      >
        <h2
          id="report-basis"
          class="flex items-center gap-2 text-sm font-semibold text-ink"
        >
          <OIcon
            name="info"
            :size="16"
            class="text-action"
          />
          {{ t('reports.basis.heading') }}
        </h2>
        <ul class="flex list-disc flex-col gap-1 ps-5 text-sm text-ink">
          <li>{{ t('reports.basis.confirmedOnly') }}</li>
          <li>{{ t('reports.basis.unknownSeparate') }}</li>
          <li>{{ t('reports.basis.noSavings') }}</li>
          <li v-if="groupBy === 'CATEGORY'">
            {{ t('reports.basis.category') }}
          </li>
        </ul>
      </OCard>

      <!-- error -->
      <OAlert
        v-if="viewState === 'error'"
        tone="error"
        :title="t('reports.errorTitle')"
      >
        {{ t('reports.errorText') }}
        <template #actions>
          <OButton
            variant="secondary"
            size="sm"
            icon-left="refresh"
            @click="retry"
          >
            {{ t('reports.retry') }}
          </OButton>
        </template>
      </OAlert>

      <!-- loading -->
      <div
        v-else-if="viewState === 'loading'"
        class="flex flex-col gap-4"
        aria-busy="true"
      >
        <p
          class="sr-only"
          role="status"
        >
          {{ t('common.loading') }}
        </p>
        <div class="grid grid-cols-[minmax(0,1fr)] gap-4 @3xl:grid-cols-3">
          <OSkeleton
            v-for="index in 3"
            :key="index"
            shape="block"
            height="8rem"
          />
        </div>
        <OTable
          :columns="columns"
          :rows="[]"
          :row-key="(row: SpendRow) => row.key"
          :caption="t('reports.table.caption', { group: t(`reports.groupBy.${groupBy}`) })"
          loading
        />
      </div>

      <OAlert
        v-else-if="rangeError"
        tone="warn"
        :title="t('reports.filters.rangeInvalidTitle')"
      >
        {{ t('reports.filters.rangeInvalidText') }}
      </OAlert>

      <!-- nothing confirmed in the period -->
      <OEmptyState
        v-else-if="viewState === 'empty' || !summary || rows.length === 0"
        icon="clipboard"
        :title="t('reports.emptyTitle')"
        :description="viewState !== 'empty' && summary && summary.notConfirmedCount > 0
          ? t('reports.emptyTextWithPending', { count: summary.notConfirmedCount })
          : t('reports.emptyText')"
      >
        <template #actions>
          <OButton
            variant="secondary"
            to="/purchases"
          >
            {{ t('reports.toPurchases') }}
          </OButton>
          <OButton
            variant="ghost"
            @click="applyPreset('quarter')"
          >
            {{ t('reports.presets.quarter') }}
          </OButton>
        </template>
      </OEmptyState>

      <template v-else>
        <section
          class="flex flex-col gap-4"
          aria-labelledby="report-summary"
        >
          <div class="flex flex-wrap items-end justify-between gap-3">
            <div class="min-w-0">
              <h2
                id="report-summary"
                class="font-display text-base font-semibold text-ink"
              >
                {{ t('reports.summary.heading') }}
              </h2>
              <p class="mt-1 text-sm text-muted">
                {{ periodText }}
              </p>
            </div>
            <OButton
              variant="secondary"
              icon-left="download"
              @click="downloadCsv"
            >
              {{ t('reports.csv.button') }}
            </OButton>
          </div>

          <div class="grid grid-cols-[minmax(0,1fr)] gap-4 @3xl:grid-cols-3">
            <OStatCard
              :label="t('reports.summary.confirmed')"
              :value="summaryTotal"
              :hint="t('reports.summary.confirmedHint')"
              icon="checkcircle"
              tone="success"
            />
            <OStatCard
              :label="t('reports.summary.count')"
              :value="summary.confirmedCount"
              :hint="t('reports.summary.countHint', { pending: summary.notConfirmedCount })"
              icon="clipboard"
              tone="info"
            />
            <OStatCard
              :label="t('reports.summary.unknown')"
              :value="summary.withUnknownTotal"
              :hint="t('reports.summary.unknownHint')"
              icon="question"
              :tone="summary.withUnknownTotal > 0 ? 'warn' : 'neutral'"
            />
          </div>
        </section>

        <section
          class="flex flex-col gap-3"
          aria-labelledby="report-table"
        >
          <h2
            id="report-table"
            class="font-display text-base font-semibold text-ink"
          >
            {{ t(`reports.tableHeading.${groupBy}`) }}
          </h2>

          <!-- phone: cards -->
          <ul class="flex flex-col gap-3 @3xl:hidden">
            <li
              v-for="row in rows"
              :key="row.key"
              class="flex flex-col gap-2 rounded-component border border-line bg-surface p-4 shadow-soft"
            >
              <h3 class="font-semibold wrap-break-word text-ink">
                {{ row.label }}
              </h3>
              <OPrice
                :value="rowTotal(row)"
                :unknown-label="t('reports.table.totalUnknown')"
              />
              <div
                class="h-2 overflow-hidden rounded-control bg-canvas"
                aria-hidden="true"
              >
                <div
                  class="h-full rounded-control bg-action"
                  :style="{ width: barWidth(row) }"
                />
              </div>
              <p class="text-xs text-muted">
                {{ t('reports.table.requests', { count: row.subOrdersCount }) }}<template v-if="row.withUnknownTotal">
                  · {{ t('reports.table.unknownCount', { count: row.withUnknownTotal }) }}
                </template>
              </p>
            </li>
          </ul>

          <!-- desktop: table -->
          <div class="hidden @3xl:block">
            <OTable
              :columns="columns"
              :rows="rows"
              :row-key="(row: SpendRow) => row.key"
              :caption="t('reports.table.caption', { group: t(`reports.groupBy.${groupBy}`) })"
            >
              <template #cell-label="{ row }">
                <span class="font-semibold wrap-break-word">{{ row.label }}</span>
              </template>
              <template #cell-confirmedTotal="{ row }">
                <div class="flex flex-col gap-1.5">
                  <OPrice
                    :value="rowTotal(row)"
                    :unknown-label="t('reports.table.totalUnknown')"
                  />
                  <div
                    class="h-2 overflow-hidden rounded-control bg-canvas"
                    aria-hidden="true"
                  >
                    <div
                      class="h-full rounded-control bg-action"
                      :style="{ width: barWidth(row) }"
                    />
                  </div>
                </div>
              </template>
              <template #cell-subOrdersCount="{ row }">
                <span class="tabular-nums">{{ row.subOrdersCount }}</span>
              </template>
              <template #cell-withUnknownTotal="{ row }">
                <OBadge
                  v-if="row.withUnknownTotal"
                  tone="warn"
                  icon="question"
                  size="sm"
                >
                  {{ row.withUnknownTotal }}
                </OBadge>
                <span
                  v-else
                  class="text-muted tabular-nums"
                >{{ row.withUnknownTotal }}</span>
              </template>
            </OTable>
          </div>
        </section>
      </template>
    </div>
  </div>
</template>
