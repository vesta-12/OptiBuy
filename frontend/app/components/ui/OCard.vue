<script setup lang="ts">
import { tv, type VariantProps } from '~/utils/variants'

/**
 * Surface card. Radii are the two named C sizes (`component` 26/10, `screen-card` 28/12) or `panel`.
 * `interactive` adds the hover lift — render it as `a`/`button` (or nest a real link) so it is
 * reachable by keyboard; a plain div with `interactive` is only a visual affordance.
 * With `padding="none"` the content is clipped to the asymmetric radius (e.g. full-bleed imagery).
 */
const card = tv({
  base: 'relative flex min-w-0 flex-col gap-3 border text-left text-ink',
  variants: {
    variant: {
      plain: 'border-line bg-surface shadow-soft',
      mint: 'border-transparent bg-mint',
      pear: 'border-transparent bg-pear text-pear-ink',
      outline: 'border-line-strong bg-transparent',
    },
    radius: {
      'component': 'rounded-component',
      'screen-card': 'rounded-screen-card',
      'panel': 'rounded-panel',
    },
    padding: {
      none: 'overflow-hidden',
      sm: 'p-3',
      md: 'p-4 md:p-5',
      lg: 'p-5 md:p-8',
    },
    interactive: {
      true: [
        'cursor-pointer no-underline transition-[box-shadow,translate] duration-short',
        'hover:-translate-y-0.5 hover:shadow-lift active:translate-y-0',
      ],
    },
  },
  defaultVariants: { variant: 'plain', radius: 'component', padding: 'md' },
})

type CardVariants = VariantProps<typeof card>

const props = withDefaults(defineProps<{
  variant?: CardVariants['variant']
  radius?: CardVariants['radius']
  padding?: CardVariants['padding']
  interactive?: boolean
  /** Root tag: `div` by default; `a`, `button`, `article`, `section`, `li`… */
  as?: string
}>(), {
  variant: 'plain',
  radius: 'component',
  padding: 'md',
  interactive: false,
  as: 'div',
})

const classes = computed(() => card({
  variant: props.variant,
  radius: props.radius,
  padding: props.padding,
  interactive: props.interactive,
}))
</script>

<template>
  <component
    :is="props.as"
    :class="classes"
    :type="props.as === 'button' ? 'button' : undefined"
  >
    <div
      v-if="$slots.header"
      class="flex flex-wrap items-start justify-between gap-x-3 gap-y-2"
    >
      <slot name="header" />
    </div>
    <slot />
    <div
      v-if="$slots.footer"
      class="mt-auto flex flex-wrap items-center gap-2 border-t border-line pt-3"
    >
      <slot name="footer" />
    </div>
  </component>
</template>
