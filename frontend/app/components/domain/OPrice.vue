<script setup lang="ts">
import { formatMoney, unitLabel, type MoneyValue, type QuantityUnit } from '~/utils/format'

/**
 * Money amount with an explicit basis (C-02: price per unit ≠ price per pack).
 * `value: null` means unknown and renders an explicit warning — never «0 ₸» (§7.3, §8.6).
 * `basis`: 'pack' → «за упаковку», a unit → «за л», 'total' → no suffix.
 */
const props = withDefaults(defineProps<{
  value: MoneyValue | null | undefined
  basis?: 'total' | 'pack' | QuantityUnit
  size?: 'sm' | 'md' | 'lg' | 'card'
  unknownLabel?: string
  /** The basis goes under the amount, right-aligned (narrow cards). */
  stacked?: boolean
}>(), {
  basis: 'total',
  size: 'md',
  unknownLabel: undefined,
  stacked: false,
})

const formatted = computed(() => formatMoney(props.value))

const sizeClass = {
  sm: 'text-sm',
  md: 'text-base',
  lg: 'text-2xl md:text-3xl',
  /** Grid-card price: balanced with the card title on desktop. */
  card: 'text-2xl',
} as const
</script>

<template>
  <span
    v-if="formatted"
    :class="props.stacked ? 'inline-flex flex-col items-end' : 'inline-flex flex-wrap items-baseline gap-x-1.5'"
  >
    <span
      class="font-semibold text-ink tabular-nums"
      :class="sizeClass[props.size]"
    >{{ formatted }}</span>
    <span
      v-if="props.basis === 'pack'"
      class="text-xs text-muted"
    >{{ ` ${$t('money.perPack')}` }}</span>
    <span
      v-else-if="props.basis !== 'total'"
      class="text-xs text-muted"
    >{{ ` ${$t('money.perUnit', { unit: unitLabel(props.basis) })}` }}</span>
  </span>
  <OBadge
    v-else
    tone="warn"
    icon="question"
    :size="props.size === 'sm' ? 'sm' : 'md'"
  >
    {{ props.unknownLabel ?? $t('money.unknownPrice') }}
  </OBadge>
</template>
