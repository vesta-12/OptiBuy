<script setup lang="ts">
import { tv, type VariantProps } from '~/utils/variants'

/**
 * Placeholder while content loads. Purely decorative (aria-hidden): announce the loading
 * state once on the container (aria-busy / OSpinner), not per skeleton.
 * Numbers are px; strings are any CSS length («60%», «8rem»). Reduced motion is handled globally.
 */
const skeleton = tv({
  base: 'block shrink-0 animate-pulse bg-line',
  variants: {
    shape: {
      line: 'rounded-control',
      block: 'rounded-component',
      circle: 'rounded-control',
    },
  },
  defaultVariants: { shape: 'line' },
})

type SkeletonVariants = VariantProps<typeof skeleton>

const props = withDefaults(defineProps<{
  shape?: SkeletonVariants['shape']
  width?: string | number
  height?: string | number
}>(), {
  shape: 'line',
  width: undefined,
  height: undefined,
})

const fallbackSize = {
  line: { width: '100%', height: '0.75rem' },
  block: { width: '100%', height: '6rem' },
  circle: { width: '2.5rem', height: '2.5rem' },
} as const

const toCss = (value: string | number | undefined) => (typeof value === 'number' ? `${value}px` : value)

// A circle given only one dimension stays round.
const style = computed(() => {
  const isCircle = props.shape === 'circle'
  const fallback = fallbackSize[props.shape]
  return {
    width: toCss(props.width) ?? (isCircle ? toCss(props.height) : undefined) ?? fallback.width,
    height: toCss(props.height) ?? (isCircle ? toCss(props.width) : undefined) ?? fallback.height,
  }
})
</script>

<template>
  <span
    aria-hidden="true"
    :class="skeleton({ shape: props.shape })"
    :style="style"
  />
</template>
