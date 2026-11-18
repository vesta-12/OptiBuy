<script setup lang="ts">
import { useDebounceFn } from '@vueuse/core'
import type { CartItem, CartItemPatch, MeasureUnit } from '~/utils/api-types-procurement'
import {
  brandsToText,
  itemUnits,
  measureUnitLabel,
  parseBrands,
  parseQuantityValue,
  quantityFractionDigits,
  quantityStep,
  toQuantityUnit,
} from '~/utils/procurement-view'

/**
 * One position of the need (C-03, C-06, C-08; F-PRC-02…07): the quantity is the NEED in litres,
 * kilos or pieces — not packs — in a unit of its own dimension. Analogs and extra volume are OFF
 * unless the user switches them on (explicit consent); the switch is the consent.
 * Edits are sent to the parent with `patch` after a short pause or on leaving the field; an empty
 * quantity is never sent as 0. The parent owns the cart and its version.
 */
const props = defineProps<{
  item: CartItem
  canEdit: boolean
}>()

const emit = defineEmits<{
  patch: [itemId: string, patch: CartItemPatch]
  remove: [item: CartItem]
  link: [item: CartItem]
}>()

const { t } = useI18n()

const quantityDraft = ref<number | null>(Number(props.item.quantity.value))
const maxOverbuyDraft = ref<number | null>(props.item.maxOverbuy ? Number(props.item.maxOverbuy.value) : null)
const brandsDraft = ref(brandsToText(props.item.requiredBrands))
const noteDraft = ref(props.item.note ?? '')

// The server answer is the single source of truth: a new version of the item resets the drafts.
watch(() => props.item.version, () => {
  const item = props.item
  quantityDraft.value = Number(item.quantity.value)
  maxOverbuyDraft.value = item.maxOverbuy ? Number(item.maxOverbuy.value) : null
  brandsDraft.value = brandsToText(item.requiredBrands)
  noteDraft.value = item.note ?? ''
})

const unit = computed(() => props.item.quantity.unit)
const unitOptions = computed(() => itemUnits(props.item).map(value => ({ value, label: measureUnitLabel(value) })))

const quantityError = computed(() =>
  parseQuantityValue(quantityDraft.value) === null ? t('cart.item.quantityError') : undefined)

const commitQuantity = () => {
  const value = parseQuantityValue(quantityDraft.value)
  if (value !== null && value !== props.item.quantity.value) {
    emit('patch', props.item.id, { quantity: { value, unit: unit.value } })
  }
}
const commitMaxOverbuy = () => {
  const value = parseQuantityValue(maxOverbuyDraft.value)
  const current = props.item.maxOverbuy?.value ?? null
  if (value !== current) {
    emit('patch', props.item.id, { maxOverbuy: value === null ? null : { value, unit: unit.value } })
  }
}
const commitBrands = () => {
  const brands = parseBrands(brandsDraft.value)
  if (brands.join('|') !== props.item.requiredBrands.join('|')) {
    emit('patch', props.item.id, { requiredBrands: brands })
  }
}
const commitNote = () => {
  const note = noteDraft.value.trim() === '' ? null : noteDraft.value.trim()
  if (note !== props.item.note) {
    emit('patch', props.item.id, { note })
  }
}

const debounced = {
  quantity: useDebounceFn(commitQuantity, 700),
  maxOverbuy: useDebounceFn(commitMaxOverbuy, 700),
  brands: useDebounceFn(commitBrands, 700),
  note: useDebounceFn(commitNote, 700),
}

/** Leaving the card flushes whatever was typed, so nothing waits for the pause. */
const flush = () => {
  commitQuantity()
  commitMaxOverbuy()
  commitBrands()
  commitNote()
}

const setUnit = (value: string | null) => {
  if (value === null || value === unit.value) {
    return
  }
  const quantity = parseQuantityValue(quantityDraft.value) ?? props.item.quantity.value
  // The limit of extra volume is stored in the unit of the need; it follows the unit.
  const patch: CartItemPatch = { quantity: { value: quantity, unit: value as MeasureUnit } }
  if (props.item.maxOverbuy) {
    patch.maxOverbuy = { value: props.item.maxOverbuy.value, unit: value as MeasureUnit }
  }
  emit('patch', props.item.id, patch)
}

const isCustom = computed(() => props.item.kind === 'CUSTOM')
const isOpen = computed(() => props.item.coverage === 'OPEN')
const titleId = useId()
</script>

<template>
  <OCard
    as="article"
    :aria-labelledby="titleId"
    @focusout="flush"
  >
    <template #header>
      <div class="min-w-0">
        <h3
          :id="titleId"
          class="font-display text-base font-semibold wrap-break-word text-ink"
        >
          {{ item.name }}
        </h3>
        <p class="mt-1.5 flex flex-wrap items-center gap-1.5">
          <OBadge
            v-if="isCustom"
            tone="warn"
            icon="alert"
          >
            {{ t('cart.item.custom') }}
          </OBadge>
          <OBadge
            v-if="item.coverage === 'OPEN'"
            tone="warn"
            icon="question"
          >
            {{ t('cart.item.coverage.OPEN') }}
          </OBadge>
          <OBadge
            v-else-if="item.coverage === 'COVERED'"
            tone="success"
            icon="check"
          >
            {{ t('cart.item.coverage.COVERED') }}
          </OBadge>
          <OBadge
            v-for="attribute in item.requiredAttributes"
            :key="attribute.key"
            tone="neutral"
          >
            {{ attribute.key }}: {{ attribute.value }}
          </OBadge>
        </p>
      </div>
      <div class="flex items-center gap-1">
        <OButton
          v-if="item.productId"
          variant="ghost"
          size="sm"
          :to="`/catalog/${item.productId}`"
        >
          {{ t('cart.item.offers') }}
        </OButton>
        <OButton
          v-if="canEdit"
          icon="trash"
          variant="ghost"
          size="sm"
          :label="t('cart.item.removeLabel', { name: item.name })"
          @click="emit('remove', item)"
        />
      </div>
    </template>

    <div
      v-if="isCustom"
      class="flex flex-col items-start gap-2"
    >
      <p class="text-xs leading-relaxed text-warn">
        {{ t('cart.item.customHint') }}
      </p>
      <OButton
        v-if="canEdit"
        size="sm"
        variant="secondary"
        icon-left="link"
        @click="emit('link', item)"
      >
        {{ t('cart.item.link') }}
      </OButton>
    </div>
    <p
      v-else-if="isOpen"
      class="text-xs leading-relaxed text-warn"
    >
      {{ t('cart.item.openHint') }}
    </p>

    <div class="grid grid-cols-[minmax(0,1fr)] gap-4 @3xl:grid-cols-2">
      <div class="grid grid-cols-[minmax(0,1fr)_auto] items-start gap-2">
        <OQuantityInput
          v-model="quantityDraft"
          :unit="toQuantityUnit(unit)"
          :step="quantityStep(unit)"
          :max-fraction-digits="quantityFractionDigits(unit)"
          :label="t('cart.item.quantity')"
          :hint="t('cart.item.quantityHint', { unit: measureUnitLabel(unit) })"
          :error="quantityError"
          :readonly="!canEdit"
          @update:model-value="debounced.quantity()"
        />
        <OSelect
          v-if="unitOptions.length > 1"
          :model-value="unit"
          :options="unitOptions"
          :label="t('cart.item.unit')"
          :disabled="!canEdit"
          class="w-28"
          @update:model-value="setUnit"
        />
      </div>
      <OInput
        v-model="brandsDraft"
        :label="t('cart.item.brand')"
        :placeholder="t('cart.item.brandPlaceholder')"
        :hint="t('cart.item.brandHint')"
        :readonly="!canEdit"
        @update:model-value="debounced.brands()"
      />
    </div>

    <div class="flex flex-col gap-3 rounded-field bg-canvas p-3">
      <OSwitch
        :model-value="item.allowAnalogs"
        :label="t('cart.item.analogs')"
        :description="t('cart.item.analogsHint')"
        :disabled="!canEdit"
        @update:model-value="emit('patch', item.id, { allowAnalogs: $event })"
      />
      <OSwitch
        :model-value="item.allowOverbuy"
        :label="t('cart.item.overbuy')"
        :description="t('cart.item.overbuyHint')"
        :disabled="!canEdit"
        @update:model-value="emit('patch', item.id, { allowOverbuy: $event })"
      />
      <OQuantityInput
        v-if="item.allowOverbuy"
        v-model="maxOverbuyDraft"
        :unit="toQuantityUnit(unit)"
        :step="quantityStep(unit)"
        :max-fraction-digits="quantityFractionDigits(unit)"
        :label="t('cart.item.maxOverbuy')"
        :hint="t('cart.item.maxOverbuyHint')"
        :readonly="!canEdit"
        @update:model-value="debounced.maxOverbuy()"
      />
    </div>

    <OInput
      v-model="noteDraft"
      :label="t('cart.item.note')"
      :placeholder="t('cart.item.notePlaceholder')"
      :readonly="!canEdit"
      @update:model-value="debounced.note()"
    />
  </OCard>
</template>
