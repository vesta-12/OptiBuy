<script setup lang="ts">
import {
  AccordionContent,
  AccordionHeader,
  AccordionItem,
  AccordionRoot,
  AccordionTrigger,
  type AccordionRootProps,
} from 'reka-ui'

/**
 * Disclosure list (UI kit `details`): plain `content` text or rich content via slot `#item-<value>`.
 * An opened item gets the mint fill; the chevron turns with a short motion.
 */
export type AccordionEntry = {
  value: string
  title: string
  content?: string
}

const model = defineModel<string | string[] | undefined>()

const props = withDefaults(defineProps<{
  items: AccordionEntry[]
  type?: 'single' | 'multiple'
  /** Single mode only: allow closing the opened item. */
  collapsible?: boolean
}>(), {
  type: 'single',
  collapsible: true,
})

defineSlots<{
  [item: `item-${string}`]: (props: { item: AccordionEntry }) => unknown
}>()

const rootProps = computed(() => (props.type === 'multiple'
  ? { type: 'multiple', modelValue: Array.isArray(model.value) ? model.value : [] }
  : { type: 'single', collapsible: props.collapsible, modelValue: Array.isArray(model.value) ? model.value[0] : model.value }
) as AccordionRootProps)

const update = (value: unknown) => {
  model.value = value as string | string[] | undefined
}
</script>

<template>
  <AccordionRoot
    v-bind="rootProps"
    class="flex flex-col gap-2"
    @update:model-value="update"
  >
    <AccordionItem
      v-for="item in props.items"
      :key="item.value"
      :value="item.value"
      class="overflow-hidden rounded-field border border-line bg-surface transition-colors duration-short data-[state=open]:border-transparent data-[state=open]:bg-mint"
    >
      <AccordionHeader class="m-0 flex">
        <AccordionTrigger class="group flex min-h-12 w-full items-center justify-between gap-3 px-4 py-3 text-left text-sm font-semibold text-ink">
          {{ item.title }}
          <OIcon
            name="down"
            :size="16"
            class="text-muted transition-transform duration-short group-data-[state=open]:rotate-180"
          />
        </AccordionTrigger>
      </AccordionHeader>
      <AccordionContent class="px-4 pb-4 text-sm leading-relaxed text-muted">
        <slot
          :name="`item-${item.value}`"
          :item="item"
        >
          {{ item.content }}
        </slot>
      </AccordionContent>
    </AccordionItem>
  </AccordionRoot>
</template>
