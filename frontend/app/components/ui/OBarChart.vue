<script setup lang="ts">
/**
 * Column chart on tokens (D-40 statistics): heights are relative to the largest value, the bars are drawn with CSS,
 * so the chart scales to any width and respects reduced motion. The picture is for the eye only
 * (`aria-hidden`): the same numbers are in the table that opens under «Показать таблицей», so nothing depends on seeing a bar.
 * Real zeros are drawn as an empty column; an unknown value must not be passed here at all.
 */
export type BarChartItem = {
  label: string
  value: number
  /** Text of the value in the table (money, minutes…); defaults to the number. */
  valueText?: string
}

const props = withDefaults(defineProps<{
  items: BarChartItem[]
  /** Names the chart for assistive tech and the table. */
  caption: string
  /** Header of the value column in the table. */
  valueLabel: string
  /** Shows only every n-th label under the bars (for 30+ columns). */
  labelEvery?: number
}>(), {
  labelEvery: 1,
})

const maxValue = computed(() => Math.max(0, ...props.items.map(item => item.value)))
const heightOf = (value: number): string => (maxValue.value > 0 ? `${Math.max(value > 0 ? 3 : 0, Math.round((value / maxValue.value) * 100))}%` : '0%')
const columns = computed(() => [
  { key: 'label', label: props.caption },
  { key: 'value', label: props.valueLabel, align: 'end' as const },
])
</script>

<template>
  <figure class="flex flex-col gap-3">
    <figcaption class="text-sm font-semibold text-ink">
      {{ props.caption }}
    </figcaption>
    <div
      class="flex h-40 items-end gap-1"
      aria-hidden="true"
      data-test="bars"
    >
      <div
        v-for="(item, index) in props.items"
        :key="`${index}-${item.label}`"
        class="flex h-full min-w-0 flex-1 flex-col justify-end gap-1"
      >
        <div class="flex min-h-0 flex-1 items-end">
          <div
            class="w-full rounded-t-sm bg-action transition-[height] duration-panel"
            :style="{ height: heightOf(item.value) }"
          />
        </div>
        <span class="h-4 truncate text-center text-[10px] leading-4 text-muted">
          {{ index % props.labelEvery === 0 ? item.label : '' }}
        </span>
      </div>
    </div>
    <details class="text-sm">
      <summary class="inline-flex min-h-9 cursor-pointer items-center rounded-control px-2 font-medium text-action hover:underline">
        {{ $t('ui.chart.showTable') }}
      </summary>
      <OTable
        class="mt-2"
        :columns="columns"
        :rows="props.items"
        :row-key="(row: BarChartItem) => row.label"
        :caption="props.caption"
      >
        <template #cell-value="{ row }">
          <span class="tabular-nums">{{ row.valueText ?? row.value }}</span>
        </template>
      </OTable>
    </details>
  </figure>
</template>
