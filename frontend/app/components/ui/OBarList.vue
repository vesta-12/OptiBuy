<script setup lang="ts">
/**
 * Horizontal bars with the value written next to each (time by screen area, steps of a funnel).
 * The text is the data; the bar is decoration (`aria-hidden`). Widths are relative to the largest value.
 * `note` is a short remark under a row (e.g. the conversion from the previous step).
 */
export type BarListItem = {
  label: string
  value: number
  valueText: string
  note?: string
}

const props = defineProps<{
  items: BarListItem[]
  /** Names the list for assistive tech. */
  label: string
}>()

const maxValue = computed(() => Math.max(0, ...props.items.map(item => item.value)))
const widthOf = (value: number): string => (maxValue.value > 0 ? `${Math.max(value > 0 ? 2 : 0, Math.round((value / maxValue.value) * 100))}%` : '0%')
</script>

<template>
  <ul
    class="flex flex-col gap-3"
    :aria-label="props.label"
  >
    <li
      v-for="item in props.items"
      :key="item.label"
      class="flex flex-col gap-1.5"
    >
      <div class="flex items-baseline justify-between gap-3 text-sm">
        <span class="min-w-0 font-medium text-ink">{{ item.label }}</span>
        <span class="shrink-0 font-semibold tabular-nums text-ink">{{ item.valueText }}</span>
      </div>
      <div
        class="h-2 w-full overflow-hidden rounded-control bg-line"
        aria-hidden="true"
      >
        <div
          class="h-full rounded-control bg-action transition-[width] duration-panel"
          :style="{ width: widthOf(item.value) }"
        />
      </div>
      <p
        v-if="item.note"
        class="text-xs text-muted"
      >
        {{ item.note }}
      </p>
    </li>
  </ul>
</template>
