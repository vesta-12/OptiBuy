<script setup lang="ts">
import type { IconName } from '~/utils/icons'
import { tv, type VariantProps } from '~/utils/variants'

/**
 * Inline notice (UI kit `.inline-alert`). Text explains the state; color and icon only reinforce it.
 * `error`/`warn` use role="alert" (announced at once), `info`/`success` use role="status".
 * `dismissible` only emits `close` — the parent decides whether to hide the alert.
 */
const alert = tv({
  slots: {
    root: 'flex items-start gap-3 rounded-component border border-transparent p-3.5 text-sm leading-relaxed',
    icon: 'grid size-8 shrink-0 place-items-center rounded-control bg-surface',
    title: 'font-semibold',
  },
  variants: {
    tone: {
      info: { root: 'bg-mint', icon: 'text-action', title: 'text-action' },
      success: { root: 'bg-success-bg', icon: 'text-success', title: 'text-success' },
      warn: { root: 'bg-warn-bg', icon: 'text-warn', title: 'text-warn' },
      error: { root: 'bg-error-bg', icon: 'text-error', title: 'text-error' },
    },
  },
  defaultVariants: { tone: 'info' },
})

type AlertVariants = VariantProps<typeof alert>
type AlertTone = NonNullable<AlertVariants['tone']>

const defaultIcons: Record<AlertTone, IconName> = {
  info: 'info',
  success: 'checkcircle',
  warn: 'question',
  error: 'circlealert',
}

const props = withDefaults(defineProps<{
  tone?: AlertTone
  title?: string
  /** Overrides the icon that matches the tone. */
  icon?: IconName
  dismissible?: boolean
}>(), {
  tone: 'info',
  title: undefined,
  icon: undefined,
  dismissible: false,
})

const emit = defineEmits<{ close: [] }>()

const slots = computed(() => alert({ tone: props.tone }))
const iconName = computed(() => props.icon ?? defaultIcons[props.tone])
const role = computed(() => (props.tone === 'error' || props.tone === 'warn' ? 'alert' : 'status'))
</script>

<template>
  <div
    :class="slots.root()"
    :role="role"
  >
    <span :class="slots.icon()">
      <OIcon
        :name="iconName"
        :size="18"
      />
    </span>
    <div class="min-w-0 flex-1 pt-1">
      <p
        v-if="props.title"
        :class="slots.title()"
      >
        {{ props.title }}
      </p>
      <div
        v-if="$slots.default"
        class="text-ink"
      >
        <slot />
      </div>
      <div
        v-if="$slots.actions"
        class="mt-3 flex flex-wrap items-center gap-2"
      >
        <slot name="actions" />
      </div>
    </div>
    <OButton
      v-if="props.dismissible"
      icon="x"
      :label="$t('common.close')"
      variant="ghost"
      size="sm"
      class="-my-1 -mr-1.5 shrink-0"
      @click="emit('close')"
    />
  </div>
</template>
