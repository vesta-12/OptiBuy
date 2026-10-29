<script setup lang="ts">
import type { IconName } from '~/utils/icons'
import { tv } from '~/utils/variants'

/**
 * Filter chip (UI kit `.chip`). Two modes:
 * - toggle (default): a button with `aria-pressed`, bound with `v-model:pressed`;
 * - `removable`: an active filter shown as a pill with a labelled remove button (emits `remove`).
 * Pressed uses the pear fill with dark ink — never white text on pear.
 */
const chip = tv({
  base: [
    'inline-flex min-h-9 items-center gap-1.5 rounded-control border px-3 py-1.5',
    'text-xs leading-tight font-medium whitespace-nowrap',
    'transition-[background-color,border-color,color] duration-short',
    'disabled:cursor-not-allowed disabled:opacity-50',
  ],
  variants: {
    pressed: {
      true: 'border-pear-ink/40 bg-pear text-pear-ink',
      false: 'border-line bg-surface text-ink hover:not-disabled:bg-canvas',
    },
  },
  defaultVariants: { pressed: false },
})

const pressed = defineModel<boolean>('pressed', { default: false })

const props = withDefaults(defineProps<{
  icon?: IconName
  /** Number of matches for this filter; hidden when undefined. */
  count?: number | string
  removable?: boolean
  /** Accessible name of the remove button, e.g. «Убрать фильтр: Молочное». */
  removeLabel?: string
  disabled?: boolean
}>(), {
  icon: undefined,
  count: undefined,
  removable: false,
  removeLabel: undefined,
  disabled: false,
})

const emit = defineEmits<{
  remove: []
}>()

const isActive = computed(() => props.removable || pressed.value)
const classes = computed(() => chip({ pressed: isActive.value }))
const countClasses = computed(() => [
  'min-w-5 rounded-control px-1.5 text-center text-xs tabular-nums',
  isActive.value ? 'bg-pear-ink/15 text-pear-ink' : 'bg-canvas text-muted',
])
</script>

<template>
  <span
    v-if="props.removable"
    :class="[classes, 'pe-1']"
  >
    <OIcon
      v-if="props.icon"
      :name="props.icon"
      :size="14"
    />
    <span><slot /></span>
    <span
      v-if="props.count !== undefined"
      :class="countClasses"
    >{{ props.count }}</span>
    <button
      type="button"
      class="inline-flex size-6 items-center justify-center rounded-control hover:not-disabled:bg-pear-ink/10 disabled:cursor-not-allowed"
      :aria-label="props.removeLabel ?? $t('overlays.removeFilter')"
      :disabled="props.disabled"
      @click="emit('remove')"
    >
      <OIcon
        name="x"
        :size="14"
      />
    </button>
  </span>
  <button
    v-else
    type="button"
    :class="classes"
    :aria-pressed="pressed"
    :disabled="props.disabled"
    @click="pressed = !pressed"
  >
    <OIcon
      v-if="props.icon"
      :name="props.icon"
      :size="14"
    />
    <slot />
    <span
      v-if="props.count !== undefined"
      :class="countClasses"
    >{{ props.count }}</span>
  </button>
</template>
