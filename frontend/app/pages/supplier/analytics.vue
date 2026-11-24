<script setup lang="ts">
import type { AnalyticsPeriod, CafeCount, SupplierAnalytics } from '~/utils/api-types-analytics'
import {
  almatyToday,
  customPeriodProblem,
  dailySeries,
  DAILY_METRICS,
  funnelRows,
  isQuietPeriod,
  knownRevenue,
  MIN_PAIR_TOGETHER,
  PERIOD_PRESETS,
  periodForPreset,
  type DailyMetric,
  type PeriodPreset,
  type PeriodProblem,
} from '~/utils/analytics-view'
import { formatDateTime, formatMoney } from '~/utils/format'

/**
 * Статистика поставщика (D-40, docs/api/11-analytics.md): как кафе видят его в OptiBuy. Только агрегаты по себе:
 * кафе не называются, а число кафе меньше трёх скрыто сервером (`null` → «меньше 3»). Неизвестное не равно нулю:
 * выручка и средний запрос — только по строкам с известной ценой, и без данных это сказано словами.
 */
definePageMeta({ layout: 'supplier' })

const { t, locale } = useI18n()
useHead({ title: () => t('supplierCabinet.analytics.title') })

const api = useAnalyticsApi()
const organizationId = useSupplierOrganizationId()

const number = (value: number): string => new Intl.NumberFormat(locale.value).format(value)

/* ---------------------------------------------------------------- period */

const preset = ref<PeriodPreset>('30')
const customFrom = ref('')
const customTo = ref('')
const applied = ref<AnalyticsPeriod | null>(null)
const problem = ref<PeriodProblem | null>(null)

const period = computed<AnalyticsPeriod | null>(() =>
  preset.value === 'custom' ? applied.value : periodForPreset(preset.value, almatyToday()))

const presetOptions = computed(() => PERIOD_PRESETS.map(value => ({ value, label: t(`supplierCabinet.analytics.period.presets.${value}`) })))

const applyCustom = (): void => {
  problem.value = customPeriodProblem(customFrom.value, customTo.value, almatyToday())
  applied.value = problem.value === null ? { from: customFrom.value, to: customTo.value } : null
}

const data = useRemote<SupplierAnalytics>(
  () => api.supplierAnalytics(organizationId.value ?? '', period.value ?? undefined),
  [() => period.value?.from, () => period.value?.to],
  { enabled: () => organizationId.value !== null && period.value !== null },
)

/* ---------------------------------------------------------------- view */

const analytics = computed(() => data.data.value)
const quiet = computed(() => (analytics.value ? isQuietPeriod(analytics.value) : false))

const kpis = computed(() => {
  const a = analytics.value
  if (!a) {
    return []
  }
  const revenue = knownRevenue(a)
  const average = a.averageOrderKnown
  return [
    { key: 'profileViews', label: t('supplierCabinet.analytics.kpi.profileViews'), value: number(a.funnel.profileViews), icon: 'eye' as const },
    { key: 'offerViews', label: t('supplierCabinet.analytics.kpi.offerViews'), value: number(a.funnel.offerViews), icon: 'package' as const },
    { key: 'cartAdds', label: t('supplierCabinet.analytics.kpi.cartAdds'), value: number(a.funnel.cartAdds), icon: 'basket' as const },
    { key: 'orders', label: t('supplierCabinet.analytics.kpi.orders'), value: number(a.funnel.orders), icon: 'clipboard' as const },
    { key: 'confirmed', label: t('supplierCabinet.analytics.kpi.confirmed'), value: number(a.funnel.confirmedOrders), icon: 'checkcircle' as const },
    { key: 'revenue', label: t('supplierCabinet.analytics.kpi.revenue'), value: revenue ? formatMoney(revenue) : t('supplierCabinet.analytics.kpi.noData'), hint: t('supplierCabinet.analytics.kpi.revenueHint'), icon: 'file' as const },
    { key: 'average', label: t('supplierCabinet.analytics.kpi.average'), value: average ? formatMoney(average) : t('supplierCabinet.analytics.kpi.noData'), hint: t('supplierCabinet.analytics.kpi.averageHint'), icon: 'compare' as const },
  ]
})

const funnelItems = computed(() => funnelRows(analytics.value?.funnel ?? { profileViews: 0, offerViews: 0, cartAdds: 0, orders: 0, confirmedOrders: 0 }).map(row => ({
  label: t(`supplierCabinet.analytics.funnel.steps.${row.key}`),
  value: row.value,
  valueText: number(row.value),
  note: row.conversion === null ? undefined : t('supplierCabinet.analytics.funnel.conversion', { percent: new Intl.NumberFormat(locale.value, { maximumFractionDigits: 1 }).format(row.conversion) }),
})))

/** `null` is «меньше 3», never 0. */
const cafeValue = (count: CafeCount): string => (count === null ? t('supplierCabinet.analytics.cafes.hidden') : number(count))
const cafeHint = (count: CafeCount): string | undefined => (count === null ? t('supplierCabinet.analytics.cafes.hiddenHint') : undefined)
const cafeCards = computed(() => {
  const cafes = analytics.value?.cafes
  if (!cafes) {
    return []
  }
  return (['viewed', 'ordered', 'new', 'returning'] as const).map(key => ({
    key,
    label: t(`supplierCabinet.analytics.cafes.${key}`),
    value: cafeValue(cafes[key]),
    hint: cafeHint(cafes[key]),
  }))
})

const metric = ref<DailyMetric>('profileViews')
const metricOptions = computed(() => DAILY_METRICS.map(value => ({ value, label: t(`supplierCabinet.analytics.daily.metrics.${value}`) })))
const dailyItems = computed(() => dailySeries(analytics.value?.daily ?? [], metric.value))
const labelEvery = computed(() => Math.max(1, Math.ceil(dailyItems.value.length / 10)))

const topColumns = computed(() => [
  { key: 'name', label: t('supplierCabinet.analytics.top.name') },
  { key: 'orders', label: t('supplierCabinet.analytics.top.orders'), align: 'end' as const },
  { key: 'quantity', label: t('supplierCabinet.analytics.top.quantity'), align: 'end' as const },
  { key: 'revenue', label: t('supplierCabinet.analytics.top.revenue'), align: 'end' as const },
])
type TopOffer = SupplierAnalytics['topOffers'][number]
const quantityText = (offer: TopOffer): string =>
  `${new Intl.NumberFormat(locale.value, { maximumFractionDigits: 3 }).format(Number(offer.quantity))} ${offer.saleUnitName}`
/** A zero sum beside real requests means «prices unknown», not «no money». */
const offerRevenue = (offer: TopOffer): string => {
  const amount = Number(offer.revenueKnown.amount)
  return amount === 0 && offer.orders > 0 ? t('supplierCabinet.analytics.kpi.noData') : (formatMoney(offer.revenueKnown) ?? t('supplierCabinet.analytics.kpi.noData'))
}

const pairs = computed(() => (analytics.value?.pairs ?? []).filter(pair => pair.together >= MIN_PAIR_TOGETHER))
const rangeText = computed(() => (analytics.value
  ? t('supplierCabinet.analytics.period.range', { from: analytics.value.period.from, to: analytics.value.period.to })
  : ''))
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('supplierCabinet.analytics.title')"
      :description="$t('supplierCabinet.analytics.description')"
    />

    <!-- period -->
    <section
      class="mb-6 flex flex-col gap-3"
      :aria-label="$t('supplierCabinet.analytics.period.label')"
    >
      <div class="flex flex-wrap items-center gap-x-4 gap-y-2">
        <div class="max-w-full overflow-x-auto">
          <OSegmented
            v-model="preset"
            :options="presetOptions"
            :label="$t('supplierCabinet.analytics.period.label')"
          />
        </div>
        <p
          v-if="rangeText"
          class="text-sm text-muted tabular-nums"
        >
          {{ rangeText }}
        </p>
      </div>
      <form
        v-if="preset === 'custom'"
        class="flex flex-wrap items-start gap-3"
        @submit.prevent="applyCustom"
      >
        <OInput
          v-model="customFrom"
          type="date"
          :label="$t('supplierCabinet.analytics.period.from')"
          :invalid="problem !== null"
        />
        <OInput
          v-model="customTo"
          type="date"
          :label="$t('supplierCabinet.analytics.period.to')"
          :invalid="problem !== null"
        />
        <OButton
          type="submit"
          class="self-end"
        >
          {{ $t('supplierCabinet.analytics.period.apply') }}
        </OButton>
        <p
          v-if="problem"
          class="basis-full text-sm text-error"
          role="alert"
        >
          {{ $t(`supplierCabinet.analytics.period.problems.${problem}`) }}
        </p>
      </form>
    </section>

    <!-- not chosen yet (custom period without dates) -->
    <div v-if="period === null" />

    <!-- loading -->
    <div
      v-else-if="data.pending.value && !analytics"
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
      v-else-if="data.error.value && !analytics"
      tone="error"
      :title="$t('supplierCabinet.common.errorTitle')"
    >
      {{ $t('supplierCabinet.common.errorBody') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="data.refresh"
        >
          {{ $t('supplierCabinet.common.retry') }}
        </OButton>
      </template>
    </OAlert>

    <OEmptyState
      v-else-if="analytics && quiet"
      kind="no-data"
      icon="compare"
      :title="$t('supplierCabinet.analytics.empty.title')"
      :description="$t('supplierCabinet.analytics.empty.description')"
    />

    <div
      v-else-if="analytics"
      class="flex flex-col gap-8"
      :aria-busy="data.pending.value ? 'true' : undefined"
    >
      <!-- numbers of the period -->
      <section aria-labelledby="analytics-kpi">
        <h2
          id="analytics-kpi"
          class="mb-3 text-sm font-semibold text-ink"
        >
          {{ $t('supplierCabinet.analytics.kpi.title') }}
        </h2>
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
      </section>

      <!-- funnel -->
      <OCard
        as="section"
        aria-labelledby="analytics-funnel"
        padding="lg"
      >
        <h2
          id="analytics-funnel"
          class="font-display text-lg font-semibold text-ink"
        >
          {{ $t('supplierCabinet.analytics.funnel.title') }}
        </h2>
        <p class="text-sm text-muted">
          {{ $t('supplierCabinet.analytics.funnel.note') }}
        </p>
        <OBarList
          :items="funnelItems"
          :label="$t('supplierCabinet.analytics.funnel.title')"
        />
      </OCard>

      <!-- cafes: only counts, never names -->
      <section aria-labelledby="analytics-cafes">
        <h2
          id="analytics-cafes"
          class="mb-1 text-sm font-semibold text-ink"
        >
          {{ $t('supplierCabinet.analytics.cafes.title') }}
        </h2>
        <p class="mb-3 text-sm text-muted">
          {{ $t('supplierCabinet.analytics.cafes.note') }}
        </p>
        <div class="grid grid-cols-2 gap-4 @4xl:grid-cols-4">
          <OStatCard
            v-for="card in cafeCards"
            :key="card.key"
            :label="card.label"
            :value="card.value"
            :hint="card.hint"
            icon="user"
            :data-cafes="card.key"
          />
        </div>
      </section>

      <!-- trend -->
      <OCard
        as="section"
        aria-labelledby="analytics-daily"
        padding="lg"
      >
        <div class="flex flex-wrap items-center justify-between gap-3">
          <h2
            id="analytics-daily"
            class="font-display text-lg font-semibold text-ink"
          >
            {{ $t('supplierCabinet.analytics.daily.title') }}
          </h2>
          <div class="max-w-full overflow-x-auto">
            <OSegmented
              v-model="metric"
              :options="metricOptions"
              :label="$t('supplierCabinet.analytics.daily.metric')"
            />
          </div>
        </div>
        <OBarChart
          :items="dailyItems"
          :caption="$t(`supplierCabinet.analytics.daily.metrics.${metric}`)"
          :value-label="$t('supplierCabinet.analytics.daily.value')"
          :label-every="labelEvery"
        />
      </OCard>

      <!-- positions -->
      <section
        aria-labelledby="analytics-top"
        class="min-w-0"
      >
        <h2
          id="analytics-top"
          class="mb-3 text-sm font-semibold text-ink"
        >
          {{ $t('supplierCabinet.analytics.top.title') }}
        </h2>
        <OTable
          :columns="topColumns"
          :rows="analytics.topOffers"
          :row-key="(row: TopOffer) => row.offerId"
          :caption="$t('supplierCabinet.analytics.top.caption')"
        >
          <template #empty>
            {{ $t('supplierCabinet.analytics.top.empty') }}
          </template>
          <template #cell-name="{ row }">
            <span class="font-medium text-ink">{{ row.name }}</span>
            <span
              v-if="row.brand"
              class="text-muted"
            > · {{ row.brand }}</span>
          </template>
          <template #cell-orders="{ row }">
            <span class="tabular-nums">{{ number(row.orders) }}</span>
          </template>
          <template #cell-quantity="{ row }">
            <span class="tabular-nums">{{ quantityText(row) }}</span>
          </template>
          <template #cell-revenue="{ row }">
            <span class="tabular-nums">{{ offerRevenue(row) }}</span>
          </template>
        </OTable>
      </section>

      <!-- bought together -->
      <OCard
        as="section"
        aria-labelledby="analytics-pairs"
        padding="lg"
      >
        <h2
          id="analytics-pairs"
          class="font-display text-lg font-semibold text-ink"
        >
          {{ $t('supplierCabinet.analytics.pairs.title') }}
        </h2>
        <p class="text-sm text-muted">
          {{ $t('supplierCabinet.analytics.pairs.description') }}
        </p>
        <ul
          v-if="pairs.length > 0"
          class="divide-y divide-line"
        >
          <li
            v-for="pair in pairs"
            :key="`${pair.a.offerId}-${pair.b.offerId}`"
            class="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1 py-3 first:pt-0 last:pb-0"
          >
            <span class="min-w-0 text-sm font-medium text-ink">{{ pair.a.name }} + {{ pair.b.name }}</span>
            <span class="text-xs text-muted tabular-nums">{{ $t('supplierCabinet.analytics.pairs.together', { count: number(pair.together) }) }}</span>
          </li>
        </ul>
        <p
          v-else
          class="text-sm text-muted"
        >
          {{ $t('supplierCabinet.analytics.pairs.empty') }}
        </p>
      </OCard>

      <p class="text-xs text-muted">
        {{ $t('supplierCabinet.analytics.updatedAt', { date: formatDateTime(analytics.updatedAt) }) }}
      </p>
    </div>
  </div>
</template>
