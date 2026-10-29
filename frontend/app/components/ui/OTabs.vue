<script setup lang="ts">
import { TabsContent, TabsList, TabsRoot, TabsTrigger } from 'reka-ui'
import type { IconName } from '~/utils/icons'

/**
 * Tabs with the active-underline look. Panels come from named slots `#panel-<value>`.
 * Without v-model the first tab is selected and the component keeps its own state.
 * Arrow keys move between tabs; the tab list scrolls horizontally on narrow screens.
 */
export type TabItem = {
  value: string
  label: string
  icon?: IconName
  count?: number | string
}

const model = defineModel<string>()

const props = withDefaults(defineProps<{
  items: TabItem[]
  /** Accessible name of the tab list. */
  label?: string
}>(), {
  label: undefined,
})

defineSlots<{
  [panel: `panel-${string}`]: (props: { item: TabItem }) => unknown
}>()

const select = (value: string | number) => {
  model.value = String(value)
}
</script>

<template>
  <TabsRoot
    :model-value="model"
    :default-value="props.items[0]?.value"
    @update:model-value="select"
  >
    <TabsList
      :aria-label="props.label"
      class="flex overflow-x-auto border-b border-line"
    >
      <TabsTrigger
        v-for="item in props.items"
        :key="item.value"
        :value="item.value"
        class="relative inline-flex min-h-11 items-center gap-2 px-4 text-sm font-semibold whitespace-nowrap text-muted transition-colors duration-short after:absolute after:inset-x-3 after:bottom-0 after:h-0.5 after:rounded-control after:bg-transparent hover:text-ink data-[state=active]:text-action data-[state=active]:after:bg-action"
      >
        <OIcon
          v-if="item.icon"
          :name="item.icon"
          :size="16"
        />
        {{ item.label }}
        <span
          v-if="item.count !== undefined"
          class="min-w-5 rounded-control bg-canvas px-1.5 text-center text-xs font-medium text-muted tabular-nums"
        >{{ item.count }}</span>
      </TabsTrigger>
    </TabsList>
    <TabsContent
      v-for="item in props.items"
      :key="item.value"
      :value="item.value"
      class="pt-4 text-sm text-ink"
    >
      <slot
        :name="`panel-${item.value}`"
        :item="item"
      />
    </TabsContent>
  </TabsRoot>
</template>
