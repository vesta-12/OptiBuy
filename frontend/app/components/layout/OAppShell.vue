<script setup lang="ts">
import { defaultNavItems, type NavItem } from '~/utils/navigation'

/**
 * Responsive app shell (UI guide §4). OPEN-08: final navigation and screens are not agreed —
 * this is only the UI-kit skeleton.
 * - desktop: sidebar + top header (slot `#header`, e.g. search) + main;
 * - mobile: top bar (logo + `#mobile-header`) + main + ONE combined bottom bar: the pinned
 *   action (`#mobile-action`) sits directly above the bottom navigation. Never two overlapping bars.
 *
 * The layout switches on the width of the shell itself (container query at 48rem), not of the
 * window, and uses `sticky` instead of `fixed`. That is what lets `contained` previews (a framed
 * demo at any width) behave exactly like the real page. `contained` only changes who scrolls:
 * the page (default) or the main area inside a fixed-height parent.
 */
const props = withDefaults(defineProps<{
  /** Navigation items; defaults to Главная / Каталог / Поставщики / Закупки. */
  items?: NavItem[]
  /** Sidebar-only second group (desktop). */
  secondaryItems?: NavItem[]
  secondaryLabel?: string
  /** Bottom navigation items (mobile); defaults to `items`. Keep it at 5 or fewer. */
  mobileItems?: NavItem[]
  /** Keep the #mobile-action area in the DOM but hidden (teleport target while no page uses it). */
  hideMobileAction?: boolean
  /** Fill a fixed-height parent and scroll `main` inside it instead of the whole page. */
  contained?: boolean
  /** Overrides the route when deciding which nav item is active (previews, tests). */
  activePath?: string
}>(), {
  items: undefined,
  secondaryItems: () => [],
  secondaryLabel: undefined,
  mobileItems: undefined,
  hideMobileAction: false,
  contained: false,
  activePath: undefined,
})

const emit = defineEmits<{
  select: [item: NavItem]
}>()

const { t } = useI18n()
const navItems = computed(() => props.items ?? defaultNavItems(t))
const bottomItems = computed(() => props.mobileItems ?? navItems.value)
</script>

<template>
  <div
    class="@container"
    :class="props.contained ? 'h-full' : 'min-h-dvh'"
  >
    <div
      class="flex bg-canvas text-ink"
      :class="props.contained ? 'h-full overflow-hidden' : 'min-h-dvh'"
    >
      <div
        class="hidden shrink-0 @3xl:block"
        :class="props.contained ? 'h-full' : 'sticky top-0 h-dvh'"
      >
        <OSidebarNav
          :items="navItems"
          :secondary-items="props.secondaryItems"
          :secondary-label="props.secondaryLabel"
          :active-path="props.activePath"
          class="h-full"
          @select="emit('select', $event)"
        >
          <template
            v-if="$slots['sidebar-footer']"
            #footer
          >
            <slot name="sidebar-footer" />
          </template>
        </OSidebarNav>
      </div>

      <div
        class="flex min-w-0 flex-1 flex-col"
        :class="props.contained && 'min-h-0'"
      >
        <header class="sticky top-0 z-20 flex items-center gap-3 border-b border-line bg-surface px-4 py-3 @3xl:hidden">
          <OLogo class="h-7 shrink-0" />
          <div
            v-if="$slots['mobile-header']"
            class="flex min-w-0 flex-1 items-center justify-end gap-2"
          >
            <slot name="mobile-header" />
          </div>
        </header>

        <header
          v-if="$slots.header"
          class="sticky top-0 z-20 hidden h-20 shrink-0 items-center gap-4 border-b border-line bg-surface px-8 @3xl:flex"
        >
          <slot name="header" />
        </header>

        <component
          :is="props.contained ? 'div' : 'main'"
          class="min-w-0 flex-1 px-4 py-6 @3xl:px-8 @3xl:py-8"
          :class="props.contained && 'overflow-y-auto'"
        >
          <slot />
        </component>

        <div class="sticky bottom-0 z-20 border-t border-line bg-surface @3xl:hidden">
          <div
            v-if="$slots['mobile-action']"
            v-show="!props.hideMobileAction"
            class="px-4 pt-3"
          >
            <slot name="mobile-action" />
          </div>
          <OBottomNav
            :items="bottomItems"
            :active-path="props.activePath"
            @select="emit('select', $event)"
          />
        </div>
      </div>
    </div>
  </div>
</template>
