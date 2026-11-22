<script setup lang="ts">
import type { Cart, CheckoutPlan } from '~/utils/api-types-procurement'
import { deliveryView, formatApiMoney, minimumView, planDifference, toMoneyValue } from '~/utils/cart-view'
import { changeRows, overbuyRows, planKey, uniqueReasons } from '~/utils/checkout-view'

/**
 * A checkout plan (D-35): «Как в корзине», «Дешевле всего», «Меньше поставщиков» or «Только мои поставщики», calculated by the
 * server. Shows deliveries, goods, delivery and total (an unconfirmed total says so: it needs clarification), the
 * difference against «Как в корзине» (never called «экономия»), what the plan changed (another supplier / pack /
 * an alternative product), every line that buys more than needed, why each supplier was chosen, what to clarify and
 * which suppliers did not take part. A plan without a valid combination says «Нет допустимого варианта» and why, per
 * line. The user chooses; the server replaces nothing by itself. The whole card is one radio-like choice.
 */
const props = withDefaults(defineProps<{
  plan: CheckoutPlan
  cart: Cart | null
  selected: boolean
  recommended?: boolean
  /** The calculation is stale: nothing can be chosen until it is recalculated. */
  disabled?: boolean
}>(), { recommended: false, disabled: false })

const emit = defineEmits<{ select: [] }>()

const titleId = useId()
const key = computed(() => planKey(props.plan.kind))
const difference = computed(() => planDifference(props.plan))
const differenceText = computed(() => (difference.value ? formatApiMoney(difference.value.amount) : null))
const changes = computed(() => changeRows(props.plan, props.cart))
const overbuys = computed(() => overbuyRows(props.plan))
const unknownDeliveries = computed(() => props.plan.parts.filter(part => deliveryView(part.delivery).kind === 'unknown').length)
const pickups = computed(() => props.plan.parts.filter(part => deliveryView(part.delivery).kind === 'pickup').length)
const excluded = computed(() => props.plan.excluded)
const clarifications = computed(() => props.plan.clarifications)
const canChoose = computed(() => props.plan.feasible && !props.disabled)
</script>

<template>
  <OCard
    as="section"
    :variant="props.selected ? 'mint' : 'plain'"
    radius="screen-card"
    :class="props.selected ? 'ring-2 ring-action' : ''"
    :aria-labelledby="titleId"
    :data-plan="props.plan.kind"
  >
    <div class="flex flex-wrap items-start justify-between gap-2">
      <div class="min-w-0">
        <h3
          :id="titleId"
          class="font-display text-base font-semibold text-ink"
        >
          {{ $t(`checkout.plan.${key}`) }}
        </h3>
        <p class="mt-0.5 text-xs text-muted">
          {{ $t(`checkout.plan.${key}Hint`) }}
        </p>
      </div>
      <div class="flex flex-wrap gap-1.5">
        <OBadge
          v-if="props.recommended && props.plan.feasible"
          tone="info"
          icon="spark"
        >
          {{ $t('checkout.plan.recommended') }}
        </OBadge>
        <OBadge
          v-if="props.selected"
          tone="success"
          icon="checkcircle"
        >
          {{ $t('checkout.plan.chosen') }}
        </OBadge>
      </div>
    </div>

    <!-- No admissible combination: the reasons per line, in plain words. -->
    <div
      v-if="!props.plan.feasible"
      class="flex flex-col gap-2"
    >
      <p class="flex items-center gap-2 text-sm font-semibold text-ink">
        <OIcon
          name="circlealert"
          :size="18"
          class="text-warn"
        />
        {{ $t('checkout.plan.infeasible') }}
      </p>
      <ul
        v-if="props.plan.unmet.length > 0"
        class="flex flex-col gap-1.5 text-sm"
      >
        <li
          v-for="item in props.plan.unmet"
          :key="item.cartOfferId"
        >
          <span class="font-semibold text-ink">{{ item.name }}:</span>{{ ' ' }}
          <span class="text-muted">
            {{ uniqueReasons(item.reasons).map(reason => $t(`checkout.reason.${reason}`)).join('; ') }}
          </span>
        </li>
      </ul>
    </div>

    <template v-else>
      <dl class="grid grid-cols-2 gap-x-4 gap-y-2 text-sm">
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
            <OBadge
              v-if="pickups > 0"
              tone="info"
              icon="store"
              size="sm"
              data-test="plan-pickups"
            >
              {{ $t('checkout.plan.pickups', { count: pickups }) }}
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
        v-if="!props.plan.confirmed"
        class="flex items-start gap-1.5 text-xs text-ink"
        data-testid="unconfirmed"
      >
        <OIcon
          name="question"
          :size="14"
          class="mt-px shrink-0 text-warn"
        />
        {{ $t('checkout.plan.unconfirmed') }}
      </p>

      <p
        v-if="props.plan.kind !== 'AS_IS'"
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
        v-if="changes.length > 0"
        class="flex flex-col gap-1.5"
      >
        <h4 class="text-xs font-semibold tracking-wide text-muted uppercase">
          {{ $t('checkout.plan.replacements', { count: props.plan.replacements }) }}
        </h4>
        <ul class="flex flex-col gap-1.5 text-sm">
          <li
            v-for="(row, index) in changes"
            :key="index"
            class="flex flex-wrap items-baseline gap-x-1.5"
          >
            <OBadge
              size="sm"
              :tone="row.kind === 'ALTERNATIVE' ? 'info' : 'neutral'"
            >
              {{ $t(`checkout.change.${row.kind}`) }}
            </OBadge>
            <span
              v-if="row.kind !== 'ALTERNATIVE'"
              class="font-semibold text-ink"
            >{{ row.name }}:</span>
            <span class="text-muted">{{ row.from ?? $t('checkout.plan.otherSupplier') }}</span>
            <OIcon
              name="arrow"
              :size="14"
              aria-hidden="true"
            />
            <span class="text-ink">{{ row.to }}</span>
          </li>
        </ul>
      </section>

      <section
        v-if="overbuys.length > 0"
        class="flex flex-col gap-1.5"
      >
        <h4 class="text-xs font-semibold tracking-wide text-muted uppercase">
          {{ $t('checkout.plan.overbuy', { count: overbuys.length }) }}
        </h4>
        <ul class="flex flex-col gap-1 text-sm">
          <li
            v-for="(row, index) in overbuys"
            :key="index"
          >
            <span class="font-semibold text-ink">{{ row.name }}:</span>
            <span class="text-muted">
              {{ row.need ? $t('checkout.plan.overbuyLine', { purchased: row.purchased, need: row.need, extra: row.extra }) : $t('checkout.plan.overbuyLineNoNeed', { purchased: row.purchased, extra: row.extra }) }}
            </span>
          </li>
        </ul>
      </section>

      <ul class="flex flex-col gap-2 text-sm">
        <li
          v-for="part in props.plan.parts"
          :key="part.supplier.id"
          class="flex flex-col gap-0.5"
        >
          <div class="flex flex-wrap items-baseline justify-between gap-x-3">
            <span class="flex flex-wrap items-center gap-1.5 text-ink">
              {{ part.supplier.name }}
              <OBadge
                v-if="part.mine"
                tone="info"
                icon="bookmark"
                size="sm"
              >
                {{ $t('catalog.supplier.mine') }}
              </OBadge>
            </span>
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
          </div>
          <p
            v-if="part.why.length > 0"
            class="text-xs text-muted"
          >
            {{ part.why.map(code => $t(`checkout.why.${code}`)).join(' · ') }}
          </p>
        </li>
      </ul>

      <section
        v-if="clarifications.length > 0"
        class="flex flex-col gap-1.5"
      >
        <h4 class="text-xs font-semibold tracking-wide text-muted uppercase">
          {{ $t('checkout.plan.clarify') }}
        </h4>
        <ul class="flex flex-col gap-1 text-sm text-ink">
          <li
            v-for="(item, index) in clarifications"
            :key="index"
            class="flex items-start gap-1.5"
          >
            <OIcon
              name="question"
              :size="14"
              class="mt-1 shrink-0 text-warn"
            />
            {{ $t(`checkout.clarification.${item.kind}`, { supplier: item.supplier.name }) }}
          </li>
        </ul>
      </section>
    </template>

    <details
      v-if="excluded.length > 0"
      class="rounded-field border border-line bg-surface px-3 py-2 text-sm"
    >
      <summary class="cursor-pointer rounded-control font-semibold text-ink select-none focus-visible:ring-2 focus-visible:ring-focus focus-visible:outline-hidden">
        {{ $t('checkout.plan.excluded', { count: excluded.length }) }}
      </summary>
      <ul class="mt-2 flex flex-col gap-1">
        <li
          v-for="(item, index) in excluded"
          :key="index"
        >
          <span class="font-semibold text-ink">{{ item.supplier.name }}:</span>
          <span class="text-muted">{{ $t(`checkout.reason.${item.reason}`) }}</span>
        </li>
      </ul>
    </details>

    <template #footer>
      <OButton
        :variant="props.selected ? 'primary' : 'secondary'"
        :icon-left="props.selected ? 'check' : undefined"
        :aria-pressed="props.selected"
        :disabled="!canChoose"
        @click="emit('select')"
      >
        {{ props.selected ? $t('checkout.plan.chosen') : $t('checkout.plan.choose') }}
      </OButton>
    </template>
  </OCard>
</template>
