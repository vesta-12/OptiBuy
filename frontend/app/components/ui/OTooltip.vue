<script setup lang="ts">
import {
  TooltipArrow,
  TooltipContent,
  TooltipPortal,
  TooltipProvider,
  TooltipRoot,
  TooltipTrigger,
} from 'reka-ui'

/**
 * Short hint on hover and keyboard focus. Contains its own provider, so it works standalone.
 * The default slot is the trigger and must be ONE focusable element (button, link): a tooltip
 * on a non-focusable element is unreachable by keyboard and touch. Never put essential
 * information only in a tooltip — it is a hint, not the primary place for a status.
 */
const props = withDefaults(defineProps<{
  text: string
  side?: 'top' | 'right' | 'bottom' | 'left'
  /** Delay before showing on hover, ms. */
  delay?: number
}>(), {
  side: 'top',
  delay: 200,
})
</script>

<template>
  <TooltipProvider :delay-duration="props.delay">
    <TooltipRoot>
      <TooltipTrigger as-child>
        <slot />
      </TooltipTrigger>
      <TooltipPortal>
        <TooltipContent
          :side="props.side"
          :side-offset="8"
          class="z-60 max-w-64 rounded-field bg-ink px-3 py-2 text-xs leading-snug text-surface shadow-lift transition-opacity duration-short starting:opacity-0"
        >
          {{ props.text }}
          <TooltipArrow class="fill-ink" />
        </TooltipContent>
      </TooltipPortal>
    </TooltipRoot>
  </TooltipProvider>
</template>
