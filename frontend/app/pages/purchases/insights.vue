<script setup lang="ts">
import type { CafeYearInsights } from '~/utils/api-types-analytics'
import {
  almatyToday,
  areaRows,
  currentYearOf,
  isEmptyYear,
  knownSpent,
  newestOpenYear,
  pickupPercent,
  splitMinutes,
  yearOptions,
} from '~/utils/analytics-view'
import { formatMoney } from '~/utils/format'

/**
 * Итоги года кафе (D-40, docs/api/11-analytics.md): сколько закупок, у кого и сколько времени это заняло.
 * Данные организации (видят участники с доступом к закупкам); от переключателя «Анонимная статистика» не зависят.
 * Неизвестное не равно нулю: нет данных — «нет данных», а сумма без известных цен не показывается как 0.
 */
definePageMeta({ layout: 'cafe' })

const { t, locale } = useI18n()
useHead({ title: () => t('purchasePages.insights.title') })

const session = useSession()
const api = useAnalyticsApi()

const organizationId = computed(() => {
  const active = session.activeMembership.value
  return active?.organizationType === 'CAFE' ? active.organizationId : null
})

const today = almatyToday()
const thisYear = currentYearOf(today)
/** D-40: the current year is not shown before 1 December; until then the newest year is the previous one. */
const openYear = newestOpenYear(today)
const yearNotOver = openYear < thisYear
const year = ref(String(openYear))
const yearChoices = yearOptions(openYear).map(value => ({ value: String(value), label: String(value) }))

const data = useRemote<CafeYearInsights>(
  () => api.cafeInsights(organizationId.value ?? '', Number(year.value)),
  [year, organizationId],
  { enabled: () => organizationId.value !== null },
)

const insights = computed(() => data.data.value)
const empty = computed(() => (insights.value ? isEmptyYear(insights.value) : false))

const number = (value: number): string => new Intl.NumberFormat(locale.value).format(value)
const noData = computed(() => t('purchasePages.insights.kpi.noData'))

/** Minutes as «2 ч 05 мин»; `null` (no data) is «нет данных», a real 0 is «0 мин». */
const durationText = (minutes: number | null): string => {
  const parts = splitMinutes(minutes)
  if (!parts) {
    return noData.value
  }
  return parts.hours > 0
    ? t('purchasePages.insights.time.hoursMinutes', { hours: parts.hours, minutes: parts.minutes })
    : t('purchasePages.insights.time.minutes', { minutes: parts.minutes })
}

const kpis = computed(() => {
  const i = insights.value
  if (!i) {
    return []
  }
  const spent = knownSpent(i)
  const pickup = pickupPercent(i.pickupShare)
  return [
    { key: 'purchases', label: t('purchasePages.insights.kpi.purchases'), value: number(i.purchases), icon: 'clipboard' as const },
    { key: 'subOrders', label: t('purchasePages.insights.kpi.subOrders'), value: number(i.subOrders), icon: 'file' as const },
    { key: 'suppliers', label: t('purchasePages.insights.kpi.suppliers'), value: number(i.suppliersUsed), icon: 'store' as const },
    { key: 'spent', label: t('purchasePages.insights.kpi.spent'), value: spent ? formatMoney(spent) : noData.value, hint: t('purchasePages.insights.kpi.spentHint'), icon: 'basket' as const },
    { key: 'median', label: t('purchasePages.insights.kpi.median'), value: durationText(i.medianPurchaseMinutes), hint: t('purchasePages.insights.kpi.medianHint'), icon: 'clock' as const },
    { key: 'active', label: t('purchasePages.insights.kpi.active'), value: durationText(i.activeMinutes), hint: t('purchasePages.insights.kpi.activeHint'), icon: 'clock' as const },
    { key: 'perPurchase', label: t('purchasePages.insights.kpi.perPurchase'), value: durationText(i.averageActiveMinutesPerPurchase), icon: 'clock' as const },
    { key: 'pickup', label: t('purchasePages.insights.kpi.pickup'), value: pickup === null ? noData.value : t('purchasePages.insights.pickupValue', { percent: pickup }), hint: t('purchasePages.insights.kpi.pickupHint'), icon: 'pin' as const },
  ]
})

const areas = computed(() => areaRows(insights.value?.activeMinutesByArea ?? []).map(row => ({
  label: t(`purchasePages.insights.areas.names.${row.area}`),
  value: row.minutes,
  valueText: durationText(row.minutes),
  note: t('purchasePages.insights.areas.share', { percent: row.share }),
})))

const months = computed(() => {
  const formatter = new Intl.DateTimeFormat(locale.value, { month: 'short', timeZone: 'UTC' })
  return (insights.value?.byMonth ?? []).map(item => ({
    label: formatter.format(new Date(Date.UTC(2026, item.month - 1, 1))),
    value: item.purchases,
    valueText: number(item.purchases),
  }))
})

type TopProduct = CafeYearInsights['topProducts'][number]
type TopSupplier = CafeYearInsights['topSuppliers'][number]
const productColumns = computed(() => [
  { key: 'name', label: t('purchasePages.insights.products.name') },
  { key: 'times', label: t('purchasePages.insights.products.times'), align: 'end' as const },
])
const supplierColumns = computed(() => [
  { key: 'name', label: t('purchasePages.insights.suppliers.name') },
  { key: 'subOrders', label: t('purchasePages.insights.suppliers.subOrders'), align: 'end' as const },
  { key: 'spent', label: t('purchasePages.insights.suppliers.spent'), align: 'end' as const },
])
const supplierSpent = (supplier: TopSupplier): string => {
  const amount = Number(supplier.spentKnown.amount)
  return amount === 0 && supplier.subOrders > 0 ? t('purchasePages.insights.suppliers.unknownSum') : (formatMoney(supplier.spentKnown) ?? t('purchasePages.insights.suppliers.unknownSum'))
}
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('purchasePages.insights.title')"
      :description="$t('purchasePages.insights.description')"
      :back="{ to: '/purchases', label: $t('purchasePages.insights.back') }"
    />

    <OAlert
      v-if="yearNotOver"
      tone="info"
      class="mb-4"
      :title="$t('purchasePages.insights.notYet.title', { year: thisYear })"
      data-insights-not-yet
    >
      {{ $t('purchasePages.insights.notYet.text') }}
    </OAlert>
    <div class="mb-6 flex flex-wrap items-center gap-3">
      <OSegmented
        v-model="year"
        :options="yearChoices"
        :label="$t('purchasePages.insights.year')"
      />
    </div>

    <div
      v-if="data.pending.value && !insights"
      class="grid grid-cols-1 gap-6"
      aria-busy="true"
    >
      <div class="grid grid-cols-2 gap-4 @4xl:grid-cols-4">
        <OSkeleton
          v-for="index in 4"
          :key="index"
          shape="block"
          height="7rem"
        />
      </div>
      <OSkeleton
        shape="block"
        height="12rem"
      />
      <p
        class="sr-only"
        role="status"
      >
        {{ $t('common.loading') }}
      </p>
    </div>

    <OAlert
      v-else-if="data.error.value && !insights"
      tone="error"
      :title="$t('purchasePages.list.error.title')"
    >
      {{ $t('purchasePages.list.error.text') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="data.refresh"
        >
          {{ $t('purchasePages.retry') }}
        </OButton>
      </template>
    </OAlert>

    <OEmptyState
      v-else-if="insights && empty"
      kind="no-data"
      icon="clipboard"
      :title="$t('purchasePages.insights.empty.title', { year })"
      :description="$t('purchasePages.insights.empty.description')"
    />

    <div
      v-else-if="insights"
      class="flex flex-col gap-8"
      :aria-busy="data.pending.value ? 'true' : undefined"
    >
      <div class="grid grid-cols-2 gap-4 @4xl:grid-cols-4">
        <OStatCard
          v-for="card in kpis"
          :key="card.key"
          :label="card.label"
          :value="card.value"
          :hint="card.hint"
          :icon="card.icon"
          :data-kpi="card.key"
        />
      </div>

      <OCard
        as="section"
        aria-labelledby="insights-areas"
        padding="lg"
      >
        <h2
          id="insights-areas"
          class="font-display text-lg font-semibold text-ink"
        >
          {{ $t('purchasePages.insights.areas.title') }}
        </h2>
        <OBarList
          v-if="areas.length > 0"
          :items="areas"
          :label="$t('purchasePages.insights.areas.caption')"
        />
        <p
          v-else
          class="text-sm text-muted"
        >
          {{ $t('purchasePages.insights.areas.empty') }}
        </p>
      </OCard>

      <OCard
        as="section"
        aria-labelledby="insights-months"
        padding="lg"
      >
        <h2
          id="insights-months"
          class="font-display text-lg font-semibold text-ink"
        >
          {{ $t('purchasePages.insights.months.title') }}
        </h2>
        <OBarChart
          :items="months"
          :caption="$t('purchasePages.insights.months.title')"
          :value-label="$t('purchasePages.insights.months.purchases')"
        />
      </OCard>

      <div class="grid grid-cols-[minmax(0,1fr)] gap-8 @3xl:grid-cols-2">
        <section aria-labelledby="insights-products">
          <h2
            id="insights-products"
            class="mb-3 text-sm font-semibold text-ink"
          >
            {{ $t('purchasePages.insights.products.title') }}
          </h2>
          <OTable
            :columns="productColumns"
            :rows="insights.topProducts"
            :row-key="(row: TopProduct) => `${row.productId ?? ''}-${row.name}-${row.brand ?? ''}`"
            :caption="$t('purchasePages.insights.products.caption')"
          >
            <template #empty>
              {{ $t('purchasePages.insights.products.empty') }}
            </template>
            <template #cell-name="{ row }">
              <span class="font-medium text-ink">{{ row.name }}</span>
              <span
                v-if="row.brand"
                class="text-muted"
              > · {{ row.brand }}</span>
            </template>
            <template #cell-times="{ row }">
              <span class="tabular-nums">{{ number(row.times) }}</span>
            </template>
          </OTable>
        </section>

        <section aria-labelledby="insights-suppliers">
          <h2
            id="insights-suppliers"
            class="mb-3 text-sm font-semibold text-ink"
          >
            {{ $t('purchasePages.insights.suppliers.title') }}
          </h2>
          <OTable
            :columns="supplierColumns"
            :rows="insights.topSuppliers"
            :row-key="(row: TopSupplier) => row.supplierId"
            :caption="$t('purchasePages.insights.suppliers.caption')"
          >
            <template #empty>
              {{ $t('purchasePages.insights.suppliers.empty') }}
            </template>
            <template #cell-name="{ row }">
              <span class="font-medium text-ink">{{ row.name }}</span>
            </template>
            <template #cell-subOrders="{ row }">
              <span class="tabular-nums">{{ number(row.subOrders) }}</span>
            </template>
            <template #cell-spent="{ row }">
              <span class="tabular-nums">{{ supplierSpent(row) }}</span>
            </template>
          </OTable>
        </section>
      </div>

      <p class="max-w-3xl text-xs text-muted">
        {{ $t('purchasePages.insights.note') }}
      </p>
    </div>
  </div>
</template>
