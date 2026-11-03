<script setup lang="ts">
import {
  DropdownMenuCheckboxItem,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuPortal,
  DropdownMenuRoot,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from 'reka-ui'
import type { MenuItem } from '~/utils/menu'

/**
 * Action menu on Reka DropdownMenu (arrow keys, type-ahead, Esc returns focus to the trigger).
 * Slot `#trigger` is ONE focusable element (a button): the menu is not reachable otherwise.
 * `items` is data (`~/utils/menu`): `to` renders the item as a link, `checked` makes it a checkbox,
 * `danger` marks a destructive action, `onSelect` runs the action. `label` names the menu for
 * assistive tech. A menu is for secondary actions; the primary action stays a visible button.
 */
const props = withDefaults(defineProps<{
  items: MenuItem[]
  /** Accessible name of the opened menu. */
  label: string
  align?: 'start' | 'center' | 'end'
  side?: 'top' | 'right' | 'bottom' | 'left'
}>(), {
  align: 'end',
  side: 'bottom',
})

type ActionItem = Extract<MenuItem, { type?: 'item' }>

const NuxtLink = resolveComponent('NuxtLink')

const itemClasses = (item: ActionItem) => [
  'flex min-h-10 w-full cursor-pointer items-center gap-3 rounded-control px-3 py-2 text-left text-sm no-underline',
  'outline-hidden select-none transition-colors duration-short',
  'focus-visible:ring-2 focus-visible:ring-focus focus-visible:ring-inset',
  'data-disabled:cursor-not-allowed data-disabled:opacity-50',
  item.danger ? 'text-error data-highlighted:bg-error-bg' : 'text-ink data-highlighted:bg-canvas',
]

// A disabled link must not navigate, so it renders as a plain (disabled) item.
const itemBindings = (item: ActionItem) => {
  const base = { disabled: item.disabled, textValue: item.label }
  if (item.checked !== undefined) {
    return { ...base, modelValue: item.checked }
  }
  return item.to && !item.disabled ? { ...base, as: NuxtLink, to: item.to } : base
}
</script>

<template>
  <DropdownMenuRoot>
    <DropdownMenuTrigger as-child>
      <slot name="trigger" />
    </DropdownMenuTrigger>
    <DropdownMenuPortal>
      <DropdownMenuContent
        :side="props.side"
        :align="props.align"
        :side-offset="8"
        :collision-padding="16"
        :aria-label="props.label"
        class="z-60 max-h-(--reka-dropdown-menu-content-available-height) min-w-56 max-w-[calc(100vw-2rem)] overflow-y-auto rounded-field border border-line bg-surface p-1.5 text-ink shadow-lift transition-opacity duration-short outline-none starting:opacity-0"
      >
        <template
          v-for="item in props.items"
          :key="item.id"
        >
          <DropdownMenuSeparator
            v-if="item.type === 'separator'"
            class="mx-1 my-1.5 h-px bg-line"
          />
          <DropdownMenuLabel
            v-else-if="item.type === 'label'"
            class="px-3 pt-2 pb-1 text-xs font-semibold text-muted"
          >
            {{ item.label }}
          </DropdownMenuLabel>
          <component
            :is="item.checked === undefined ? DropdownMenuItem : DropdownMenuCheckboxItem"
            v-else
            v-bind="itemBindings(item)"
            :class="itemClasses(item)"
            @select="item.onSelect?.()"
          >
            <OIcon
              v-if="item.icon"
              :name="item.icon"
              :size="17"
              :class="['shrink-0', !item.danger && 'text-muted']"
            />
            <span class="min-w-0 flex-1">
              <span class="block font-medium">{{ item.label }}</span>
              <span
                v-if="item.hint"
                class="block text-xs font-normal text-muted"
              >{{ item.hint }}</span>
            </span>
            <OIcon
              v-if="item.checked"
              name="check"
              :size="16"
              class="shrink-0 text-action"
            />
            <span
              v-else-if="item.checked === false"
              class="size-4 shrink-0"
              aria-hidden="true"
            />
          </component>
        </template>
      </DropdownMenuContent>
    </DropdownMenuPortal>
  </DropdownMenuRoot>
</template>
