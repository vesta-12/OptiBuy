<script setup lang="ts">
import type { SaleUnit } from '~/utils/api-types-procurement'
import { formatQuantityNumber, isAtMinimum, normalizeQuantity, parseQuantity, quantityRule, stepQuantity } from '~/utils/quantity'

/**
 * Quantity of a cart line in SALE UNITS (D-33): − / value / + in a capsule. PACK is a whole number
 * from 1; WEIGHT follows the supplier's step and minimum (decimal comma). The value can be typed:
 * it is brought to the nearest allowed value on Enter or blur. At the minimum the − button turns into
 * «Убрать» (trash) and emits `0` — the screens treat 0 as «remove from the cart». The value is also
 * changed with ArrowUp / ArrowDown. Motion is colour only, so reduced motion needs no special case.
 */
const props = withDefaults(defineProps<{
  modelValue: number
  saleUnit: SaleUnit
  /** Name of the product, for the accessible labels. */
  label: string
  disabled?: boolean
  size?: 'sm' | 'md'
}>(), { disabled: false, size: 'md' })

const emit = defineEmits<{ 'update:modelValue': [value: number] }>()

const { t } = useI18n()
const rule = computed(() => quantityRule(props.saleUnit))
const atMinimum = computed(() => isAtMinimum(props.modelValue, props.saleUnit))
const atMaximum = computed(() => props.modelValue >= rule.value.max)

const draft = ref<string | null>(null)
const shown = computed(() => draft.value ?? formatQuantityNumber(props.modelValue))

const commit = (value: number): void => {
  if (value !== props.modelValue) {
    emit('update:modelValue', value)
  }
}

const press = (direction: 1 | -1): void => {
  draft.value = null
  commit(stepQuantity(props.modelValue, props.saleUnit, direction))
}

const finishTyping = (): void => {
  const text = draft.value
  draft.value = null
  if (text === null) {
    return
  }
  if (text.trim() === '0') {
    commit(0)
    return
  }
  const parsed = parseQuantity(text)
  if (parsed !== null) {
    commit(normalizeQuantity(parsed, props.saleUnit))
  }
}

const onKeydown = (event: KeyboardEvent): void => {
  if (event.key === 'ArrowUp' || event.key === 'ArrowDown') {
    event.preventDefault()
    press(event.key === 'ArrowUp' ? 1 : -1)
  }
  else if (event.key === 'Enter') {
    event.preventDefault()
    finishTyping()
  }
}

const unitText = computed(() => (props.saleUnit.kind === 'WEIGHT' ? props.saleUnit.label : null))
// Value + unit are one centered group; the input is sized to its text in `ch` (tabular digits) and the
// group has a fixed minimum width, so the capsule and both buttons do not move as the number changes.
const valueWidth = computed(() => `${Math.max(shown.value.length, 1) + 0.5}ch`)
const buttonSize = computed(() => (props.size === 'sm' ? 'size-8' : 'size-9'))
</script>

<template>
  <div
    role="group"
    :aria-label="t('quantityStepper.group', { name: props.label })"
    class="inline-flex items-center justify-between gap-1 rounded-control bg-mint p-1"
    :class="props.disabled ? 'opacity-50' : ''"
  >
    <button
      type="button"
      :disabled="props.disabled"
      :aria-label="atMinimum ? t('quantityStepper.remove', { name: props.label }) : t('quantityStepper.decrease', { name: props.label })"
      class="inline-flex shrink-0 items-center justify-center rounded-full bg-surface transition-colors duration-short hover:not-disabled:bg-tint disabled:cursor-not-allowed"
      :class="[buttonSize, atMinimum ? 'text-error' : 'text-action']"
      @click="press(-1)"
    >
      <OIcon
        :name="atMinimum ? 'trash' : 'minus'"
        :size="16"
      />
    </button>
    <span class="flex min-w-16 flex-1 items-baseline justify-center gap-1 text-center">
      <input
        type="text"
        inputmode="decimal"
        autocomplete="off"
        :value="shown"
        :disabled="props.disabled"
        :aria-label="t('quantityStepper.value', { name: props.label })"
        :aria-valuetext="unitText ? `${formatQuantityNumber(props.modelValue)} ${unitText}` : undefined"
        :style="{ width: valueWidth }"
        class="min-w-[2ch] max-w-full bg-transparent py-1 text-center text-sm font-semibold text-ink tabular-nums outline-hidden focus-visible:rounded-control focus-visible:ring-2 focus-visible:ring-action"
        @focus="draft = shown"
        @input="draft = ($event.target as HTMLInputElement).value"
        @blur="finishTyping"
        @keydown="onKeydown"
      >
      <span
        v-if="unitText"
        class="shrink-0 text-sm text-muted"
      >{{ unitText }}</span>
    </span>
    <button
      type="button"
      :disabled="props.disabled || atMaximum"
      :aria-label="t('quantityStepper.increase', { name: props.label })"
      class="inline-flex shrink-0 items-center justify-center rounded-full bg-surface text-action transition-colors duration-short hover:not-disabled:bg-tint disabled:cursor-not-allowed disabled:opacity-40"
      :class="buttonSize"
      @click="press(1)"
    >
      <OIcon
        name="plus"
        :size="16"
      />
    </button>
  </div>
</template>
