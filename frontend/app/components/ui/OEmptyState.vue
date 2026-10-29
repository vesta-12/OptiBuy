<script setup lang="ts">
import type { IconName } from '~/utils/icons'

/**
 * Empty / failure state: icon on a tonal backdrop, title, description, optional actions.
 * `kind` sets the default icon, tone and copy (`feedback.empty.*`).
 * Contract §9: `offline` and `error` use the warn / error tone and never a success look —
 * a lost connection must not read as «saved» or «done».
 */
type EmptyKind = 'nothing-found' | 'no-data' | 'error' | 'offline'

const kinds = {
  'nothing-found': { icon: 'search', backdrop: 'bg-pear text-pear-ink', key: 'nothingFound' },
  'no-data': { icon: 'package', backdrop: 'bg-mint text-action', key: 'noData' },
  'error': { icon: 'circlealert', backdrop: 'bg-error-bg text-error', key: 'error' },
  'offline': { icon: 'wifi', backdrop: 'bg-warn-bg text-warn', key: 'offline' },
} as const satisfies Record<EmptyKind, { icon: IconName, backdrop: string, key: string }>

const props = withDefaults(defineProps<{
  kind?: EmptyKind
  /** Defaults to the copy for `kind`. */
  title?: string
  description?: string
  /** Overrides the icon of `kind`. */
  icon?: IconName
}>(), {
  kind: 'no-data',
  title: undefined,
  description: undefined,
  icon: undefined,
})

const config = computed(() => kinds[props.kind])
// Failures are announced; offline is a status. Plain "nothing here" states stay silent.
const role = computed(() => {
  if (props.kind === 'error') {
    return 'alert'
  }
  return props.kind === 'offline' ? 'status' : undefined
})
</script>

<template>
  <div
    class="mx-auto flex max-w-md flex-col items-center gap-2 px-4 py-8 text-center"
    :role="role"
  >
    <span
      class="mb-3 grid size-16 place-items-center rounded-component"
      :class="config.backdrop"
    >
      <OIcon
        :name="props.icon ?? config.icon"
        :size="28"
      />
    </span>
    <p class="font-display text-base font-semibold text-ink">
      {{ props.title ?? $t(`feedback.empty.${config.key}.title`) }}
    </p>
    <p class="text-sm leading-relaxed text-muted">
      {{ props.description ?? $t(`feedback.empty.${config.key}.description`) }}
    </p>
    <div
      v-if="$slots.actions"
      class="mt-3 flex flex-wrap items-center justify-center gap-2"
    >
      <slot name="actions" />
    </div>
  </div>
</template>
