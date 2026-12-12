import { describe, expect, it } from 'vitest'
import { guardDecision, type GuardInput } from '~/utils/route-guard'

const base: GuardInput = {
  path: '/',
  fullPath: '/',
  authenticated: true,
  kind: 'CAFE',
  isStaff: false,
  devPages: false,
  cafeWithoutBranch: false,
  appMode: 'public',
}
const decide = (patch: Partial<GuardInput>) => guardDecision({ ...base, ...patch })

describe('guard, public build (D-42)', () => {
  it('has no /admin at all: 404 for everyone', () => {
    expect(decide({ path: '/admin', authenticated: false, kind: null })).toEqual({ notFound: true })
    expect(decide({ path: '/admin/accounts', isStaff: true, kind: 'STAFF' })).toEqual({ notFound: true })
  })

  it('sends a guest with an expired session from / to the landing, keeping query and hash', () => {
    expect(decide({ path: '/', fullPath: '/', authenticated: false, kind: null })).toEqual({ external: '/welcome' })
    expect(decide({ path: '/', fullPath: '/#apply', authenticated: false, kind: null })).toEqual({ external: '/welcome#apply' })
    expect(decide({ path: '/', fullPath: '/?apply=1', authenticated: false, kind: null })).toEqual({ external: '/welcome?apply=1' })
  })

  it('keeps deep links on the sign-in page with the redirect', () => {
    expect(decide({ path: '/catalog', fullPath: '/catalog', authenticated: false, kind: null }))
      .toEqual({ redirect: { path: '/auth/login', query: { redirect: '/catalog' } } })
  })

  it('closes the self-registration page: a full load of the application form', () => {
    expect(decide({ path: '/auth/register', fullPath: '/auth/register', authenticated: false, kind: null })).toEqual({ external: '/#apply' })
    expect(decide({ path: '/auth/register', fullPath: '/auth/register' })).toEqual({ redirect: '/' })
  })

  it('tells a staff account to use the admin address', () => {
    expect(decide({ path: '/', isStaff: true, kind: 'STAFF' })).toEqual({ redirect: { path: '/auth/no-access', query: { reason: 'staff' } } })
    expect(decide({ path: '/auth/no-access', isStaff: true, kind: 'STAFF' })).toBeNull()
  })

  it('opens profile, security, members and settings (they have a backend now)', () => {
    expect(decide({ path: '/account' })).toEqual({ layout: 'CAFE' })
    expect(decide({ path: '/org/members' })).toEqual({ layout: 'CAFE' })
    expect(decide({ path: '/org/settings' })).toEqual({ layout: 'CAFE' })
    expect(decide({ path: '/reports' })).toEqual({ redirect: { path: '/soon', query: { from: '/reports' } } })
  })
})

describe('guard, admin build (D-42)', () => {
  const admin = { appMode: 'admin' as const }
  const staff = { ...admin, isStaff: true, kind: 'STAFF' as const }

  it('opens / for staff as /admin and for a guest as the sign-in page', () => {
    expect(decide({ ...staff, path: '/' })).toEqual({ redirect: '/admin' })
    expect(decide({ ...admin, path: '/', authenticated: false, kind: null })).toEqual({ redirect: '/auth/login' })
  })

  it('asks a guest to sign in and returns to /admin pages', () => {
    expect(decide({ ...admin, path: '/admin/audit', fullPath: '/admin/audit', authenticated: false, kind: null }))
      .toEqual({ redirect: { path: '/auth/login', query: { redirect: '/admin/audit' } } })
    expect(decide({ ...admin, path: '/auth/login', authenticated: false, kind: null })).toBeNull()
    expect(decide({ ...admin, path: '/auth/forgot', authenticated: false, kind: null })).toBeNull()
    expect(decide({ ...admin, path: '/auth/register', authenticated: false, kind: null })).toEqual({ redirect: '/auth/login' })
  })

  it('lets staff into /admin and /account only', () => {
    expect(decide({ ...staff, path: '/admin/accounts' })).toBeNull()
    expect(decide({ ...staff, path: '/account' })).toEqual({ layout: 'STAFF' })
    expect(decide({ ...staff, path: '/catalog' })).toEqual({ redirect: '/admin' })
    expect(decide({ ...staff, path: '/org/members' })).toEqual({ redirect: '/admin' })
    expect(decide({ ...staff, path: '/auth/login', redirectQuery: '/admin/audit' })).toEqual({ redirect: '/admin/audit' })
  })

  it('answers «нет доступа» to a signed-in user without a staff role', () => {
    expect(decide({ ...admin, path: '/admin' })).toEqual({ redirect: { path: '/auth/no-access', query: { reason: 'not-staff' } } })
    expect(decide({ ...admin, path: '/auth/no-access' })).toBeNull()
  })
})

describe('guard, forced password change (D-42)', () => {
  it.each(['public', 'admin', 'all'] as const)('locks everything but the password page (%s)', (appMode) => {
    const staff = appMode === 'admin' ? { isStaff: true, kind: 'STAFF' as const } : {}
    const locked = { appMode, mustChangePassword: true, ...staff }
    const first = { redirect: { path: '/account/security', query: { first: '1' } } }
    expect(decide({ ...locked, path: '/' })).toEqual(first)
    expect(decide({ ...locked, path: appMode === 'admin' ? '/admin' : '/catalog' })).toEqual(first)
    expect(decide({ ...locked, path: '/account' })).toEqual(first)
    expect(decide({ ...locked, path: '/account/security' })).toEqual({ layout: staff.kind ?? 'CAFE' })
  })

  it('lets a locked account without an organization reach the password page', () => {
    expect(decide({ path: '/account/security', kind: null, mustChangePassword: true })).toBeNull()
  })

  it('does nothing once the password is changed', () => {
    expect(decide({ path: '/catalog', mustChangePassword: false })).toBeNull()
  })
})

describe('guard, all-in-one local build', () => {
  it('sends a guest at / to the sign-in page, like before the landing', () => {
    expect(decide({ appMode: 'all', path: '/', authenticated: false, kind: null }))
      .toEqual({ redirect: { path: '/auth/login', query: { redirect: '/' } } })
  })

  it('keeps /admin reachable for staff', () => {
    expect(decide({ appMode: 'all', path: '/admin', isStaff: true, kind: 'STAFF' })).toBeNull()
  })
})
