<script setup lang="ts">
import type { Cart, CheckoutPlan } from '~/utils/api-types-procurement'
import { deliveryView, formatApiMoney, minimumView, planDifference, planReplacements, toMoneyValue } from '~/utils/cart-view'
import { productDisplayName } from '~/utils/product-name'

/**
 * A checkout plan (D-33): «Как в корзине» or «Меньше доставок». Shows the number of deliveries, goods,
 * delivery and total, the difference against «Как в корзине» (never called «экономия») and, for the
 * second plan, every replacement «Товар: Поставщик А → Поставщик Б, цена». The user chooses; the server
 * replaces nothing by itself. The whole card is one radio-like choice.
 */
const props = defineProps<{
  plan: CheckoutPlan
  cart: Cart | null
  selected: boolean
}>()

const emit = defineEmits<{ select: [] }>()

const titleId = useId()
const difference = computed(() => planDifference(props.plan))
const replacements = computed(() => planReplacements(props.plan, props.cart))
const differenceText = computed(() => (difference.value ? formatApiMoney(difference.value.amount) : null))
const unknownDeliveries = computed(() => props.plan.parts.filter(part => deliveryView(part.delivery).kind === 'unknown').length)
</script>

<template>
  <OCard
    as="section"
    :variant="props.selected ? 'mint' : 'plain'"
    radius="screen-card"
    :class="props.selected ? 'ring-2 ring-action' : ''"
    :aria-labelledby="titleId"
  >
    <div class="flex flex-wrap items-start justify-between gap-2">
      <div class="min-w-0">
        <h3
          :id="titleId"
          class="font-display text-base font-semibold text-ink"
        >
          {{ props.plan.kind === 'AS_IS' ? $t('checkout.plan.asIs') : $t('checkout.plan.fewer') }}
        </h3>
        <p class="mt-0.5 text-xs text-muted">
          {{ props.plan.kind === 'AS_IS' ? $t('checkout.plan.asIsHint') : $t('checkout.plan.fewerHint') }}
        </p>
      </div>
      <OBadge
        v-if="props.selected"
        tone="success"
        icon="checkcircle"
      >
        {{ $t('checkout.plan.chosen') }}
      </OBadge>
    </div>

    <dl class="grid grid-cols-2 gap-x-4 gap-y-2 text-sm @3xl:grid-cols-4">
      <div>
        <dt class="text-xs text-muted">
          {{ $t('checkout.plan.deliveries') }}
        </dt>
        <dd class="font-display text-lg font-semibold text-ink tabular-nums">
          {{ props.plan.deliveriesCount }}
        </dd>
      </div>
      <div>
        <dt class="text-xs text-muted">
          {{ $t('cart.summary.goods') }}
        </dt>
        <dd>
          <OPrice
            :value="toMoneyValue(props.plan.totals.goodsKnown)"
            size="sm"
          />
        </dd>
      </div>
      <div>
        <dt class="text-xs text-muted">
          {{ $t('cart.summary.delivery') }}
        </dt>
        <dd class="flex flex-wrap items-center gap-1.5">
          <OPrice
            :value="toMoneyValue(props.plan.totals.deliveryKnown)"
            size="sm"
          />
          <OBadge
            v-if="unknownDeliveries > 0"
            tone="warn"
            icon="question"
            size="sm"
          >
            {{ $t('cart.summary.unknownDeliveries', { count: unknownDeliveries }) }}
          </OBadge>
        </dd>
      </div>
      <div>
        <dt class="text-xs text-muted">
          {{ $t('cart.summary.total') }}
        </dt>
        <dd>
          <OPrice
            :value="toMoneyValue(props.plan.totals.total)"
            size="md"
            :unknown-label="$t('money.unconfirmedTotal')"
          />
        </dd>
      </div>
    </dl>

    <p
      v-if="props.plan.kind === 'FEWER_DELIVERIES'"
      class="text-sm text-ink"
    >
      <template v-if="difference && differenceText">
        <span class="text-muted">{{ $t('checkout.plan.difference') }}:</span>
        <span class="ms-1 font-semibold">{{ difference.direction === 'same' ? $t('checkout.plan.same') : $t(`checkout.plan.${difference.direction}`, { amount: differenceText }) }}</span>
      </template>
      <OBadge
        v-else
        tone="warn"
        icon="question"
        size="sm"
      >
        {{ $t('checkout.plan.differenceUnknown') }}
      </OBadge>
    </p>

    <section
      v-if="replacements.length > 0"
      class="flex flex-col gap-1.5"
    >
      <h4 class="text-xs font-semibold tracking-wide text-muted uppercase">
        {{ $t('checkout.plan.replacements', { count: props.plan.replacements }) }}
      </h4>
      <ul class="flex flex-col gap-1.5 text-sm">
        <li
          v-for="(row, index) in replacements"
          :key="index"
          class="flex flex-wrap items-baseline gap-x-1.5"
        >
          <span class="font-semibold text-ink">{{ productDisplayName(row.name, row.brand) }}:</span>
          <span class="text-muted">{{ row.from ?? $t('checkout.plan.otherSupplier') }}</span>
          <OIcon
            name="arrow"
            :size="14"
            aria-hidden="true"
          />
          <span class="text-ink">{{ row.to }},</span>
          <OPrice
            :value="toMoneyValue(row.unitPrice)"
            size="sm"
            :unknown-label="$t('catalogPages.common.priceUnknown')"
          />
        </li>
      </ul>
    </section>

    <ul class="flex flex-col gap-1.5 text-sm">
      <li
        v-for="part in props.plan.parts"
        :key="part.supplier.id"
        class="flex flex-wrap items-baseline justify-between gap-x-3"
      >
        <span class="text-ink">{{ part.supplier.name }}</span>
        <span class="flex items-center gap-2 text-xs text-muted">
          {{ $t('checkout.plan.linesOf', { count: part.lines.length }) }}
          <OBadge
            v-if="minimumView(part.minimumOrder).kind === 'short'"
            tone="warn"
            icon="circlealert"
            size="sm"
          >
            {{ $t('checkout.plan.minimumShort') }}
          </OBadge>
        </span>
      </li>
    </ul>

    <template #footer>
      <OButton
        :variant="props.selected ? 'primary' : 'secondary'"
        :icon-left="props.selected ? 'check' : undefined"
        :aria-pressed="props.selected"
        @click="emit('select')"
      >
        {{ props.selected ? $t('checkout.plan.chosen') : $t('checkout.plan.choose') }}
      </OButton>
    </template>
  </OCard>
</template>
