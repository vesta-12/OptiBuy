import { DEMO_ROLES, homePathFor, useDemoSession, type AccountKind, type DemoRole } from '~/mocks/session'

/**
 * Keeps each account inside its own cabinet: /supplier/** for suppliers, /admin/** for OptiBuy
 * staff, the rest of the app for cafes. Shared pages (account, organization, auth) are open to all.
 * MOCKUP: the kind comes from the demo session. The server is the real guard (403/404).
 */
const SHARED_PREFIXES = ['/account', '/org', '/more', '/auth', '/invite', '/onboarding', '/dev']
/** Shared pages that live inside the cabinet of whoever opens them. */
const IN_CABINET_PREFIXES = ['/account', '/org', '/more']

const LAYOUTS: Record<AccountKind, 'cafe' | 'supplier' | 'admin'> = { CAFE: 'cafe', SUPPLIER: 'supplier', STAFF: 'admin' }

const matches = (path: string, prefix: string) => path === prefix || path.startsWith(`${prefix}/`)

const requiredKind = (path: string): AccountKind | null => {
  if (SHARED_PREFIXES.some(prefix => matches(path, prefix))) {
    return null
  }
  if (path === '/supplier' || path.startsWith('/supplier/')) {
    return 'SUPPLIER'
  }
  if (path === '/admin' || path.startsWith('/admin/')) {
    return 'STAFF'
  }
  return 'CAFE'
}

export default defineNuxtRouteMiddleware((to) => {
  const required = requiredKind(to.path)
  const { kind, setRole } = useDemoSession()
  // Shareable review links: ?demoRole=SUPPLIER_OWNER opens the page as that demo role.
  const demoRole = to.query.demoRole
  if (typeof demoRole === 'string' && DEMO_ROLES.includes(demoRole as DemoRole)) {
    setRole(demoRole as DemoRole)
  }
  if (required && required !== kind.value) {
    return navigateTo(homePathFor(kind.value), { replace: true })
  }
  if (IN_CABINET_PREFIXES.some(prefix => matches(to.path, prefix))) {
    setPageLayout(LAYOUTS[kind.value])
  }
})
