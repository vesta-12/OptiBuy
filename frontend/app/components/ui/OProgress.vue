<script setup lang="ts">
import { ProgressIndicator, ProgressRoot } from 'reka-ui'

/**
 * Determinate progress bar on Reka UI Progress (role="progressbar" + aria-value*).
 * `label` is required — it names the bar for assistive tech; `hideLabel` keeps it screen-reader only.
 * `value: null` means "in progress, amount unknown" (indeterminate pulse, no percentage shown).
 */
const props = withDefaults(defineProps<{
  value?: number | null
  max?: number
  label: string
  hideLabel?: boolean
  showValue?: boolean
}>(), {
  value: 0,
  max: 100,
  hideLabel: false,
  showValue: true,
})

const labelId = useId()

const indeterminate = computed(() => props.value === null)
const percent = computed(() => {
  if (props.value === null || props.max <= 0) {
    return 0
  }
  return Math.round(Math.min(Math.max(props.value / props.max, 0), 1) * 100)
})
const valueText = computed(() => `${percent.value}%`)
</script>

<template>
  <div class="flex w-full flex-col gap-1.5">
    <div class="flex items-baseline justify-between gap-3 text-xs">
      <span
        :id="labelId"
        :class="props.hideLabel ? 'sr-only' : 'font-semibold text-ink'"
      >{{ props.label }}</span>
      <span
        v-if="props.showValue && !indeterminate"
        class="tabular-nums text-muted"
      >{{ valueText }}</span>
    </div>
    <ProgressRoot
      :model-value="props.value"
      :max="props.max"
      :aria-labelledby="labelId"
      :get-value-text="() => valueText"
      class="h-1.5 w-full overflow-hidden rounded-control bg-line"
    >
      <ProgressIndicator
        class="h-full w-full rounded-control bg-action transition-transform duration-panel"
        :class="indeterminate && 'animate-pulse'"
        :style="indeterminate ? undefined : { transform: `translateX(-${100 - percent}%)` }"
      />
    </ProgressRoot>
  </div>
</template>
