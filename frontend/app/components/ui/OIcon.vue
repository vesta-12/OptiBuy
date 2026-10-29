<script setup lang="ts">
import { iconPaths, type IconName } from '~/utils/icons'

/**
 * Outline icon from the approved UI kit set (24×24, stroke = currentColor).
 * `tone` adds the C-direction tonal backdrop. Decorative by default (aria-hidden);
 * pass `label` when the icon alone carries meaning.
 */
const props = withDefaults(defineProps<{
  name: IconName
  size?: number
  tone?: 'none' | 'mint' | 'pear' | 'success' | 'warn' | 'error'
  label?: string
}>(), {
  size: 18,
  tone: 'none',
  label: undefined,
})

const toneClass = {
  none: '',
  mint: 'bg-mint text-action',
  pear: 'bg-pear text-pear-ink',
  success: 'bg-success-bg text-success',
  warn: 'bg-warn-bg text-warn',
  error: 'bg-error-bg text-error',
} as const
</script>

<template>
  <span
    class="inline-flex shrink-0 items-center justify-center"
    :class="[toneClass[props.tone], props.tone !== 'none' && 'rounded-control p-2']"
  >
    <!-- eslint-disable vue/no-v-html -- static, trusted paths from utils/icons.ts; never user input -->
    <svg
      :width="props.size"
      :height="props.size"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      stroke-width="1.8"
      stroke-linecap="round"
      stroke-linejoin="round"
      :role="props.label ? 'img' : undefined"
      :aria-label="props.label"
      :aria-hidden="props.label ? undefined : 'true'"
      focusable="false"
      v-html="iconPaths[props.name]"
    />
    <!-- eslint-enable vue/no-v-html -->
  </span>
</template>
