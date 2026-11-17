<script setup lang="ts">
import type { ProcDeliveryCost, Variant } from '~/utils/api-types-procurement'
import { formatApiMoney, formatApiQuantity, type VariantDifference } from '~/utils/procurement-view'

/**
 * One calculated variant on the real API (C-07, C-08, T-02, T-06). Goods, delivery and the total
 * are shown as the server returned them: an unknown total (`null`) reads «Итог не подтверждён»
 * and the known sums stay labelled as known — an unknown delivery or price is never 0 or free.
 * `difference` is against an explicitly chosen baseline; there is no «экономия» without it.
 */
const props = withDefaults(defineProps<{
  variant: Variant
  /** Short name used in sentences: «A». */
  name: string
  /** Names of the cart items by id. */
  itemNames: Record<string, string>
  selected?: boolean
  selectable?: boolean
  difference?: VariantDifference | null
  differenceAgainst?: string
}>(), {
  selected: false,
  selectable: true,
  difference: null,
  differenceAgainst: '',
})

const emit = defineEmits<{ select: [id: string] }>()

const { t } = useI18n()
const titleId = useId()

const totalKnown = computed(() => props.variant.totals.total !== null)
const goodsPartial = computed(() => props.variant.parts.some(part => part.goodsTotal === null))
const deliveryUnknown = computed(() => props.variant.parts.filter(part => part.delivery.kind === 'UNKNOWN').length)
const allDeliveryFree = computed(() =>
  props.variant.parts.length > 0 && props.variant.parts.every(part => part.delivery.kind === 'FREE'))
/** A known sum of nothing is not «0 ₸»: with unpriced lines and no known price the sum is simply not known. */
const noKnownGoods = computed(() => goodsPartial.value && Number(props.variant.totals.goodsKnown.amount) === 0)
const overbuyCost = computed(() => {
  const cost = props.variant.totals.overbuyCost
  return cost && Number(cost.amount) > 0 ? cost : null
})
const goodsLabel = computed(() => (goodsPartial.value ? t('cart.variant.goodsKnown') : t('cart.variant.goods')))

const nameOf = (itemId: string): string => props.itemNames[itemId] ?? '—'

const deliveryText = (delivery: ProcDeliveryCost): string => {
  if (delivery.kind === 'KNOWN') {
    return formatApiMoney(delivery.cost) ?? t('cart.variant.deliveryUnknown.NOT_SPECIFIED')
  }
  if (delivery.kind === 'FREE') {
    return t('cart.variant.deliveryFree')
  }
  return t(`cart.variant.deliveryUnknown.${delivery.reason}`)
}

const select = () => {
  if (!props.selected) {
    emit('select', props.variant.id)
  }
}
</script>

<template>
  <OCard
    as="article"
    :variant="props.selected ? 'mint' : 'plain'"
    :class="props.selected && 'ring-2 ring-action'"
    :aria-labelledby="titleId"
    :data-selected="props.selected ? 'true' : undefined"
  >
    <template #header>
      <div class="min-w-0">
        <h3
          :id="titleId"
          class="font-display text-base font-semibold text-ink"
        >
          {{ t('cart.variant.title', { name: props.name }) }}
        </h3>
        <p class="mt-0.5 text-xs text-muted">
          {{ props.variant.strategies.map(strategy => t(`cart.variant.strategy.${strategy}`)).join(' · ') }}
        </p>
      </div>
      <OBadge
        tone="neutral"
        icon="store"
      >
        {{ t('cart.variant.suppliers', { count: props.variant.supplierCount }) }}
      </OBadge>
    </template>

    <div class="flex flex-col gap-1.5">
      <ODataStatus
        kind="result"
        :value="props.variant.preliminary || !totalKnown ? 'partial' : 'complete'"
      />
      <p
        v-if="props.variant.preliminary"
        class="text-xs leading-relaxed text-muted"
      >
        {{ t('cart.variant.preliminaryHint') }}
      </p>
    </div>

    <dl class="flex flex-col gap-2 text-sm">
      <div class="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1">
        <dt class="text-muted">
          {{ goodsLabel }}
        </dt>
        <dd
          v-if="!noKnownGoods"
          class="font-semibold text-ink tabular-nums"
        >
          {{ formatApiMoney(props.variant.totals.goodsKnown) }}
        </dd>
        <dd
          v-else
          class="text-sm text-warn"
        >
          {{ t('cart.variant.noKnownGoods') }}
        </dd>
      </div>
      <div class="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1">
        <dt class="text-muted">
          {{ t('cart.variant.delivery') }}
        </dt>
        <dd class="flex flex-wrap items-center justify-end gap-2">
          <span
            v-if="formatApiMoney(props.variant.totals.deliveryKnown) && Number(props.variant.totals.deliveryKnown.amount) > 0"
            class="font-semibold text-ink tabular-nums"
          >{{ formatApiMoney(props.variant.totals.deliveryKnown) }}</span>
          <span
            v-else-if="allDeliveryFree"
            class="text-sm font-semibold text-success"
          >{{ t('cart.variant.deliveryFree') }}</span>
          <OBadge
            v-if="deliveryUnknown > 0"
            tone="warn"
            icon="truck"
            size="sm"
          >
            {{ t('cart.variant.deliveryUnknownOf', { unknown: deliveryUnknown, total: props.variant.parts.length }) }}
          </OBadge>
        </dd>
      </div>
    </dl>

    <div class="flex flex-col gap-1.5 border-t border-dashed border-line-strong pt-3">
      <template v-if="props.variant.totals.total">
        <p class="text-xs text-muted">
          {{ t('cart.variant.totalConfirmed') }}
        </p>
        <OPrice
          :value="props.variant.totals.total"
          size="lg"
        />
      </template>
      <template v-else>
        <p>
          <OBadge
            tone="warn"
            icon="circlealert"
          >
            {{ t('money.unconfirmedTotal') }}
          </OBadge>
        </p>
        <p class="text-xs leading-relaxed text-muted">
          {{ t('cart.variant.knownHint') }}
        </p>
      </template>
      <p
        v-if="props.difference"
        class="flex flex-wrap items-center gap-x-1.5 text-sm text-ink"
      >
        <OIcon
          name="compare"
          :size="16"
          class="text-muted"
        />
        <span class="font-semibold">{{ t(`cart.variant.difference.${props.difference.direction}`, { amount: formatApiMoney(props.difference.amount), name: props.differenceAgainst }) }}</span>
        <span class="text-xs text-muted">{{ t('cart.variant.differenceBasis') }}</span>
      </p>
    </div>

    <div
      v-if="props.variant.unknownParts.length > 0"
      class="flex flex-col gap-1.5"
    >
      <p class="text-xs font-semibold text-muted">
        {{ t('cart.variant.unknownTitle') }}
      </p>
      <ul class="flex flex-wrap gap-1.5">
        <li
          v-for="part in props.variant.unknownParts"
          :key="part"
        >
          <OBadge
            tone="warn"
            icon="question"
            size="sm"
          >
            {{ t(`cart.variant.unknown.${part}`) }}
          </OBadge>
        </li>
      </ul>
    </div>

    <div
      v-if="props.variant.uncoveredItemIds.length > 0"
      class="flex flex-col gap-1"
    >
      <p class="text-xs font-semibold text-muted">
        {{ t('cart.variant.uncovered') }}
      </p>
      <p class="text-sm text-ink wrap-break-word">
        {{ props.variant.uncoveredItemIds.map(nameOf).join(', ') }}
      </p>
    </div>

    <div
      v-if="overbuyCost"
      class="flex flex-col gap-1"
    >
      <OBadge
        tone="warn"
        icon="package"
      >
        {{ t('cart.variant.overbuyCost', { cost: formatApiMoney(overbuyCost) }) }}
      </OBadge>
      <p class="text-xs text-muted">
        {{ t('cart.variant.overbuyIncluded') }}
      </p>
    </div>

    <OAccordion :items="[{ value: 'breakdown', title: t('cart.variant.breakdown') }]">
      <template #item-breakdown>
        <ul class="flex flex-col gap-4 text-ink">
          <li
            v-for="part in props.variant.parts"
            :key="part.supplier.id"
            class="flex flex-col gap-2"
          >
            <p class="flex flex-wrap items-center gap-x-2 gap-y-1 font-semibold">
              <span class="wrap-break-word">{{ part.supplier.name }}</span>
              <OBadge
                v-if="part.supplier.isMySupplier"
                tone="info"
                size="sm"
              >
                {{ t('cart.constraints.suppliers.mineTag') }}
              </OBadge>
              <OBadge
                v-if="part.supplier.isPrivateRecord"
                size="sm"
              >
                {{ t('cart.variant.privateRecord') }}
              </OBadge>
            </p>
            <ul class="flex flex-col gap-2">
              <li
                v-for="line in part.lines"
                :key="`${line.itemId}-${line.offerId}`"
                class="flex flex-col gap-1 rounded-field bg-canvas p-2.5"
              >
                <span class="font-medium wrap-break-word">{{ nameOf(line.itemId) }}</span>
                <span class="text-xs text-muted wrap-break-word">{{ line.offerSnapshot.title }}</span>
                <span class="text-xs text-muted">
                  {{ t('cart.variant.packs', {
                    packs: line.packs,
                    pack: line.offerSnapshot.pack.label ?? '',
                    bought: formatApiQuantity(line.purchasedQuantity),
                    needed: formatApiQuantity(line.neededQuantity),
                  }) }}
                </span>
                <span
                  v-if="line.overbuy"
                  class="flex flex-wrap items-center gap-1.5"
                >
                  <OBadge
                    tone="warn"
                    icon="package"
                    size="sm"
                  >
                    {{ line.overbuyCost
                      ? t('cart.variant.overbuyLineCost', { quantity: formatApiQuantity(line.overbuy), cost: formatApiMoney(line.overbuyCost) })
                      : t('cart.variant.overbuyLine', { quantity: formatApiQuantity(line.overbuy) }) }}
                  </OBadge>
                </span>
                <span
                  v-if="line.match.status !== 'EXACT'"
                  class="flex flex-col gap-0.5"
                >
                  <OBadge
                    tone="info"
                    icon="compare"
                    size="sm"
                    class="self-start"
                  >
                    {{ t(`cart.variant.match.${line.match.status}`) }}
                  </OBadge>
                  <span
                    v-for="diff in line.match.differences"
                    :key="diff.key"
                    class="text-xs text-muted"
                  >{{ diff.name }}: {{ diff.expected ?? '—' }} → {{ diff.actual ?? '—' }}</span>
                </span>
                <span class="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1">
                  <OPrice
                    :value="line.offerSnapshot.price.amount"
                    :basis="line.offerSnapshot.price.per === 'PACK' ? 'pack' : 'total'"
                    size="sm"
                  />
                  <span class="text-xs text-muted">
                    {{ t('cart.variant.lineTotal') }}:
                    <span
                      v-if="formatApiMoney(line.lineTotal)"
                      class="font-semibold text-ink tabular-nums"
                    >{{ formatApiMoney(line.lineTotal) }}</span>
                    <template v-else>{{ t('common.unknown') }}</template>
                  </span>
                </span>
              </li>
            </ul>
            <dl class="flex flex-col gap-1 text-sm">
              <div class="flex flex-wrap items-baseline justify-between gap-x-3">
                <dt class="text-muted">
                  {{ t('cart.variant.delivery') }}
                </dt>
                <dd :class="part.delivery.kind === 'UNKNOWN' ? 'text-warn' : 'font-semibold tabular-nums'">
                  {{ deliveryText(part.delivery) }}
                </dd>
              </div>
              <div
                v-if="part.minimumOrder.met !== 'YES' || part.minimumOrder.rule.kind === 'AMOUNT'"
                class="flex flex-wrap items-baseline justify-between gap-x-3"
              >
                <dt class="text-muted">
                  {{ t('cart.variant.minimumOrder') }}
                </dt>
                <dd class="text-right">
                  {{ t(`cart.variant.minimum.${part.minimumOrder.met}`) }}
                  <span
                    v-if="part.minimumOrder.shortfall"
                    class="tabular-nums"
                  >· {{ t('cart.variant.shortfall', { amount: formatApiMoney(part.minimumOrder.shortfall) }) }}</span>
                </dd>
              </div>
              <div class="flex flex-wrap items-baseline justify-between gap-x-3">
                <dt class="text-muted">
                  {{ t('cart.variant.partTotal') }}
                </dt>
                <dd>
                  <span
                    v-if="formatApiMoney(part.total)"
                    class="font-semibold tabular-nums"
                  >{{ formatApiMoney(part.total) }}</span>
                  <span
                    v-else
                    class="text-warn"
                  >{{ t('money.unconfirmedTotal') }}</span>
                </dd>
              </div>
            </dl>
          </li>
        </ul>
      </template>
    </OAccordion>

    <template
      v-if="props.selectable"
      #footer
    >
      <OButton
        :variant="props.selected ? 'primary' : 'secondary'"
        :icon-left="props.selected ? 'check' : undefined"
        :aria-pressed="props.selected"
        block
        @click="select"
      >
        {{ props.selected ? t('cart.variant.selected') : t('cart.variant.select') }}
      </OButton>
    </template>
  </OCard>
</template>
