<script setup lang="ts">
import type { IconName } from '~/utils/icons'
import { tv, type VariantProps } from '~/utils/variants'

/**
 * Compact capsule label (UI kit `.chip-text`). Used for one independent fact
 * (price source, availability, document state…). Color never carries meaning alone:
 * the slot text states the fact, `icon` and tone only reinforce it.
 */
const badge = tv({
  base: 'inline-flex max-w-full items-center gap-1.5 rounded-control border font-medium leading-tight',
  variants: {
    tone: {
      neutral: 'border-line bg-canvas text-muted',
      info: 'border-transparent bg-mint text-action',
      success: 'border-transparent bg-success-bg text-success',
      warn: 'border-transparent bg-warn-bg text-warn',
      error: 'border-transparent bg-error-bg text-error',
    },
    size: {
      sm: 'px-2 py-0.5 text-[11px]',
      md: 'px-2.5 py-1 text-xs',
    },
  },
  defaultVariants: { tone: 'neutral', size: 'md' },
})

type BadgeVariants = VariantProps<typeof badge>

const props = withDefaults(defineProps<{
  tone?: BadgeVariants['tone']
  size?: BadgeVariants['size']
  icon?: IconName
}>(), {
  tone: 'neutral',
  size: 'md',
  icon: undefined,
})

const iconSize = computed(() => (props.size === 'sm' ? 12 : 14))
const classes = computed(() => badge({ tone: props.tone, size: props.size }))
</script>

<template>
  <span :class="classes">
    <OIcon
      v-if="props.icon"
      :name="props.icon"
      :size="iconSize"
    />
    <slot />
  </span>
</template>
