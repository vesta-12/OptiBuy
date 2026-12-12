/**
 * Primary navigation for the app shell (UI guide §4: Главная, Каталог, Поставщики, Закупки).
 *
 * OPEN-08: the final navigation and screens are not agreed yet — this is the UI-kit skeleton,
 * not a product decision. Shell components take `items` as a prop so the list can change
 * without touching them.
 */
import type { IconName } from '~/utils/icons'
import type { Permission } from '~/utils/permissions'

export type NavItem = {
  to: string
  label: string
  icon: IconName
  /** Short counter next to the label (e.g. open purchases). Hidden when undefined. */
  badge?: string | number
}

const DEFAULT_NAV = [
  { to: '/', labelKey: 'nav.home', icon: 'panel' },
  { to: '/catalog', labelKey: 'nav.catalog', icon: 'grid' },
  { to: '/suppliers', labelKey: 'nav.suppliers', icon: 'store' },
  // A basket belongs to one purchase, so the section itself uses the clipboard (as in the approved screens).
  { to: '/purchases', labelKey: 'nav.purchases', icon: 'clipboard' },
] as const satisfies readonly { to: string, labelKey: string, icon: IconName }[]

/** Default items with labels resolved through i18n: pass `t` from `useI18n()`. */
export const defaultNavItems = (t: (key: string) => string): NavItem[] =>
  DEFAULT_NAV.map(({ to, labelKey, icon }) => ({ to, icon, label: t(labelKey) }))

/* ---------------------------------------------------------------- cabinets (FUNCTIONAL_SPEC §3) */

/** `demo`: the screen still runs on demo data (D-27); it is listed on the test stand only. */
type NavSeed = { to: string, labelKey: string, icon: IconName, permission?: Permission, demo?: true }

/** Sidebar: primary sections + a secondary «Организация» group; mobile: 4 primary + «Ещё». */
export type CabinetNav = {
  primary: NavItem[]
  secondary: NavItem[]
  mobile: NavItem[]
}

const CAFE_PRIMARY: NavSeed[] = [
  { to: '/', labelKey: 'nav.home', icon: 'panel' },
  { to: '/catalog', labelKey: 'nav.catalog', icon: 'grid', permission: 'CATALOG_READ' },
  { to: '/cart', labelKey: 'nav.cart', icon: 'basket', permission: 'PURCHASES_READ' },
  { to: '/suppliers', labelKey: 'nav.suppliers', icon: 'store', permission: 'CATALOG_READ' },
  { to: '/purchases', labelKey: 'nav.purchases', icon: 'clipboard', permission: 'PURCHASES_READ' },
]
const CAFE_SECONDARY: NavSeed[] = [
  { to: '/my-suppliers', labelKey: 'shell.nav.mySuppliers', icon: 'bookmark', permission: 'SUPPLIERS_READ', demo: true },
  { to: '/reports', labelKey: 'shell.nav.reports', icon: 'compare', permission: 'REPORTS_READ', demo: true },
  { to: '/org/branches', labelKey: 'shell.nav.branches', icon: 'pin', permission: 'BRANCHES_MANAGE' },
  { to: '/org/members', labelKey: 'shell.nav.members', icon: 'user', permission: 'MEMBERS_READ', demo: true },
  { to: '/org/settings', labelKey: 'shell.nav.organization', icon: 'settings', permission: 'ORGANIZATION_UPDATE', demo: true },
]
const SUPPLIER_PRIMARY: NavSeed[] = [
  { to: '/supplier', labelKey: 'shell.nav.overview', icon: 'panel' },
  { to: '/supplier/offers', labelKey: 'shell.nav.offers', icon: 'package', permission: 'SUPPLIER_DATA_READ' },
  { to: '/supplier/imports', labelKey: 'shell.nav.imports', icon: 'upload', permission: 'SUPPLIER_DATA_READ' },
  { to: '/supplier/delivery', labelKey: 'shell.nav.delivery', icon: 'truck', permission: 'SUPPLIER_DATA_READ' },
  { to: '/supplier/documents', labelKey: 'shell.nav.documents', icon: 'file', permission: 'SUPPLIER_DATA_READ' },
  // D-40: aggregates of how cafes see the supplier; on a phone it sits behind «Ещё» like the other later items.
  { to: '/supplier/analytics', labelKey: 'shell.nav.analytics', icon: 'compare', permission: 'SUPPLIER_DATA_READ' },
]
const SUPPLIER_SECONDARY: NavSeed[] = [
  { to: '/supplier/profile', labelKey: 'shell.nav.profile', icon: 'store', permission: 'PROFILE_MANAGE' },
  { to: '/supplier/verification', labelKey: 'shell.nav.verification', icon: 'shield', permission: 'PROFILE_MANAGE' },
  { to: '/org/members', labelKey: 'shell.nav.members', icon: 'user', permission: 'MEMBERS_READ', demo: true },
  { to: '/org/settings', labelKey: 'shell.nav.organization', icon: 'settings', permission: 'ORGANIZATION_UPDATE', demo: true },
]
const ADMIN_PRIMARY: NavSeed[] = [
  { to: '/admin', labelKey: 'shell.nav.overview', icon: 'panel' },
  { to: '/admin/applications', labelKey: 'shell.nav.adminApplications', icon: 'clipboard' },
  { to: '/admin/accounts', labelKey: 'shell.nav.adminAccounts', icon: 'user' },
  { to: '/admin/suppliers', labelKey: 'shell.nav.adminSuppliers', icon: 'store' },
  { to: '/admin/catalog', labelKey: 'shell.nav.adminCatalog', icon: 'grid' },
  { to: '/admin/offers', labelKey: 'shell.nav.adminOffers', icon: 'package' },
  { to: '/admin/moderation', labelKey: 'admin.moderation.nav', icon: 'shield' },
  { to: '/admin/imports', labelKey: 'shell.nav.imports', icon: 'upload' },
]
const ADMIN_SECONDARY: NavSeed[] = [
  { to: '/admin/audit', labelKey: 'shell.nav.adminAudit', icon: 'list' },
  { to: '/admin/settings', labelKey: 'shell.nav.adminSettings', icon: 'settings' },
]

const MORE: NavSeed = { to: '/more', labelKey: 'shell.nav.more', icon: 'menu' }

const CABINETS = {
  CAFE: { primary: CAFE_PRIMARY, secondary: CAFE_SECONDARY, mobileCount: 4 },
  SUPPLIER: { primary: SUPPLIER_PRIMARY, secondary: SUPPLIER_SECONDARY, mobileCount: 3 },
  STAFF: { primary: ADMIN_PRIMARY, secondary: ADMIN_SECONDARY, mobileCount: 3 },
} as const

/**
 * Navigation of one cabinet, filtered by the user's permissions. Hiding an item is a convenience;
 * the server still answers 403/404 (docs/api/README.md#доступ).
 */
export const cabinetNav = (
  kind: keyof typeof CABINETS,
  t: (key: string) => string,
  can: (permission: Permission) => boolean,
  showDemoScreens = true,
  /** Counters by path (e.g. `{ '/cart': 3 }`); zero and missing counters show no badge. */
  badges: Record<string, number> = {},
): CabinetNav => {
  const allowed = (seed: NavSeed) => (showDemoScreens || !seed.demo) && (!seed.permission || can(seed.permission))
  const toItem = ({ to, labelKey, icon }: NavSeed): NavItem => {
    const count = badges[to]
    return { to, icon, label: t(labelKey), ...(count ? { badge: count > 99 ? '99+' : count } : {}) }
  }
  const cabinet = CABINETS[kind]
  const primary = cabinet.primary.filter(allowed)
  const secondary = cabinet.secondary.filter(allowed)
  return {
    primary: primary.map(toItem),
    secondary: secondary.map(toItem),
    mobile: [...primary.slice(0, cabinet.mobileCount), MORE].map(toItem),
  }
}

/** An item is active on its own path and on nested paths; `/` matches only the exact root. */
export const isNavItemActive = (currentPath: string, to: string): boolean => {
  // Cabinet roots match only themselves, otherwise «Обзор» would stay lit on every nested page.
  if (to === '/' || to === '/supplier' || to === '/admin') {
    return currentPath === to
  }
  return currentPath === to || currentPath.startsWith(`${to}/`)
}
