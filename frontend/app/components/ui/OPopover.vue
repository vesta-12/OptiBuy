<script setup lang="ts">
import {
  PopoverArrow,
  PopoverClose,
  PopoverContent,
  PopoverPortal,
  PopoverRoot,
  PopoverTrigger,
} from 'reka-ui'

/**
 * Small anchored panel with extra detail (delivery terms, data source).
 * Slot `#trigger` is ONE focusable element; the default slot is the content.
 * Esc and the close button dismiss it and return focus to the trigger.
 */
const open = defineModel<boolean>('open', { default: false })

const props = withDefaults(defineProps<{
  /** Heading of the panel; it is also the accessible name of the popup. */
  title: string
  side?: 'top' | 'right' | 'bottom' | 'left'
  align?: 'start' | 'center' | 'end'
}>(), {
  side: 'bottom',
  align: 'start',
})

const titleId = useId()
</script>

<template>
  <PopoverRoot v-model:open="open">
    <PopoverTrigger as-child>
      <slot name="trigger" />
    </PopoverTrigger>
    <PopoverPortal>
      <PopoverContent
        :side="props.side"
        :align="props.align"
        :side-offset="8"
        :collision-padding="16"
        :aria-labelledby="titleId"
        class="z-60 w-80 max-w-[calc(100vw-2rem)] rounded-field border border-line bg-surface p-4 text-ink shadow-lift transition-opacity duration-short outline-none starting:opacity-0"
      >
        <div class="flex items-start justify-between gap-2">
          <p
            :id="titleId"
            class="pt-1 text-sm font-semibold"
          >
            {{ props.title }}
          </p>
          <PopoverClose as-child>
            <OButton
              icon="x"
              variant="ghost"
              size="sm"
              :label="$t('common.close')"
            />
          </PopoverClose>
        </div>
        <div class="mt-2 text-sm leading-relaxed text-muted">
          <slot />
        </div>
        <PopoverArrow class="fill-surface stroke-line" />
      </PopoverContent>
    </PopoverPortal>
  </PopoverRoot>
</template>
