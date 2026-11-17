import { DEMO_ROLES, useDemoRole, useDemoSession, type DemoRole } from '~/mocks/session'
import { homePathFor, safeRedirect, type AccountKind } from '~/utils/session'

/**
 * Route guard (F-AUTH-03, F-ORG-01):
 *  - a visitor is sent to the sign-in page (and returns to the page he asked for);
 *  - a signed-in user without an organization goes to onboarding;
 *  - each account stays inside its own cabinet: /supplier/** for suppliers, /admin/** for OptiBuy staff,
 *    the rest for cafes. Shared pages (account, organization, auth) are open to all signed-in users.
 * The server is the real guard (401/403/404); this only saves a round trip and hides foreign screens.
 * On the test stand (dev pages on) a reviewer may pick a demo role (`?demoRole=…`), which skips the session.
 */
const PUBLIC_PREFIXES = ['/auth', '/invite', '/dev']
const SHARED_PREFIXES = ['/account', '/org', '/more', '/auth', '/invite', '/onboarding', '/dev']
/** Shared pages that live inside the cabinet of whoever opens them. */
const IN_CABINET_PREFIXES = ['/account', '/org', '/more']
/** Signed-in users have no business here. */
const GUEST_ONLY = ['/auth/login', '/auth/register']

const LAYOUTS: Record<AccountKind, 'cafe' | 'supplier' | 'admin'> = { CAFE: 'cafe', SUPPLIER: 'supplier', STAFF: 'admin' }

const matches = (path: string, prefix: string) => path === prefix || path.startsWith(`${prefix}/`)

const requiredKind = (path: string): AccountKind | null => {
  if (SHARED_PREFIXES.some(prefix => matches(path, prefix))) {
    return null
  }
  if (matches(path, '/supplier')) {
    return 'SUPPLIER'
  }
  if (matches(path, '/admin')) {
    return 'STAFF'
  }
  return 'CAFE'
}

export default defineNuxtRouteMiddleware(async (to) => {
  const demo = useDemoRole()
  // Shareable review links (test stand only): ?demoRole=SUPPLIER_OWNER opens the page as that demo role.
  const demoQuery = to.query.demoRole
  if (demo.enabled && typeof demoQuery === 'string' && DEMO_ROLES.includes(demoQuery as DemoRole)) {
    demo.set(demoQuery as DemoRole)
  }

  const required = requiredKind(to.path)

  if (demo.role.value) {
    const demoKind = useDemoSession().kind.value
    if (required && required !== demoKind) {
      return navigateTo(homePathFor(demoKind), { replace: true })
    }
    if (IN_CABINET_PREFIXES.some(prefix => matches(to.path, prefix))) {
      setPageLayout(LAYOUTS[demoKind])
    }
    return
  }

  const session = useSession()
  await session.load()

  if (!session.isAuthenticated.value) {
    if (PUBLIC_PREFIXES.some(prefix => matches(to.path, prefix))) {
      return
    }
    return navigateTo({ path: '/auth/login', query: { redirect: to.fullPath } }, { replace: true })
  }

  const kind = session.kind.value
  if (GUEST_ONLY.includes(to.path)) {
    return navigateTo(kind ? safeRedirect(to.query.redirect, homePathFor(kind)) : '/onboarding', { replace: true })
  }
  if (!kind) {
    // Signed in, no organization yet: only onboarding (and the public shared pages) make sense.
    if (matches(to.path, '/onboarding') || ['/auth', '/invite', '/dev'].some(prefix => matches(to.path, prefix))) {
      return
    }
    return navigateTo('/onboarding', { replace: true })
  }

  const branches = useBranches()
  if (kind === 'CAFE') {
    await branches.load().catch(() => undefined)
  }
  if (matches(to.path, '/onboarding')) {
    // A cafe whose first branch is still missing may resume onboarding; otherwise the cabinet is home.
    if (kind === 'CAFE' && branches.active.value.length === 0) {
      return
    }
    return navigateTo(homePathFor(kind), { replace: true })
  }
  if (required && required !== kind) {
    return navigateTo(homePathFor(kind), { replace: true })
  }
  if (IN_CABINET_PREFIXES.some(prefix => matches(to.path, prefix))) {
    setPageLayout(LAYOUTS[kind])
  }
})
