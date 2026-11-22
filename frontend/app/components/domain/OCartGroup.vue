<script setup lang="ts">
import type { CartGroup, CartLine } from '~/utils/api-types-procurement'
import { quantityText } from '~/utils/catalog-api'
import { deliveryView, minimumView, toMoneyValue } from '~/utils/cart-view'
import { formatMoney } from '~/utils/format'
import { productDisplayName } from '~/utils/product-name'
import { isWeightUnit } from '~/utils/quantity'

/**
 * One supplier of the cart = one future delivery (D-33). Lines with picture, name, brand, sale unit and
 * a quantity stepper; the footer states goods, delivery and minimum order. Unknown delivery reads
 * «уточняется», never 0 or «бесплатно»; a minimum order that is not met says how much is missing,
 * an unknown one says so. The quantity shown is the one the user just set (pending), the sums are the server's.
 * D-35: a line shows its need in the base unit («Потребность: 24 л») when the server knows it, and the switch
 * «Только этот товар» — the optimizer then never replaces this line with an alternative product.
 * D-38: a supplier that allows pickup shows the switch «Самовывоз»; chosen, the delivery reads «Самовывоз — 0 ₸»
 * (an explicit known zero chosen by the cafe, not «бесплатная доставка»).
 */
const props = withDefaults(defineProps<{
  group: CartGroup
  quantityOf: (offerId: string) => number
  readonly?: boolean
}>(), { readonly: false })

const emit = defineEmits<{
  'update:quantity': [offerId: string, quantity: number]
  'update:locked': [offerId: string, locked: boolean]
  'update:pickup': [supplierId: string, pickup: boolean]
  'remove': [offerId: string]
}>()

const { t } = useI18n()
const headingId = useId()

const delivery = computed(() => deliveryView(props.group.delivery))
const minimum = computed(() => minimumView(props.group.minimumOrder))
const shortfallText = computed(() => {
  const shortfall = minimum.value.kind === 'short' ? minimum.value.shortfall : null
  return shortfall ? formatMoney(toMoneyValue(shortfall)) : null
})

// D-34: the brand is part of the shown name.
const lineName = (line: CartLine): string => productDisplayName(line.product.name, line.product.brand)

const priceUnitText = (line: CartLine): string =>
  isWeightUnit(line.saleUnit) ? t('money.perUnit', { unit: line.saleUnit.label }) : line.saleUnit.label

const onQuantity = (line: CartLine, quantity: number): void => {
  if (quantity <= 0) {
    emit('remove', line.offerId)
  }
  else {
    emit('update:quantity', line.offerId, quantity)
  }
}
</script>

<template>
  <OCard
    as="section"
    padding="none"
    :aria-labelledby="headingId"
  >
    <header class="flex flex-wrap items-center justify-between gap-2 border-b border-line px-4 py-3 md:px-5">
      <h2
        :id="headingId"
        class="flex min-w-0 items-center gap-2 font-display text-base font-semibold text-ink"
      >
        <OAvatar
          class="shrink-0"
          :name="props.group.supplier.name"
          size="sm"
        />
        <NuxtLink
          :to="`/suppliers/${props.group.supplier.id}`"
          class="min-w-0 truncate text-ink no-underline hover:underline"
        >
          {{ props.group.supplier.name }}
        </NuxtLink>
      </h2>
      <OBadge
        tone="info"
        icon="truck"
        size="sm"
      >
        {{ $t('cart.group.oneDelivery') }}
      </OBadge>
    </header>

    <ul class="flex flex-col divide-y divide-line px-4 md:px-5">
      <li
        v-for="line in props.group.lines"
        :key="line.offerId"
        class="@container grid grid-cols-[auto_minmax(0,1fr)] items-center gap-x-3 gap-y-2 py-3 md:grid-cols-[auto_minmax(0,1fr)_auto_auto]"
      >
        <div
          class="grid size-16 place-items-center overflow-hidden rounded-field bg-mint text-action"
          aria-hidden="true"
        >
          <img
            v-if="line.product.imageUrl"
            :src="line.product.imageUrl"
            alt=""
            loading="lazy"
            class="size-full object-contain"
          >
          <OIcon
            v-else
            name="package"
            :size="28"
          />
        </div>
        <div class="flex min-w-0 flex-col gap-0.5">
          <p class="text-sm leading-snug font-semibold text-ink">
            <NuxtLink
              v-if="line.product.id"
              :to="`/catalog/${line.product.id}`"
              class="text-ink no-underline hover:underline"
            >
              {{ lineName(line) }}
            </NuxtLink>
            <template v-else>
              {{ lineName(line) }}
            </template>
          </p>
          <p class="flex flex-wrap items-baseline gap-x-1.5 text-xs text-muted">
            <OPrice
              :value="toMoneyValue(line.unitPrice)"
              size="sm"
              :unknown-label="$t('catalogPages.common.priceUnknown')"
            />
            <span v-if="line.unitPrice">{{ priceUnitText(line) }}</span>
          </p>
          <p
            v-if="line.need"
            class="text-xs text-muted"
          >
            {{ $t('cart.line.need', { need: quantityText(line.need) }) }}
          </p>
          <OCheckbox
            v-if="!props.readonly"
            :model-value="line.locked"
            :label="$t('cart.line.locked')"
            :description="$t('cart.line.lockedHint')"
            class="mt-1 text-xs"
            @update:model-value="emit('update:locked', line.offerId, $event === true)"
          />
          <OBadge
            v-else-if="line.locked"
            tone="info"
            icon="lock"
            size="sm"
            class="mt-1 self-start"
          >
            {{ $t('cart.line.locked') }}
          </OBadge>
        </div>
        <div class="col-span-2 flex items-center gap-2 md:col-span-1">
          <OQuantityStepper
            :model-value="props.quantityOf(line.offerId)"
            :sale-unit="line.saleUnit"
            :label="lineName(line)"
            :disabled="props.readonly"
            @update:model-value="onQuantity(line, $event)"
          />
        </div>
        <div class="col-span-2 flex items-center justify-between gap-2 md:col-span-1 md:min-w-32 md:flex-col md:items-end">
          <span class="text-xs text-muted md:hidden">{{ $t('cart.line.total') }}</span>
          <OPrice
            :value="toMoneyValue(line.lineTotal)"
            size="md"
            :unknown-label="$t('cart.line.totalUnknown')"
          />
          <button
            v-if="!props.readonly"
            type="button"
            class="inline-flex items-center gap-1 rounded-control px-2 py-1 text-xs font-semibold text-muted transition-colors duration-short hover:bg-tint hover:text-error focus-visible:ring-2 focus-visible:ring-action focus-visible:outline-hidden"
            :aria-label="$t('cart.line.removeFor', { name: lineName(line) })"
            @click="emit('remove', line.offerId)"
          >
            <OIcon
              name="trash"
              :size="14"
            />
            {{ $t('cart.line.remove') }}
          </button>
        </div>
      </li>
    </ul>

    <div
      v-if="props.group.pickupAvailable && (!props.readonly || props.group.pickup)"
      class="flex flex-col gap-1 border-t border-line px-4 py-3 md:px-5"
      data-test="pickup"
    >
      <OCheckbox
        v-if="!props.readonly"
        :model-value="props.group.pickup"
        :label="$t('cart.group.pickup.label')"
        :description="$t('cart.group.pickup.hint')"
        class="text-sm"
        @update:model-value="emit('update:pickup', props.group.supplier.id, $event === true)"
      />
      <OBadge
        v-else
        tone="info"
        icon="store"
        size="sm"
        class="self-start"
      >
        {{ $t('cart.group.pickup.label') }}
      </OBadge>
      <p
        v-if="props.group.pickup"
        class="text-xs text-muted"
        data-test="pickup-where"
      >
        {{ $t('cart.group.pickup.where', { supplier: props.group.supplier.name }) }}
        <NuxtLink
          :to="`/suppliers/${props.group.supplier.id}`"
          class="font-semibold text-action"
        >
          {{ $t('cart.group.pickup.address') }}
        </NuxtLink>
      </p>
    </div>

    <dl class="flex flex-col gap-1.5 border-t border-dashed border-line-strong bg-mint px-4 py-3 text-sm md:px-5">
      <div class="flex flex-wrap items-baseline justify-between gap-x-3">
        <dt class="text-muted">
          {{ $t('cart.group.goods') }}
        </dt>
        <dd>
          <OPrice
            :value="toMoneyValue(props.group.goodsTotal)"
            size="sm"
            :unknown-label="$t('cart.group.goodsUnknown')"
          />
        </dd>
      </div>
      <div class="flex flex-wrap items-baseline justify-between gap-x-3">
        <dt class="text-muted">
          {{ $t('cart.group.delivery') }}
        </dt>
        <dd>
          <span
            v-if="delivery.kind === 'free'"
            class="text-sm font-semibold text-success"
          >{{ $t('purchase.delivery.free') }}</span>
          <span
            v-else-if="delivery.kind === 'pickup'"
            class="text-sm font-semibold text-ink"
            data-test="delivery-pickup"
          >{{ $t('cart.group.pickup.zero') }}</span>
          <OPrice
            v-else
            :value="delivery.kind === 'known' ? toMoneyValue(delivery.amount) : null"
            :unknown-label="$t('money.unknownDelivery')"
            size="sm"
          />
        </dd>
      </div>
      <div class="flex flex-wrap items-baseline justify-between gap-x-3">
        <dt class="text-muted">
          {{ $t('cart.group.minimum') }}
        </dt>
        <dd class="text-right text-sm">
          <span v-if="minimum.kind === 'none'">{{ $t('cart.group.minimumNone') }}</span>
          <span
            v-else-if="minimum.kind === 'met'"
            class="text-success"
          >{{ $t('cart.group.minimumMet') }}</span>
          <OBadge
            v-else-if="minimum.kind === 'short'"
            tone="warn"
            icon="circlealert"
            size="sm"
          >
            {{ shortfallText ? $t('cart.group.minimumShort', { amount: shortfallText }) : $t('cart.group.minimumShortUnknown') }}
          </OBadge>
          <OBadge
            v-else
            tone="warn"
            icon="question"
            size="sm"
          >
            {{ $t('cart.group.minimumUnknown') }}
          </OBadge>
        </dd>
      </div>
      <div class="flex flex-wrap items-baseline justify-between gap-x-3 border-t border-line pt-1.5">
        <dt class="font-semibold text-ink">
          {{ $t('cart.group.total') }}
        </dt>
        <dd>
          <OPrice
            :value="toMoneyValue(props.group.total)"
            size="md"
            :unknown-label="$t('money.unconfirmedTotal')"
          />
        </dd>
      </div>
    </dl>
  </OCard>
</template>
