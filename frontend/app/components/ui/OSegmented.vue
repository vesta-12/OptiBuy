<script setup lang="ts">
import { ToggleGroupItem, ToggleGroupRoot } from 'reka-ui'
import type { IconName } from '~/utils/icons'

/**
 * Segmented control (UI kit `.segment`), e.g. «Карточки / Список».
 * Exactly one option is always selected: pressing the active one does nothing.
 * Arrow keys move focus between options (roving focus), Space/Enter selects.
 */
export type SegmentedOption = {
  value: string
  label: string
  icon?: IconName
}

const model = defineModel<string>({ required: true })

const props = withDefaults(defineProps<{
  options: SegmentedOption[]
  /** Accessible name of the whole group (what is being switched). */
  label?: string
  disabled?: boolean
}>(), {
  label: undefined,
  disabled: false,
})

const select = (value: unknown) => {
  // Reka reports `undefined` when the active option is pressed again — keep the current value.
  if (typeof value === 'string' && value !== '') {
    model.value = value
  }
}
</script>

<template>
  <ToggleGroupRoot
    type="single"
    :model-value="model"
    :disabled="props.disabled"
    :aria-label="props.label"
    class="inline-flex gap-1 rounded-control border border-line bg-canvas p-1"
    @update:model-value="select"
  >
    <ToggleGroupItem
      v-for="option in props.options"
      :key="option.value"
      :value="option.value"
      class="inline-flex min-h-9 items-center justify-center gap-1.5 rounded-control px-3 text-xs font-semibold whitespace-nowrap text-muted transition-[background-color,color,box-shadow] duration-short hover:not-disabled:text-ink disabled:cursor-not-allowed disabled:opacity-50 data-[state=on]:bg-pear data-[state=on]:text-pear-ink data-[state=on]:shadow-soft"
    >
      <OIcon
        v-if="option.icon"
        :name="option.icon"
        :size="15"
      />
      {{ option.label }}
    </ToggleGroupItem>
  </ToggleGroupRoot>
</template>
