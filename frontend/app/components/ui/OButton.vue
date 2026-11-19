<script setup lang="ts">
import { FORM_SUBMITTING, isFormSubmitting } from '~/utils/forms'
import type { IconName } from '~/utils/icons'
import { tv, type VariantProps } from '~/utils/variants'

/**
 * Capsule action button (Expressive Flow C). Renders <button>, <a> or <NuxtLink>.
 * Never put white text on pear: the pear variant uses dark ink.
 * Icon-only buttons must get an accessible `label`.
 *
 * Loading state (spinner + `aria-busy`, disabled against double clicks) comes from any of:
 * - the explicit `loading` prop;
 * - an async `@click`: if the handler returns a Promise the button is busy until it settles;
 * - being a submit button of a form that is submitting: inside <OForm> (injected) or outside it,
 *   linked with the native `form="<id>"` attribute (side-sheet footers) to an <OForm id="<id>">.
 */
const button = tv({
  base: [
    'inline-flex items-center justify-center gap-2 rounded-control border border-transparent',
    'font-semibold leading-tight text-center no-underline select-none',
    'transition-[background-color,border-color,transform,box-shadow] duration-short',
    'active:not-disabled:translate-y-px disabled:cursor-not-allowed disabled:opacity-50',
  ],
  variants: {
    variant: {
      primary: 'bg-action text-on-action hover:not-disabled:bg-hover',
      secondary: 'bg-surface border-line-strong text-ink hover:not-disabled:bg-canvas',
      tonal: 'bg-mint text-action hover:not-disabled:bg-line',
      pear: 'bg-pear text-pear-ink hover:not-disabled:bg-pear-hover',
      ghost: 'bg-transparent text-action hover:not-disabled:bg-tint',
      danger: 'bg-error-bg text-error hover:not-disabled:brightness-95',
    },
    size: {
      sm: 'min-h-9 px-3 py-2 text-xs',
      md: 'min-h-11 px-4 py-2.5 text-sm',
      lg: 'min-h-13 px-6 py-3 text-base',
    },
    iconOnly: { true: 'px-0' },
    block: { true: 'w-full' },
  },
  compoundVariants: [
    { iconOnly: true, size: 'sm', class: 'w-9' },
    { iconOnly: true, size: 'md', class: 'w-11' },
    { iconOnly: true, size: 'lg', class: 'w-13' },
  ],
  defaultVariants: { variant: 'primary', size: 'md' },
})

type ButtonVariants = VariantProps<typeof button>
type ClickHandler = (event: MouseEvent) => unknown

const props = withDefaults(defineProps<{
  variant?: ButtonVariants['variant']
  size?: ButtonVariants['size']
  type?: 'button' | 'submit' | 'reset'
  to?: string
  href?: string
  iconLeft?: IconName
  iconRight?: IconName
  /** Icon-only button: `label` is required and becomes aria-label. */
  icon?: IconName
  label?: string
  block?: boolean
  loading?: boolean
  disabled?: boolean
  /** Declared as a prop (not a fallthrough attr) so the returned Promise can drive the loading state. */
  onClick?: ClickHandler | ClickHandler[]
}>(), {
  variant: 'primary',
  size: 'md',
  type: 'button',
  to: undefined,
  href: undefined,
  iconLeft: undefined,
  iconRight: undefined,
  icon: undefined,
  label: undefined,
  block: false,
  loading: false,
  disabled: false,
  onClick: undefined,
})

const attrs = useAttrs()
const injectedSubmitting = inject(FORM_SUBMITTING, null)

const pending = ref(false)
let pendingCount = 0
let unmounted = false
onBeforeUnmount(() => {
  unmounted = true
})

const handleClick = (event: MouseEvent) => {
  const handlers = [props.onClick].flat().filter((handler): handler is ClickHandler => typeof handler === 'function')
  const promises = handlers
    .map(handler => handler(event))
    .filter((result): result is PromiseLike<unknown> => typeof (result as PromiseLike<unknown> | undefined)?.then === 'function')
  if (!promises.length) {
    return
  }
  pendingCount += 1
  pending.value = true
  void Promise.allSettled(promises).then(() => {
    pendingCount -= 1
    if (!unmounted && pendingCount === 0) {
      pending.value = false
    }
  })
}

const formSubmitting = computed(() => {
  if (props.type !== 'submit' || isLink.value) {
    return false
  }
  const linkedFormId = typeof attrs.form === 'string' ? attrs.form : undefined
  return linkedFormId ? isFormSubmitting(linkedFormId) : Boolean(injectedSubmitting?.value)
})
const busy = computed(() => props.loading || pending.value || formSubmitting.value)

const iconSize = computed(() => (props.size === 'sm' ? 15 : 17))
const isLink = computed(() => Boolean(props.to || props.href))
const component = computed(() => {
  if (props.to) {
    return resolveComponent('NuxtLink')
  }
  return props.href ? 'a' : 'button'
})

const classes = computed(() => button({
  variant: props.variant,
  size: props.size,
  iconOnly: Boolean(props.icon),
  block: props.block,
}))
</script>

<template>
  <component
    :is="component"
    :class="classes"
    :to="props.to"
    :href="props.href"
    :type="isLink ? undefined : props.type"
    :disabled="isLink ? undefined : props.disabled || busy"
    :aria-disabled="isLink && props.disabled ? 'true' : undefined"
    :aria-busy="busy ? 'true' : undefined"
    :aria-label="props.icon ? props.label : undefined"
    @click="handleClick"
  >
    <OIcon
      v-if="busy"
      name="loader"
      :size="iconSize"
      class="animate-spin"
    />
    <OIcon
      v-else-if="props.icon"
      :name="props.icon"
      :size="iconSize"
    />
    <OIcon
      v-else-if="props.iconLeft"
      :name="props.iconLeft"
      :size="iconSize"
    />
    <slot v-if="!props.icon" />
    <OIcon
      v-if="props.iconRight && !props.icon"
      :name="props.iconRight"
      :size="iconSize"
    />
  </component>
</template>
