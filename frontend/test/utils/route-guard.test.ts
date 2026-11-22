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
}
const decide = (patch: Partial<GuardInput>) => guardDecision({ ...base, ...patch })

describe('guardDecision', () => {
  it('lets an operator with a cafe or supplier membership open /admin', () => {
    expect(decide({ path: '/admin/imports', kind: 'CAFE', isStaff: true })).toBeNull()
    expect(decide({ path: '/admin', kind: 'SUPPLIER', isStaff: true })).toBeNull()
  })

  it('keeps non-staff out of /admin', () => {
    expect(decide({ path: '/admin', kind: 'CAFE' })).toEqual({ redirect: '/' })
    expect(decide({ path: '/admin/imports', kind: 'SUPPLIER' })).toEqual({ redirect: '/supplier' })
  })

  it('sends a staff-only account away from cafe pages to /admin', () => {
    expect(decide({ path: '/catalog', kind: 'STAFF', isStaff: true })).toEqual({ redirect: '/admin' })
  })

  it('sends a visitor to sign-in and keeps the requested page', () => {
    expect(decide({ path: '/catalog', fullPath: '/catalog?q=a', authenticated: false, kind: null }))
      .toEqual({ redirect: { path: '/auth/login', query: { redirect: '/catalog?q=a' } } })
    expect(decide({ path: '/auth/login', authenticated: false, kind: null })).toBeNull()
  })

  it('sends a user without organization to onboarding', () => {
    expect(decide({ path: '/', kind: null })).toEqual({ redirect: '/onboarding' })
  })

  it('replaces demo-only screens by «скоро» off the test stand', () => {
    expect(decide({ path: '/reports' })).toEqual({ redirect: { path: '/soon', query: { from: '/reports' } } })
    expect(decide({ path: '/reports', fullPath: '/reports', authenticated: false, kind: null }))
      .toEqual({ redirect: { path: '/auth/login', query: { redirect: '/reports' } } })
    expect(decide({ path: '/admin/audit', kind: 'STAFF', isStaff: true }))
      .toEqual({ redirect: { path: '/soon', query: { from: '/admin/audit' } } })
    expect(decide({ path: '/invite/abc', authenticated: false, kind: null }))
      .toEqual({ redirect: { path: '/soon', query: { from: '/invite/abc' } } })
  })

  it('opens demo-only screens on the test stand', () => {
    expect(decide({ path: '/reports', devPages: true })).toBeNull()
  })

  it('puts shared pages inside the cabinet of the user', () => {
    expect(decide({ path: '/soon', kind: 'SUPPLIER' })).toEqual({ layout: 'SUPPLIER' })
    expect(decide({ path: '/more', kind: 'STAFF', isStaff: true })).toEqual({ layout: 'STAFF' })
  })

  it('lets a cafe without a branch resume onboarding, others go home', () => {
    expect(decide({ path: '/onboarding', cafeWithoutBranch: true })).toBeNull()
    expect(decide({ path: '/onboarding' })).toEqual({ redirect: '/' })
  })

  it('lets a supplier without an address resume onboarding (D-37), others go home', () => {
    expect(decide({ path: '/onboarding', kind: 'SUPPLIER', supplierWithoutAddress: true })).toBeNull()
    expect(decide({ path: '/onboarding', kind: 'SUPPLIER' })).toEqual({ redirect: '/supplier' })
    expect(decide({ path: '/onboarding', kind: 'CAFE', supplierWithoutAddress: true })).toEqual({ redirect: '/' })
  })
})
