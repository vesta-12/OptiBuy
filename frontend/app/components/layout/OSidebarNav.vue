<script setup lang="ts">
import { isNavItemActive, type NavItem } from '~/utils/navigation'

/**
 * Desktop vertical navigation: logo on top, links, optional footer slot (theme toggle…).
 * The active link is derived from the current route (`aria-current="page"`); `activePath`
 * overrides it for previews and tests. Visual size is set by the parent (OAppShell).
 */
const props = withDefaults(defineProps<{
  items: NavItem[]
  /** Second group under a small heading (organization settings, reports…). */
  secondaryItems?: NavItem[]
  secondaryLabel?: string
  /** Overrides the route when deciding which item is active. */
  activePath?: string
}>(), {
  secondaryItems: () => [],
  secondaryLabel: undefined,
  activePath: undefined,
})

const emit = defineEmits<{
  select: [item: NavItem]
}>()

const route = useRoute()
const currentPath = computed(() => props.activePath ?? route.path)
</script>

<template>
  <aside class="flex w-58 shrink-0 flex-col border-r border-line bg-surface px-4 pt-7 pb-5">
    <OLogo class="mb-8 ms-3 h-8" />
    <nav
      data-tour="nav"
      :aria-label="$t('overlays.navPrimary')"
      class="flex min-h-0 flex-1 flex-col gap-6 overflow-x-hidden overflow-y-auto"
    >
      <ul class="grid gap-1.5">
        <li
          v-for="item in props.items"
          :key="item.to"
        >
          <NuxtLink
            :to="item.to"
            :aria-current="isNavItemActive(currentPath, item.to) ? 'page' : undefined"
            class="flex min-h-11 items-center gap-3 rounded-control px-4 py-2.5 text-sm font-medium text-muted transition-colors duration-short hover:bg-canvas hover:text-ink aria-[current=page]:bg-pear aria-[current=page]:text-pear-ink"
            @click="emit('select', item)"
          >
            <OIcon
              :name="item.icon"
              :size="20"
            />
            <span class="min-w-0 flex-1 truncate">{{ item.label }}</span>
            <span
              v-if="item.badge !== undefined"
              class="inline-flex min-w-5 items-center justify-center rounded-control bg-canvas px-1.5 text-xs text-ink tabular-nums"
            >{{ item.badge }}</span>
          </NuxtLink>
        </li>
      </ul>
      <div v-if="props.secondaryItems.length">
        <p
          v-if="props.secondaryLabel"
          class="mb-2 px-4 text-xs font-semibold tracking-wide text-muted uppercase"
        >
          {{ props.secondaryLabel }}
        </p>
        <ul class="grid gap-1">
          <li
            v-for="item in props.secondaryItems"
            :key="item.to"
          >
            <NuxtLink
              :to="item.to"
              :aria-current="isNavItemActive(currentPath, item.to) ? 'page' : undefined"
              class="flex min-h-10 items-center gap-3 rounded-control px-4 py-2.5 text-sm font-medium text-muted transition-colors duration-short hover:bg-canvas hover:text-ink aria-[current=page]:bg-pear aria-[current=page]:text-pear-ink"
              @click="emit('select', item)"
            >
              <OIcon
                :name="item.icon"
                :size="20"
              />
              <span class="min-w-0 flex-1 truncate">{{ item.label }}</span>
              <span
                v-if="item.badge !== undefined"
                class="inline-flex min-w-5 items-center justify-center rounded-control bg-canvas px-1.5 text-xs text-ink tabular-nums"
              >{{ item.badge }}</span>
            </NuxtLink>
          </li>
        </ul>
      </div>
    </nav>
    <div
      v-if="$slots.footer"
      class="mt-auto pt-6"
    >
      <slot name="footer" />
    </div>
  </aside>
</template>
