<script setup lang="ts">
import { useDemoSession } from '~/mocks/session'
import { cabinetNav } from '~/utils/navigation'

/**
 * «Ещё» on phones: every section that does not fit the bottom navigation, grouped like the sidebar.
 * Desktop users reach the same links from the sidebar, so the page is mobile-first.
 * The cabinet layout is chosen by middleware/cabinet.global.ts.
 */
const { t } = useI18n()
const session = useDemoSession()
useHead({ title: () => t('shell.more.title') })

const nav = computed(() => cabinetNav(session.kind.value, t, session.can, session.demoEnabled))
const groups = computed(() => [
  // Only what the bottom navigation does not already show.
  {
    id: 'sections',
    title: t('shell.more.sections'),
    items: [...nav.value.primary, ...nav.value.secondary].filter(item => !nav.value.mobile.some(m => m.to === item.to)),
  },
  {
    id: 'account',
    title: t('shell.more.account'),
    items: session.demoEnabled
      ? [
          { to: '/account', label: t('shell.account.profile'), icon: 'user' as const },
          { to: '/account/security', label: t('shell.account.security'), icon: 'lock' as const },
        ]
      : [],
  },
].filter(group => group.items.length > 0))
</script>

<template>
  <div>
    <OPageHeader :title="t('shell.more.title')" />
    <div class="grid gap-6">
      <section
        v-for="group in groups"
        :key="group.id"
        :aria-labelledby="`more-${group.id}`"
      >
        <h2
          :id="`more-${group.id}`"
          class="mb-2 px-1 text-xs font-semibold tracking-wide text-muted uppercase"
        >
          {{ group.title }}
        </h2>
        <ul class="divide-y divide-line overflow-hidden rounded-component border border-line bg-surface">
          <li
            v-for="item in group.items"
            :key="item.to"
          >
            <NuxtLink
              :to="item.to"
              class="flex min-h-14 items-center gap-3 px-4 py-3 text-sm font-medium text-ink transition-colors duration-short hover:bg-canvas"
            >
              <span class="grid size-9 place-items-center rounded-control bg-mint text-action">
                <OIcon
                  :name="item.icon"
                  :size="18"
                />
              </span>
              <span class="min-w-0 flex-1 truncate">{{ item.label }}</span>
              <OIcon
                name="chevron"
                :size="18"
                class="text-muted"
              />
            </NuxtLink>
          </li>
        </ul>
      </section>
    </div>
  </div>
</template>
