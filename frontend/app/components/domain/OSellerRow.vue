<script setup lang="ts">
import type { Offer } from '~/utils/api-types-catalog'
import { moneyValue, viewAvailability } from '~/utils/catalog-api'
import { productDisplayName } from '~/utils/product-name'
import { isWeightUnit, quantityRule, weightRuleText } from '~/utils/quantity'

/**
 * One seller of a product (D-33, the «Продавцы» list of a shop product page): the supplier, what the offer
 * is called, the price of ONE sale unit, availability and delivery coverage as separate facts, and the
 * action: «В корзину» → a quantity stepper once the offer is in the cart. An unknown price is shown as
 * unknown (never 0) and is still allowed into the cart; an offer without stock cannot be added.
 * D-37: the supplier's address line is shown under the offer name; nothing when the supplier gave none.
 * D-38: a badge «Самовывоз» when the supplier allows pickup.
 */
const props = withDefaults(defineProps<{
  offer: Offer
  /** Quantity in the cart in sale units; 0 = not in the cart. */
  quantity: number
  canEdit?: boolean
}>(), { canEdit: true })

const emit = defineEmits<{ 'add': [quantity: number], 'update:quantity': [quantity: number] }>()

const { t } = useI18n()
const headingId = useId()

const unit = computed(() => props.offer.saleUnit)
const weight = computed(() => (isWeightUnit(unit.value) ? weightRuleText(unit.value) : null))
const price = computed(() => moneyValue(props.offer.saleUnitPrice))
const absent = computed(() => props.offer.availability === 'ABSENT')
const startQuantity = computed(() => quantityRule(unit.value).min)
const productName = computed(() => props.offer.title)

// Weight offers: the price is per kg / l, the unit label is the measure.
const priceSuffix = computed(() =>
  isWeightUnit(unit.value)
    ? t('money.perUnit', { unit: unit.value.label })
    : unit.value.label)

const addLabel = computed(() => t('catalogPages.seller.add'))
</script>

<template>
  <OCard
    as="article"
    padding="sm"
    :aria-labelledby="headingId"
  >
    <div class="grid items-center gap-3 @3xl:grid-cols-[minmax(0,1fr)_auto_auto]">
      <div class="flex min-w-0 flex-col gap-1.5">
        <h3
          :id="headingId"
          class="flex min-w-0 items-center gap-2 text-base font-semibold text-ink"
        >
          <OAvatar
            class="shrink-0"
            :name="props.offer.supplier.name"
            size="sm"
          />
          <NuxtLink
            :to="`/suppliers/${props.offer.supplier.id}`"
            class="min-w-0 truncate text-ink no-underline hover:underline"
          >
            {{ props.offer.supplier.name }}
          </NuxtLink>
        </h3>
        <p class="truncate text-xs text-muted">
          {{ productDisplayName(props.offer.title, props.offer.brand) }}
        </p>
        <p
          v-if="props.offer.supplierAddress"
          class="flex min-w-0 items-start gap-1.5 text-xs text-muted"
          data-test="supplier-address"
        >
          <OIcon
            name="pin"
            :size="14"
            class="mt-px shrink-0"
            aria-hidden="true"
          />
          <span class="min-w-0 break-words">{{ props.offer.supplierAddress.line }}</span>
        </p>
        <div class="flex flex-wrap items-center gap-1.5">
          <ODataStatus
            kind="availability"
            :value="viewAvailability(props.offer)"
            size="sm"
          />
          <OZoneCoverage
            :value="props.offer.zoneCoverage"
            size="sm"
          />
          <OBadge
            v-if="props.offer.visibility === 'PRIVATE'"
            tone="info"
            icon="lock"
            size="sm"
          >
            {{ $t('catalogPages.offer.private') }}
          </OBadge>
          <OBadge
            v-if="props.offer.supplier.isMySupplier"
            tone="info"
            icon="bookmark"
            size="sm"
          >
            {{ $t('catalog.supplier.mine') }}
          </OBadge>
          <OBadge
            v-if="props.offer.pickupAvailable"
            tone="info"
            icon="store"
            size="sm"
            data-test="pickup-badge"
          >
            {{ $t('catalogPages.seller.pickup') }}
          </OBadge>
          <OBadge
            v-if="weight"
            tone="neutral"
            icon="package"
            size="sm"
          >
            {{ $t('catalogPages.seller.byWeight') }}
          </OBadge>
        </div>
        <p
          v-if="weight"
          class="text-xs text-muted"
        >
          {{ $t('catalogPages.seller.weightRule', { step: weight.step, min: weight.min, unit: weight.unit }) }}
        </p>
      </div>

      <div class="flex flex-col @3xl:items-end">
        <OPrice
          :value="price"
          basis="total"
          size="lg"
          :unknown-label="$t('catalogPages.common.priceUnknown')"
        />
        <p class="text-xs text-muted">
          <template v-if="price">
            {{ priceSuffix }}
          </template>
        </p>
      </div>

      <div
        v-if="props.canEdit"
        class="flex flex-col gap-1.5 @3xl:items-end"
      >
        <OButton
          v-if="props.quantity <= 0"
          icon-left="basket"
          :disabled="absent"
          @click="emit('add', startQuantity)"
        >
          {{ addLabel }}
        </OButton>
        <template v-else>
          <OQuantityStepper
            :model-value="props.quantity"
            :sale-unit="unit"
            :label="productName"
            @update:model-value="emit('update:quantity', $event)"
          />
          <NuxtLink
            to="/cart"
            class="text-xs font-semibold text-action"
          >
            {{ $t('catalogPages.seller.inCart') }}
          </NuxtLink>
        </template>
        <p
          v-if="absent"
          class="text-xs text-muted"
        >
          {{ $t('catalogPages.seller.absent') }}
        </p>
      </div>
    </div>
  </OCard>
</template>
