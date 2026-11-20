<script setup lang="ts">
import type { PlanTotals } from '~/utils/api-types-procurement'
import { toMoneyValue } from '~/utils/cart-view'

/**
 * Totals of the cart or of a checkout plan (D-33): goods and delivery are shown apart and the total is
 * complete only when the server returned one. A known part of an unknown total is labelled «известная
 * часть» — an unknown delivery or price is never added as 0. Actions go to the `action` slot.
 */
const props = withDefaults(defineProps<{
  totals: Pick<PlanTotals, 'goodsKnown' | 'deliveryKnown' | 'total'>
  linesCount?: number
  deliveriesCount: number
  /** Suppliers whose delivery cost is not clarified. */
  unknownDeliveries?: number
  title?: string
}>(), { linesCount: undefined, unknownDeliveries: 0, title: undefined })

defineSlots<{ action?: () => unknown }>()

const titleId = useId()
const complete = computed(() => props.totals.total !== null)
</script>

<template>
  <OCard
    as="section"
    variant="mint"
    radius="screen-card"
    :aria-labelledby="titleId"
  >
    <h2
      :id="titleId"
      class="font-display text-base font-semibold text-ink"
    >
      {{ props.title ?? $t('cart.summary.title') }}
    </h2>
    <dl class="flex flex-col divide-y divide-line text-sm">
      <div
        v-if="props.linesCount !== undefined"
        class="flex items-baseline justify-between gap-3 py-2"
      >
        <dt class="text-muted">
          {{ $t('cart.summary.lines') }}
        </dt>
        <dd class="font-semibold text-ink tabular-nums">
          {{ props.linesCount }}
        </dd>
      </div>
      <div class="flex items-baseline justify-between gap-3 py-2">
        <dt class="text-muted">
          {{ $t('cart.summary.deliveries') }}
        </dt>
        <dd class="font-semibold text-ink tabular-nums">
          {{ props.deliveriesCount }}
        </dd>
      </div>
      <div class="flex items-baseline justify-between gap-3 py-2">
        <dt class="text-muted">
          {{ $t('cart.summary.goods') }}
        </dt>
        <dd>
          <OPrice
            :value="toMoneyValue(props.totals.goodsKnown)"
            size="sm"
          />
        </dd>
      </div>
      <div class="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1 py-2">
        <dt class="text-muted">
          {{ $t('cart.summary.delivery') }}
        </dt>
        <dd class="flex flex-wrap items-center justify-end gap-2">
          <OPrice
            :value="toMoneyValue(props.totals.deliveryKnown)"
            size="sm"
          />
          <OBadge
            v-if="props.unknownDeliveries > 0"
            tone="warn"
            icon="question"
            size="sm"
          >
            {{ $t('cart.summary.unknownDeliveries', { count: props.unknownDeliveries }) }}
          </OBadge>
        </dd>
      </div>
    </dl>

    <div class="flex flex-col gap-1.5 border-t border-dashed border-line-strong pt-3">
      <template v-if="complete">
        <p class="text-xs text-muted">
          {{ $t('cart.summary.total') }}
        </p>
        <OPrice
          :value="toMoneyValue(props.totals.total)"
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
        <p class="text-sm text-ink">
          <span class="text-muted">{{ $t('money.knownTotal') }}:</span>
          <span class="ms-1 font-semibold tabular-nums">
            <OPrice
              :value="{ amount: (Number(props.totals.goodsKnown.amount) + Number(props.totals.deliveryKnown.amount)).toFixed(2), currency: props.totals.goodsKnown.currency }"
              size="sm"
            />
          </span>
        </p>
        <p class="text-xs leading-relaxed text-warn">
          {{ $t('cart.summary.unknownNote') }}
        </p>
      </template>
    </div>

    <div
      v-if="$slots.action"
      class="flex flex-col gap-2"
    >
      <slot name="action" />
    </div>
  </OCard>
</template>
