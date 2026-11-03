<script setup lang="ts">
import type { IconName } from '~/utils/icons'
import type { StatusTone } from '~/utils/status'
import { tv } from '~/utils/variants'

/**
 * Metric tile: label, one big value and an optional note (open requests, suppliers with prices…).
 * `value: null` means the number is unknown — it shows «—» (with a screen-reader word), never 0.
 * Pass an already formatted string for money and dates (`formatMoney`); the card does no formatting.
 * With `to` the whole tile is a link (focus ring + hover lift); keep its text self-explanatory.
 * The tone only tints the icon chip — the label states the meaning.
 */
const stat = tv({
  slots: {
    root: 'relative flex min-w-0 flex-col gap-3 rounded-component border border-line bg-surface p-4 text-left text-ink shadow-soft no-underline md:p-5',
    icon: 'grid size-9 shrink-0 place-items-center rounded-control',
  },
  variants: {
    tone: {
      neutral: { icon: 'bg-canvas text-muted' },
      info: { icon: 'bg-mint text-action' },
      success: { icon: 'bg-success-bg text-success' },
      warn: { icon: 'bg-warn-bg text-warn' },
      error: { icon: 'bg-error-bg text-error' },
    },
    link: {
      true: { root: 'transition-[box-shadow,translate] duration-short hover:-translate-y-0.5 hover:shadow-lift active:translate-y-0' },
    },
  },
  defaultVariants: { tone: 'neutral' },
})

const props = withDefaults(defineProps<{
  label: string
  value: string | number | null
  hint?: string
  icon?: IconName
  tone?: StatusTone
  to?: string
}>(), {
  hint: undefined,
  icon: undefined,
  tone: 'neutral',
  to: undefined,
})

const NuxtLink = resolveComponent('NuxtLink')

const slots = computed(() => stat({ tone: props.tone, link: Boolean(props.to) }))
const isUnknown = computed(() => props.value === null || props.value === undefined)
</script>

<template>
  <component
    :is="props.to ? NuxtLink : 'div'"
    :to="props.to"
    :class="slots.root()"
  >
    <div class="flex items-center gap-3">
      <span
        v-if="props.icon"
        :class="slots.icon()"
      >
        <OIcon
          :name="props.icon"
          :size="18"
        />
      </span>
      <p class="min-w-0 text-sm leading-snug font-medium text-muted">
        {{ props.label }}
      </p>
    </div>
    <p class="font-display text-2xl tabular-nums text-ink">
      <template v-if="isUnknown">
        <span aria-hidden="true">—</span>
        <span class="sr-only">{{ $t('ui.stat.unknown') }}</span>
      </template>
      <template v-else>
        {{ props.value }}
      </template>
    </p>
    <p
      v-if="props.hint"
      class="-mt-1 text-xs leading-relaxed text-muted"
    >
      {{ props.hint }}
    </p>
  </component>
</template>
