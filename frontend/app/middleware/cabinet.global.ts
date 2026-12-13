import { DEMO_ROLES, useDemoRole, useDemoSession, type DemoRole } from '~/mocks/session'
import { parseAppMode } from '~/utils/app-mode'
import { guardDecision, isInCabinetPath, matches, requiredKind } from '~/utils/route-guard'
import { homePathFor, type AccountKind } from '~/utils/session'

/**
 * Route guard (F-AUTH-03, F-ORG-01); the rules live in `utils/route-guard.ts`:
 *  - a visitor is sent to the sign-in page (and returns to the page he asked for);
 *  - a signed-in user without an organization goes to onboarding;
 *  - each account stays inside its own cabinet: /supplier/** for suppliers, the rest for cafes;
 *    OptiBuy staff (`me.staffRole`) may always open /admin/**, even with an organization of their own;
 *  - D-42: the build mode (`public`/`admin`/`all`) closes the other side; a temporary password locks everything but the
 *    password page; a guest whose session expired gets the landing page;
 *  - screens that still run on demo data show a «скоро» page unless the test stand is on.
 * The server is the real guard (401/403/404); this only saves a round trip and hides foreign screens.
 * On the test stand (dev pages on) a reviewer may pick a demo role (`?demoRole=…`), which skips the session.
 */
const LAYOUTS: Record<AccountKind, 'cafe' | 'supplier' | 'admin'> = { CAFE: 'cafe', SUPPLIER: 'supplier', STAFF: 'admin' }

export default defineNuxtRouteMiddleware(async (to) => {
  const demo = useDemoRole()
  // Shareable review links (test stand only): ?demoRole=SUPPLIER_OWNER opens the page as that demo role.
  const demoQuery = to.query.demoRole
  if (demo.enabled && typeof demoQuery === 'string' && DEMO_ROLES.includes(demoQuery as DemoRole)) {
    demo.set(demoQuery as DemoRole)
  }

  if (demo.role.value) {
    const required = requiredKind(to.path)
    const demoKind = useDemoSession().kind.value
    if (required && required !== demoKind) {
      return navigateTo(homePathFor(demoKind), { replace: true })
    }
    if (isInCabinetPath(to.path)) {
      setPageLayout(LAYOUTS[demoKind])
    }
    return
  }

  // D-42: decided before the session is read, so the public build answers 404 for /admin even while the backend sleeps.
  const appMode = parseAppMode(useRuntimeConfig().public.appMode)
  if (appMode === 'public' && matches(to.path, '/admin')) {
    throw createError({ statusCode: 404, statusMessage: 'Page not found', fatal: true })
  }

  const session = useSession()
  await session.load()
  // The backend is still waking up (server render): no guard decision without a session; the browser asks again.
  if (!session.loaded.value) {
    return
  }

  const branches = useBranches()
  const kind = session.kind.value
  if (kind === 'CAFE' && session.isAuthenticated.value) {
    await branches.load().catch(() => undefined)
  }

  // D-37: only the onboarding page needs to know whether the supplier still has to give an address.
  let supplierWithoutAddress = false
  if (kind === 'SUPPLIER' && session.isAuthenticated.value && to.path === '/onboarding') {
    supplierWithoutAddress = await useSupplierApi().getProfile().then(profile => profile.address === null, () => false)
  }

  const decision = guardDecision({
    path: to.path,
    fullPath: to.fullPath,
    redirectQuery: to.query.redirect,
    authenticated: session.isAuthenticated.value,
    kind,
    isStaff: Boolean(session.me.value?.staffRole),
    devPages: Boolean(useRuntimeConfig().public.devPages),
    cafeWithoutBranch: kind === 'CAFE' && branches.active.value.length === 0,
    supplierWithoutAddress,
    appMode,
    mustChangePassword: session.me.value?.mustChangePassword === true,
  })
  if (!decision) {
    return
  }
  if ('external' in decision) {
    return navigateTo(decision.external, { external: true, replace: true })
  }
  if ('notFound' in decision) {
    throw createError({ statusCode: 404, statusMessage: 'Page not found', fatal: true })
  }
  if ('redirect' in decision) {
    return navigateTo(decision.redirect, { replace: true })
  }
  setPageLayout(LAYOUTS[decision.layout])
})
