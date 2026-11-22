/**
 * Pure routing rules of the cabinets (F-AUTH-03, F-ORG-01); the middleware only gathers the facts
 * and applies the decision, which keeps the rules testable. The server is the real guard.
 */
import { homePathFor, safeRedirect, type AccountKind } from './session'

export const PUBLIC_PREFIXES = ['/auth', '/invite', '/dev', '/soon']
/** Pages every signed-in user may open, whatever the cabinet. */
export const SHARED_PREFIXES = ['/account', '/org', '/more', '/auth', '/invite', '/onboarding', '/dev', '/soon']
/** Shared pages that live inside the cabinet of whoever opens them. */
export const IN_CABINET_PREFIXES = ['/account', '/org', '/more', '/soon']
/** Signed-in users have no business here. */
export const GUEST_ONLY = ['/auth/login', '/auth/register']
/**
 * Screens that still run on demo data (their backend is deferred, D-27). They are open only on the
 * test stand (`NUXT_PUBLIC_DEV_PAGES`); everywhere else they are replaced by an honest «скоро» page.
 */
export const MOCK_ONLY_PREFIXES = [
  '/my-suppliers', '/reports', '/org/members', '/org/settings', '/account',
  '/auth/phone', '/auth/callback', '/auth/complete', '/invite',
  '/admin/audit', '/admin/catalog', '/admin/suppliers', '/admin/verifications', '/admin/documents', '/admin/matching',
]

export const matches = (path: string, prefix: string): boolean => path === prefix || path.startsWith(`${prefix}/`)
const inAny = (path: string, prefixes: readonly string[]): boolean => prefixes.some(prefix => matches(path, prefix))

export const isMockOnlyPath = (path: string): boolean => inAny(path, MOCK_ONLY_PREFIXES)
export const isInCabinetPath = (path: string): boolean => inAny(path, IN_CABINET_PREFIXES)

/** Which kind of account a path belongs to; `null` for shared pages. */
export const requiredKind = (path: string): AccountKind | null => {
  if (inAny(path, SHARED_PREFIXES)) {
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

export type GuardInput = {
  path: string
  fullPath: string
  redirectQuery?: unknown
  authenticated: boolean
  /** Cabinet of the active organization; `STAFF` when there is none but a staff role. */
  kind: AccountKind | null
  /** `me.staffRole` is set: OptiBuy staff may open /admin/** whatever organization they belong to. */
  isStaff: boolean
  devPages: boolean
  /** A cafe that has no active branch yet may resume onboarding. */
  cafeWithoutBranch: boolean
  /** D-37: a supplier whose profile has no address yet may resume onboarding at the address step. */
  supplierWithoutAddress?: boolean
}

export type GuardDecision
  = | { redirect: string | { path: string, query: Record<string, string> } }
    | { layout: AccountKind }

/** `{ redirect }` sends the visitor elsewhere; `{ layout }` marks a shared page inside the cabinet; `null` lets the page open. */
export const guardDecision = (input: GuardInput): GuardDecision | null => {
  const { path, kind, isStaff } = input
  // A demo-only screen is never shown off the test stand: guests of the public ones and signed-in users get «скоро».
  const reachable = inAny(path, PUBLIC_PREFIXES) || (input.authenticated && kind !== null)
  if (!input.devPages && isMockOnlyPath(path) && reachable) {
    return { redirect: { path: '/soon', query: { from: path } } }
  }
  if (!input.authenticated) {
    return inAny(path, PUBLIC_PREFIXES) ? null : { redirect: { path: '/auth/login', query: { redirect: input.fullPath } } }
  }
  if (GUEST_ONLY.includes(path)) {
    return { redirect: kind ? safeRedirect(input.redirectQuery, homePathFor(kind)) : '/onboarding' }
  }
  if (!kind) {
    // Signed in, no organization and no staff role: only onboarding (and the public shared pages) make sense.
    return matches(path, '/onboarding') || inAny(path, ['/auth', '/invite', '/dev', '/soon']) ? null : { redirect: '/onboarding' }
  }
  if (matches(path, '/onboarding')) {
    const resumable = (kind === 'CAFE' && input.cafeWithoutBranch) || (kind === 'SUPPLIER' && input.supplierWithoutAddress === true)
    return resumable ? null : { redirect: homePathFor(kind) }
  }
  const required = requiredKind(path)
  if (required === 'STAFF' && isStaff) {
    return null
  }
  if (required && required !== kind) {
    return { redirect: homePathFor(kind) }
  }
  return isInCabinetPath(path) ? { layout: kind } : null
}
