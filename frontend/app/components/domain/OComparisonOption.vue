<script setup lang="ts">
import { formatMoney, formatQuantity } from '~/utils/format'
import {
  boughtQuantity,
  effectiveCompleteness,
  lineCost,
  partsOverbuy,
  ruPluralForm,
  summarizeParts,
  type ComparisonOption,
  type DeliveryCost,
  type OptionDifference,
} from '~/utils/purchase-view'

/**
 * One calculated variant (C-07, C-08, T-06). Goods, delivery and the known total are shown
 * separately. A total with any unknown or unconfirmed part reads «Итог не подтверждён» and the
 * known sum is labelled as such — an unknown delivery is never added as 0 or shown as free.
 * `difference` compares with an explicitly chosen variant; there is no «экономия» without it.
 * Emits `select` with the option id; the parent owns the selection.
 */
const props = withDefaults(defineProps<{
  option: ComparisonOption
  selected?: boolean
  /** Show the «Выбрать вариант» button. */
  selectable?: boolean
  difference?: OptionDifference | null
}>(), {
  selected: false,
  selectable: true,
  difference: null,
})

const emit = defineEmits<{ select: [id: string] }>()

const titleId = useId()

const totals = computed(() => summarizeParts(props.option.parts))
const completeness = computed(() => effectiveCompleteness(props.option))
const overbuy = computed(() => partsOverbuy(props.option.parts))
const suppliersForm = computed(() => ruPluralForm(props.option.parts.length))
const partialGoods = computed(() => totals.value.unpricedLines > 0)

const differenceKey = {
  higher: 'purchase.option.differenceHigher',
  lower: 'purchase.option.differenceLower',
  same: 'purchase.option.differenceSame',
} as const

const deliveryAmountOf = (delivery: DeliveryCost) => (delivery.status === 'known' ? delivery.amount : null)

const select = () => {
  if (!props.selected) {
    emit('select', props.option.id)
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
          {{ $t('purchase.option.title', { name: props.option.name }) }}
        </h3>
        <p
          v-if="props.option.strategy"
          class="mt-0.5 text-xs text-muted"
        >
          {{ $t(`purchase.strategy.${props.option.strategy}`) }}
        </p>
      </div>
      <OBadge
        tone="neutral"
        icon="store"
      >
        {{ $t(`purchase.option.suppliers.${suppliersForm}`, { count: props.option.parts.length }) }}
      </OBadge>
    </template>

    <div class="flex flex-col gap-1.5">
      <ODataStatus
        kind="result"
        :value="completeness"
      />
      <p
        v-if="completeness === 'partial'"
        class="text-xs leading-relaxed text-muted"
      >
        {{ $t('purchase.option.preliminaryHint') }}
      </p>
    </div>

    <dl class="flex flex-col gap-2 text-sm">
      <div class="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1">
        <dt class="text-muted">
          {{ partialGoods ? $t('purchase.option.goodsPartial') : $t('purchase.option.goods') }}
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
            {{ $t('purchase.option.unpricedLines', { count: totals.unpricedLines }) }}
          </OBadge>
        </dd>
      </div>
      <div class="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1">
        <dt class="text-muted">
          {{ $t('purchase.option.delivery') }}
        </dt>
        <dd class="flex flex-wrap items-center justify-end gap-2">
          <OPrice
            v-if="totals.deliveryAmount"
            :value="totals.deliveryAmount"
            size="sm"
          />
          <span
            v-else-if="totals.unknownDeliveries === 0"
            class="text-sm font-semibold text-success"
          >{{ $t('purchase.delivery.free') }}</span>
          <OBadge
            v-if="totals.unknownDeliveries > 0"
            tone="warn"
            icon="truck"
            size="sm"
          >
            {{ props.option.parts.length === 1
              ? $t('money.unknownDelivery')
              : $t('purchase.option.deliveryUnknownOf', { unknown: totals.unknownDeliveries, total: props.option.parts.length }) }}
          </OBadge>
        </dd>
      </div>
    </dl>

    <div class="flex flex-col gap-1.5 border-t border-dashed border-line-strong pt-3">
      <template v-if="totals.total.confirmed">
        <p class="text-xs text-muted">
          {{ $t('purchase.option.totalConfirmed') }}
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
          <span class="text-muted">{{ $t('purchase.option.knownAmount') }}:</span>
          {{ ' ' }}<span class="font-semibold tabular-nums">{{ formatMoney(totals.total.amount) }}</span>
        </p>
        <p class="text-xs leading-relaxed text-muted">
          {{ $t('purchase.option.knownAmountHint') }}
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
        <span class="font-semibold">{{ $t(differenceKey[props.difference.direction], { amount: formatMoney(props.difference.amount), name: props.difference.against }) }}</span>
        <span class="text-xs text-muted">{{ $t('purchase.option.differenceBasis') }}</span>
      </p>
    </div>

    <div
      v-if="overbuy.length > 0"
      class="flex flex-col gap-1.5"
    >
      <ul class="flex flex-col gap-1.5">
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
      <p class="text-xs text-muted">
        {{ $t('purchase.overbuy.included') }}
      </p>
    </div>

    <OAccordion
      :items="[{ value: 'breakdown', title: $t('purchase.option.breakdown') }]"
    >
      <template #item-breakdown>
        <ul class="flex flex-col gap-4 text-ink">
          <li
            v-for="part in props.option.parts"
            :key="part.supplierId"
            class="flex flex-col gap-2"
          >
            <p class="font-semibold">
              {{ part.supplierName }}
            </p>
            <ul class="flex flex-col gap-2">
              <li
                v-for="line in part.lines"
                :key="line.id"
                class="flex flex-col gap-0.5 rounded-field bg-canvas p-2.5"
              >
                <span class="font-medium">{{ line.product }}</span>
                <span class="text-xs text-muted">
                  {{ $t('purchase.option.packs', { packs: line.packs, pack: line.packLabel, quantity: formatQuantity(boughtQuantity(line), line.unit) }) }}
                </span>
                <span class="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1">
                  <OPrice
                    :value="line.packPrice"
                    basis="pack"
                    size="sm"
                  />
                  <span class="text-xs text-muted">
                    {{ $t('purchase.option.lineCost') }}:
                    <span
                      v-if="formatMoney(lineCost(line))"
                      class="font-semibold text-ink tabular-nums"
                    >{{ formatMoney(lineCost(line)) }}</span>
                    <template v-else>{{ $t('common.unknown') }}</template>
                  </span>
                </span>
              </li>
            </ul>
            <p class="flex flex-wrap items-center gap-x-2 gap-y-1">
              <ODataStatus
                kind="delivery"
                :value="part.delivery.status"
                size="sm"
              />
              <span
                v-if="formatMoney(deliveryAmountOf(part.delivery))"
                class="text-sm font-semibold tabular-nums"
              >{{ formatMoney(deliveryAmountOf(part.delivery)) }}</span>
            </p>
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
        {{ props.selected ? $t('purchase.option.selected') : $t('purchase.option.select') }}
      </OButton>
    </template>
  </OCard>
</template>
