<script setup lang="ts">
import { DEMO_ROLES, homePathFor, roleDefinition, useDemoSession, type AccountKind } from '~/mocks/session'
import type { MenuItem } from '~/utils/menu'
import { cabinetNav } from '~/utils/navigation'

/**
 * App shell of one cabinet (cafe, supplier, OptiBuy staff) for the layouts.
 * The account, organization, branches and the cart are real (`GET /api/auth/me`, branches and cart API); the
 * pages' content are still demo data until their own tasks land. The role switcher in the
 * account menu exists only on the test stand (dev pages on) so reviewers can open every cabinet.
 */
const props = defineProps<{
  kind: AccountKind
}>()

const { t, locale, locales } = useI18n()
const { switchTo } = useLocaleSwitch()
const router = useRouter()
const route = useRoute()
const session = useDemoSession()
const realSession = useSession()
const branchStore = useBranches()
const { handle } = useErrorHandling()
const cart = useCart()
const mobileActions = useState('o-mobile-action-count', () => 0)
const tourControl = useTourControl()

// Screens that still run on demo data are listed on the test stand only (D-27).
const demoScreens = session.demoEnabled
// The badge of «Заявки» is the number of new applications (a list total, size 1); a failed load shows no badge.
const adminApi = useAdminApi()
const newApplications = ref(0)
const loadApplications = async () => {
  if (props.kind !== 'STAFF' || realSession.me.value?.staffRole !== 'OPERATOR') {
    return
  }
  try {
    newApplications.value = (await adminApi.applications.list({ status: 'NEW', size: 1 })).totalElements
  }
  catch {
    newApplications.value = 0
  }
}
watch(() => route.path, () => void loadApplications())
const nav = computed(() => cabinetNav(props.kind, t, session.can, demoScreens, { '/cart': cart.linesCount.value, '/admin/applications': newApplications.value }))
const secondaryLabel = computed(() => (props.kind === 'STAFF' ? t('shell.nav.serviceGroup') : t('shell.nav.organizationGroup')))

const branchId = computed({
  get: () => session.currentBranch.value?.id ?? null,
  set: (id) => {
    if (id) {
      session.setBranch(id)
    }
  },
})

const search = ref(typeof route.query.q === 'string' ? route.query.q : '')
const submitSearch = () => {
  const q = search.value.trim()
  router.push({ path: '/catalog', query: q ? { q } : {} })
}

// OptiBuy staff may also belong to an organization: in the admin area they are shown as staff.
const subtitle = computed(() => props.kind === 'STAFF' && !session.isDemo.value
  ? t('shell.roles.operator')
  : `${session.organization.value.name} · ${t(session.definition.value.labelKey)}`)

// Staff reach /admin from any cabinet, and staff with an organization of their own can go back to it.
const staffItems = computed<MenuItem[]>(() => {
  if (session.isDemo.value || !realSession.me.value?.staffRole) {
    return []
  }
  const own = realSession.activeMembership.value
  const target = props.kind !== 'STAFF'
    ? { id: 'admin-area', label: t('shell.account.adminArea'), icon: 'shield' as const, to: '/admin' }
    : own ? { id: 'org-cabinet', label: t('shell.account.orgCabinet'), icon: 'store' as const, to: homePathFor(own.organizationType) } : null
  return target ? [{ ...target }, { type: 'separator', id: 'sep-staff' }] : []
})

const accountItems = computed<MenuItem[]>(() => [
  { type: 'label', id: 'who', label: subtitle.value },
  ...staffItems.value,
  { id: 'account', label: t('shell.account.profile'), icon: 'user', to: '/account' },
  { id: 'security', label: t('shell.account.security'), icon: 'lock', to: '/account/security' },
  { type: 'separator', id: 'sep-lang' },
  { type: 'label', id: 'lang', label: t('shell.account.language') },
  ...locales.value.map((option): MenuItem => ({
    id: `lang-${option.code}`,
    label: option.name ?? option.code,
    checked: locale.value === option.code,
    onSelect: () => {
      switchTo(option.code === 'kk' ? 'kk' : 'ru')
    },
  })),
  // Role switcher: the test stand only (NUXT_PUBLIC_DEV_PAGES); real accounts never see it.
  ...(session.demoEnabled
    ? [
        { type: 'separator', id: 'sep-demo' } as MenuItem,
        { type: 'label', id: 'demo', label: t('shell.demo.roleSwitch') } as MenuItem,
        ...DEMO_ROLES.map((role): MenuItem => ({
          id: `role-${role}`,
          label: t(roleDefinition(role).labelKey),
          checked: session.isDemo.value && session.role.value === role,
          onSelect: () => {
            session.setRole(role)
            router.push(homePathFor(roleDefinition(role).kind))
          },
        })),
      ]
    : []),
  // First-run hints exist for the cafe and supplier cabinets only.
  ...(props.kind !== 'STAFF' && realSession.me.value
    ? [
        { type: 'separator', id: 'sep-tour' } as MenuItem,
        { id: 'tour-restart', label: t('tour.menu.restart'), icon: 'info', onSelect: () => tourControl.restart() } as MenuItem,
      ]
    : []),
  { type: 'separator', id: 'sep-out' },
  { id: 'logout', label: t('shell.account.logout'), icon: 'external', danger: true, onSelect: signOut },
])

const signOut = async () => {
  try {
    await realSession.logout()
  }
  catch (error) {
    handle(error, { title: t('shell.account.logoutFailed') })
  }
  session.clearDemo()
  branchStore.reset()
  // D-42: a full page load, so the next screen is the landing page (the admin build: the sign-in page).
  await navigateTo(useRuntimeConfig().public.appMode === 'admin' ? '/auth/login' : '/welcome', { external: true, replace: true })
}

// The nav badge counts the lines of the cart of the current branch.
onMounted(() => {
  void loadApplications()
  if (props.kind === 'CAFE') {
    cart.load().catch(() => undefined)
  }
})
</script>

<template>
  <OAppShell
    :items="nav.primary"
    :secondary-items="nav.secondary"
    :secondary-label="secondaryLabel"
    :mobile-items="nav.mobile"
    :hide-mobile-action="mobileActions === 0"
  >
    <template #header>
      <OBranchSwitcher
        v-if="props.kind === 'CAFE' && session.branches.value.length"
        v-model="branchId"
        :branches="session.branches.value"
        :manage-to="session.can('BRANCHES_MANAGE') ? '/org/branches' : undefined"
        class="max-w-64 shrink"
      />
      <form
        v-if="props.kind === 'CAFE'"
        role="search"
        class="min-w-0 flex-1"
        @submit.prevent="submitSearch"
      >
        <OInput
          v-model="search"
          type="search"
          icon-left="search"
          :placeholder="t('shell.search.placeholder')"
          :label="t('shell.search.label')"
          class="max-w-xl [&_label]:sr-only"
        />
      </form>
      <div class="ms-auto flex shrink-0 items-center gap-2">
        <OThemeToggle />
        <OAccountMenu
          :name="session.me.value.displayName"
          :subtitle="subtitle"
          :items="accountItems"
        />
      </div>
    </template>

    <template #mobile-header>
      <OBranchSwitcher
        v-if="props.kind === 'CAFE' && session.branches.value.length"
        v-model="branchId"
        :branches="session.branches.value"
        :manage-to="session.can('BRANCHES_MANAGE') ? '/org/branches' : undefined"
        compact
        class="min-w-0 shrink"
      />
      <OAccountMenu
        :name="session.me.value.displayName"
        :subtitle="subtitle"
        :items="accountItems"
        compact
      />
    </template>

    <template #mobile-action>
      <div id="o-mobile-action" />
    </template>

    <slot />
  </OAppShell>
</template>
