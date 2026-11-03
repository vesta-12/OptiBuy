<script setup lang="ts">
import type { MenuItem } from '~/utils/menu'

/**
 * Account entry in the header: avatar (+ name on desktop) opening a menu built by the layout
 * (account, organization, language, sign-out…). The trigger always has an accessible name.
 */
const props = withDefaults(defineProps<{
  name: string
  /** Second line: organization and role. */
  subtitle?: string
  items: MenuItem[]
  compact?: boolean
}>(), {
  subtitle: undefined,
  compact: false,
})
</script>

<template>
  <ODropdownMenu
    :items="props.items"
    :label="$t('shell.account.menu')"
  >
    <template #trigger>
      <button
        type="button"
        class="flex min-h-11 items-center gap-2.5 rounded-control px-1.5 py-1 text-start transition-colors duration-short hover:bg-canvas"
        :aria-label="$t('shell.account.open', { name: props.name })"
      >
        <OAvatar
          :name="props.name"
          size="md"
        />
        <span
          v-if="!props.compact"
          class="hidden min-w-0 @5xl:block"
        >
          <span class="block max-w-40 truncate text-sm font-semibold text-ink">{{ props.name }}</span>
          <span
            v-if="props.subtitle"
            class="block max-w-40 truncate text-xs text-muted"
          >{{ props.subtitle }}</span>
        </span>
        <OIcon
          v-if="!props.compact"
          name="down"
          :size="16"
          class="hidden text-muted @5xl:block"
        />
      </button>
    </template>
  </ODropdownMenu>
</template>
