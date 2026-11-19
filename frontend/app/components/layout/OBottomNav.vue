<script setup lang="ts">
import { isNavItemActive, type NavItem } from '~/utils/navigation'

/**
 * Mobile bottom navigation (same items as the sidebar). Respects the iOS home-indicator
 * safe area. It is the bottom half of ONE combined bar in OAppShell — a pinned action, if any,
 * sits directly above it, never as a second overlapping bar.
 */
const props = withDefaults(defineProps<{
  items: NavItem[]
  /** Overrides the route when deciding which item is active. */
  activePath?: string
}>(), {
  activePath: undefined,
})

const emit = defineEmits<{
  select: [item: NavItem]
}>()

const route = useRoute()
const currentPath = computed(() => props.activePath ?? route.path)
</script>

<template>
  <nav
    data-tour="nav"
    :aria-label="$t('overlays.navMobile')"
    class="bg-surface pt-2 pb-[env(safe-area-inset-bottom)]"
  >
    <ul class="grid auto-cols-fr grid-flow-col gap-1 px-1">
      <li
        v-for="item in props.items"
        :key="item.to"
        class="flex"
      >
        <NuxtLink
          :to="item.to"
          :aria-current="isNavItemActive(currentPath, item.to) ? 'page' : undefined"
          class="group flex min-h-14 w-full flex-col items-center justify-center gap-1 rounded-field px-0.5 text-xs font-medium text-muted transition-colors duration-short aria-[current=page]:text-ink"
          @click="emit('select', item)"
        >
          <span class="relative inline-flex h-7 w-12 items-center justify-center rounded-control transition-colors duration-short group-aria-[current=page]:bg-pear group-aria-[current=page]:text-pear-ink">
            <OIcon
              :name="item.icon"
              :size="20"
            />
            <span
              v-if="item.badge !== undefined"
              class="absolute -top-1 -right-0.5 inline-flex min-w-4 items-center justify-center rounded-control bg-action px-1 text-xs leading-4 text-on-action tabular-nums"
            >{{ item.badge }}</span>
          </span>
          <span class="max-w-full truncate">{{ item.label }}</span>
        </NuxtLink>
      </li>
    </ul>
  </nav>
</template>
