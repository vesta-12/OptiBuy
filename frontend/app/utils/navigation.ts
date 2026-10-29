/**
 * Primary navigation for the app shell (UI guide §4: Главная, Каталог, Поставщики, Закупки).
 *
 * OPEN-08: the final navigation and screens are not agreed yet — this is the UI-kit skeleton,
 * not a product decision. Shell components take `items` as a prop so the list can change
 * without touching them.
 */
import type { IconName } from '~/utils/icons'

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

/** An item is active on its own path and on nested paths; `/` matches only the exact root. */
export const isNavItemActive = (currentPath: string, to: string): boolean => {
  if (to === '/') {
    return currentPath === '/'
  }
  return currentPath === to || currentPath.startsWith(`${to}/`)
}
