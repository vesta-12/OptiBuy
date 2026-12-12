import { describe, expect, it } from 'vitest'
import { cabinetNav, isNavItemActive } from '~/utils/navigation'
import type { Permission } from '~/utils/permissions'

const t = (key: string) => key
const allow = (...permissions: Permission[]) => (permission: Permission) => permissions.includes(permission)

describe('cabinetNav', () => {
  it('hides cafe sections the role has no permission for', () => {
    const nav = cabinetNav('CAFE', t, allow('CATALOG_READ', 'PURCHASES_READ', 'SUPPLIERS_READ'))
    expect(nav.primary.map(item => item.to)).toEqual(['/', '/catalog', '/cart', '/suppliers', '/purchases'])
    expect(nav.secondary.map(item => item.to)).toEqual(['/my-suppliers'])
  })

  it('puts «Корзина» in the cafe navigation and on the phone, behind PURCHASES_READ', () => {
    expect(cabinetNav('CAFE', t, allow('CATALOG_READ')).primary.map(item => item.to)).not.toContain('/cart')
    const nav = cabinetNav('CAFE', t, () => true)
    expect(nav.primary.find(item => item.to === '/cart')?.label).toBe('nav.cart')
    expect(nav.mobile.map(item => item.to)).toContain('/cart')
  })

  it('shows the number of cart lines as a badge, and no badge for an empty cart', () => {
    const withLines = cabinetNav('CAFE', t, () => true, true, { '/cart': 3 })
    expect(withLines.primary.find(item => item.to === '/cart')?.badge).toBe(3)
    expect(withLines.mobile.find(item => item.to === '/cart')?.badge).toBe(3)
    expect(cabinetNav('CAFE', t, () => true, true, { '/cart': 120 }).primary.find(item => item.to === '/cart')?.badge).toBe('99+')
    const empty = cabinetNav('CAFE', t, () => true, true, { '/cart': 0 })
    expect(empty.primary.find(item => item.to === '/cart')?.badge).toBeUndefined()
    expect(cabinetNav('CAFE', t, () => true).primary.find(item => item.to === '/cart')?.badge).toBeUndefined()
  })

  it('keeps the bottom navigation at five items, the last one being «Ещё»', () => {
    const everything = () => true
    for (const kind of ['CAFE', 'SUPPLIER', 'STAFF'] as const) {
      const nav = cabinetNav(kind, t, everything)
      expect(nav.mobile.length).toBeLessThanOrEqual(5)
      expect(nav.mobile.at(-1)?.to).toBe('/more')
    }
  })

  it('shows only the overview to a supplier member without data access', () => {
    const nav = cabinetNav('SUPPLIER', t, allow())
    expect(nav.primary.map(item => item.to)).toEqual(['/supplier'])
    expect(nav.secondary).toEqual([])
  })
})

describe('isNavItemActive', () => {
  it('matches cabinet roots only exactly', () => {
    expect(isNavItemActive('/supplier', '/supplier')).toBe(true)
    expect(isNavItemActive('/supplier/offers', '/supplier')).toBe(false)
    expect(isNavItemActive('/admin/catalog', '/admin')).toBe(false)
    expect(isNavItemActive('/catalog', '/')).toBe(false)
  })

  it('matches nested pages of a section', () => {
    expect(isNavItemActive('/supplier/imports/imp-demo', '/supplier/imports')).toBe(true)
    expect(isNavItemActive('/catalog/milk', '/catalog')).toBe(true)
  })
})

describe('cabinetNav without demo screens', () => {
  it('hides screens that still run on demo data', () => {
    const everything = () => true
    expect(cabinetNav('CAFE', t, everything, false).secondary.map(item => item.to)).toEqual(['/org/branches', '/org/members', '/org/settings'])
    expect(cabinetNav('STAFF', t, everything, false).primary.map(item => item.to)).toEqual([
      '/admin', '/admin/applications', '/admin/accounts', '/admin/suppliers', '/admin/catalog', '/admin/offers', '/admin/moderation', '/admin/imports',
    ])
    expect(cabinetNav('STAFF', t, everything, false).secondary.map(item => item.to)).toEqual(['/admin/audit', '/admin/settings'])
    expect(cabinetNav('STAFF', t, everything, false, { '/admin/applications': 3 }).primary[1]!.badge).toBe(3)
  })
})
