<script setup lang="ts">
import type { IconName } from '~/utils/icons'
import { tv, type VariantProps } from '~/utils/variants'

/**
 * One independent status (UI kit `.status-tile`): icon on a tonal backdrop + title + description.
 * Price, availability, delivery, match and document each get their OWN tile — never
 * collapse them into a single green indicator (contract §7.3).
 * The title states the fact in words; the icon and tone only reinforce it.
 */
const tile = tv({
  slots: {
    root: 'flex items-start gap-3 rounded-component bg-canvas p-3',
    icon: 'grid size-9 shrink-0 place-items-center rounded-control',
  },
  variants: {
    tone: {
      neutral: { icon: 'bg-surface text-muted' },
      info: { icon: 'bg-mint text-action' },
      success: { icon: 'bg-success-bg text-success' },
      warn: { icon: 'bg-warn-bg text-warn' },
      error: { icon: 'bg-error-bg text-error' },
    },
  },
  defaultVariants: { tone: 'neutral' },
})

type TileVariants = VariantProps<typeof tile>

const defaultIcons: Record<NonNullable<TileVariants['tone']>, IconName> = {
  neutral: 'info',
  info: 'info',
  success: 'checkcircle',
  warn: 'question',
  error: 'circlealert',
}

const props = withDefaults(defineProps<{
  tone?: TileVariants['tone']
  title: string
  /** Defaults to an icon that matches the tone; pass one for the fact itself (truck, file…). */
  icon?: IconName
}>(), {
  tone: 'neutral',
  icon: undefined,
})

const slots = computed(() => tile({ tone: props.tone }))
const iconName = computed(() => props.icon ?? defaultIcons[props.tone])
</script>

<template>
  <div :class="slots.root()">
    <span :class="slots.icon()">
      <OIcon
        :name="iconName"
        :size="18"
      />
    </span>
    <div class="min-w-0">
      <p class="text-sm leading-snug font-semibold text-ink">
        {{ props.title }}
      </p>
      <div
        v-if="$slots.default"
        class="mt-0.5 text-xs leading-relaxed text-muted"
      >
        <slot />
      </div>
    </div>
  </div>
</template>
