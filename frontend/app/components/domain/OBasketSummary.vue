<script setup lang="ts">
import { formatMoney, formatQuantity } from '~/utils/format'
import type { PurchaseStatus } from '~/utils/status'
import { partsOverbuy, ruPluralForm, summarizeParts, type SupplierPart } from '~/utils/purchase-view'

/**
 * Purchase receipt (C-07, T-02, T-04): goods, delivery per supplier, the known total and whether
 * it is confirmed. Unknown delivery reads «Доставка не уточнена» — never 0 ₸, never «бесплатно»;
 * free delivery is shown only when it is confirmed. Positions without an offer (C-03) are counted
 * and stay out of the total. After changes (`recalculation_required`) the sums are those of the
 * previous calculation and the total is not presented as confirmed.
 * The primary action goes to slot `#action`.
 */
const props = withDefaults(defineProps<{
  parts: SupplierPart[]
  purchaseStatus: PurchaseStatus
  /** Positions without any offer: not part of the total (C-03). */
  unclosedCount?: number
  title?: string
  /** D-33: the totals are prices at the moment of checkout, not a calculation — no «Рассчитано» badge. */
  snapshot?: boolean
}>(), {
  unclosedCount: 0,
  snapshot: false,
  title: undefined,
})

defineSlots<{ action?: () => unknown }>()

const titleId = useId()

const totals = computed(() => summarizeParts(props.parts))
const overbuy = computed(() => partsOverbuy(props.parts))
const stale = computed(() => props.purchaseStatus === 'recalculation_required')
const confirmed = computed(() => totals.value.total.confirmed && props.unclosedCount === 0 && !stale.value)
const partialGoods = computed(() => totals.value.unpricedLines > 0)
const unclosedForm = computed(() => ruPluralForm(props.unclosedCount))
</script>

<template>
  <OCard
    as="section"
    variant="mint"
    radius="screen-card"
    :aria-labelledby="titleId"
  >
    <template #header>
      <h3
        :id="titleId"
        class="font-display text-base font-semibold text-ink"
      >
        {{ props.title ?? $t('purchase.basket.title') }}
      </h3>
      <ODataStatus
        v-if="!props.snapshot || stale"
        kind="purchase"
        :value="props.purchaseStatus"
      />
    </template>

    <p
      v-if="stale"
      class="flex items-start gap-2 text-sm leading-relaxed text-warn"
    >
      <OIcon
        name="refresh"
        :size="16"
        class="mt-0.5 shrink-0"
      />
      {{ $t('purchase.basket.staleHint') }}
    </p>

    <dl class="flex flex-col divide-y divide-line text-sm">
      <div class="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1 py-2">
        <dt class="text-muted">
          {{ partialGoods ? $t('purchase.basket.goodsPartial') : $t('purchase.basket.goods') }}
        </dt>
        <dd class="flex flex-wrap items-center justify-end gap-2">
          <OPrice
            :value="totals.goods"
            size="sm"
          />
          <OBadge
            v-if="partialGoods && totals.goods"
            tone="warn"
            icon="question"
            size="sm"
          >
            {{ $t('purchase.basket.unpricedLines', { count: totals.unpricedLines }) }}
          </OBadge>
        </dd>
      </div>
      <div
        v-for="part in props.parts"
        :key="part.supplierId"
        class="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1 py-2"
      >
        <dt class="text-muted">
          {{ $t('purchase.basket.delivery') }} · {{ part.supplierName }}
        </dt>
        <dd>
          <span
            v-if="part.delivery.status === 'free_confirmed'"
            class="text-sm font-semibold text-success"
          >{{ $t('purchase.delivery.free') }}</span>
          <span
            v-else-if="part.delivery.status === 'pickup'"
            class="text-sm font-semibold text-ink"
          >{{ $t('purchase.delivery.pickup') }}</span>
          <OPrice
            v-else
            :value="part.delivery.status === 'known' ? part.delivery.amount : null"
            :unknown-label="$t('money.unknownDelivery')"
            size="sm"
          />
        </dd>
      </div>
    </dl>

    <div class="flex flex-col gap-1.5 border-t border-dashed border-line-strong pt-3">
      <template v-if="confirmed">
        <p class="text-xs text-muted">
          {{ $t('purchase.basket.totalConfirmed') }}
        </p>
        <OPrice
          :value="totals.total.amount"
          size="lg"
        />
      </template>
      <template v-else>
        <p>
          <OBadge
            tone="warn"
            icon="circlealert"
          >
            {{ $t('money.unconfirmedTotal') }}
          </OBadge>
        </p>
        <p
          v-if="totals.total.amount"
          class="text-sm text-ink"
        >
          <span class="text-muted">{{ stale ? $t('purchase.basket.staleAmount') : $t('money.knownTotal') }}:</span>
          {{ ' ' }}<span class="font-semibold tabular-nums">{{ formatMoney(totals.total.amount) }}</span>
        </p>
        <p
          v-if="!totals.total.confirmed"
          class="text-xs leading-relaxed text-warn"
        >
          {{ $t('purchase.basket.unconfirmedWarning') }}
        </p>
      </template>
    </div>

    <p v-if="props.unclosedCount > 0">
      <OBadge
        tone="warn"
        icon="alert"
      >
        {{ $t(`purchase.basket.unclosed.${unclosedForm}`, { count: props.unclosedCount }) }}
      </OBadge>
    </p>

    <ul
      v-if="overbuy.length > 0"
      class="flex flex-col gap-1.5"
    >
      <li
        v-for="item in overbuy"
        :key="item.lineId"
        class="flex flex-wrap items-center gap-x-2 gap-y-1"
      >
        <OBadge
          tone="warn"
          icon="package"
        >
          {{ item.cost
            ? $t('purchase.overbuy.withCost', { quantity: formatQuantity(item.quantity, item.unit), cost: formatMoney(item.cost) })
            : $t('purchase.overbuy.label', { quantity: formatQuantity(item.quantity, item.unit) }) }}
        </OBadge>
        <span
          v-if="overbuy.length > 1"
          class="text-xs text-muted"
        >{{ item.product }}</span>
      </li>
    </ul>

    <div
      v-if="$slots.action"
      class="flex flex-wrap items-center gap-2"
    >
      <slot name="action" />
    </div>

    <p class="text-xs text-muted">
      {{ $t('purchase.basket.notAnOrder') }}
    </p>
  </OCard>
</template>
