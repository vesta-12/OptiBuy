/**
 * Definitions of the first-run tours (2–4 short steps per page). A step points to `data-tour="<name>"` in the
 * markup; a step without `target` is a centered welcome popover. Texts live in i18n area `tour`:
 * `tour.<tour>.<step>.{title,body}`.
 */

export type TourKey
  = | 'cafe-home' | 'catalog' | 'product' | 'cart' | 'compare' | 'purchase'
    | 'supplier-home' | 'supplier-offers' | 'supplier-delivery' | 'supplier-profile'

export type TourSide = 'top' | 'bottom' | 'left' | 'right'

export type TourStepDef = {
  /** Value of the `data-tour` attribute; absent = centered welcome popover. */
  target?: string
  titleKey: string
  bodyKey: string
  side?: TourSide
}

/** `supplier-home` → `supplierHome`: i18n keys stay plain identifiers. */
export const tourI18nKey = (tour: TourKey): string => tour.replace(/-(\w)/g, (_, letter: string) => letter.toUpperCase())

const step = (tour: TourKey, name: string, target?: string, side?: TourSide): TourStepDef => ({
  target,
  titleKey: `tour.${tourI18nKey(tour)}.${name}.title`,
  bodyKey: `tour.${tourI18nKey(tour)}.${name}.body`,
  side,
})

export const TOURS: Record<TourKey, TourStepDef[]> = {
  'cafe-home': [
    step('cafe-home', 'welcome'),
    step('cafe-home', 'nav', 'nav', 'right'),
    step('cafe-home', 'branch', 'branch', 'bottom'),
    step('cafe-home', 'startPurchase', 'start-purchase', 'top'),
  ],
  'catalog': [
    step('catalog', 'search', 'catalog-search', 'bottom'),
    step('catalog', 'card', 'catalog-card', 'top'),
  ],
  'product': [
    step('product', 'offers', 'product-offers', 'top'),
    step('product', 'addToNeed', 'add-to-need', 'left'),
  ],
  'cart': [
    step('cart', 'items', 'need-items', 'top'),
    step('cart', 'conditions', 'need-conditions', 'left'),
    step('cart', 'calculate', 'calculate', 'bottom'),
  ],
  'compare': [
    step('compare', 'variants', 'variants', 'top'),
    step('compare', 'choose', 'choose-variant', 'left'),
  ],
  'purchase': [
    step('purchase', 'requests', 'requests', 'top'),
  ],
  'supplier-home': [
    step('supplier-home', 'welcome'),
    step('supplier-home', 'checklist', 'supplier-checklist', 'top'),
    step('supplier-home', 'nav', 'nav', 'right'),
  ],
  'supplier-offers': [
    step('supplier-offers', 'filters', 'offers-filters', 'bottom'),
    step('supplier-offers', 'list', 'offers-list', 'top'),
    step('supplier-offers', 'actions', 'offers-actions', 'bottom'),
  ],
  'supplier-delivery': [
    step('supplier-delivery', 'zones', 'delivery-zones', 'top'),
    step('supplier-delivery', 'save', 'delivery-save', 'top'),
  ],
  'supplier-profile': [
    step('supplier-profile', 'contacts', 'profile-contacts', 'top'),
  ],
}

export type TourRoot = Pick<ParentNode, 'querySelectorAll'>

export const isElementVisible = (element: Element): boolean => {
  const rect = element.getBoundingClientRect()
  if (rect.width <= 0 || rect.height <= 0) {
    return false
  }
  if (typeof getComputedStyle === 'function') {
    const style = getComputedStyle(element)
    if (style.display === 'none' || style.visibility === 'hidden') {
      return false
    }
  }
  return true
}

/** The first element with this `data-tour` value that is actually visible (a target may exist twice: desktop and mobile). */
export const findVisibleTarget = (target: string, root: TourRoot = document): Element | null => {
  for (const element of Array.from(root.querySelectorAll(`[data-tour="${target}"]`))) {
    if (isElementVisible(element)) {
      return element
    }
  }
  return null
}

export type ResolvedTourStep = { def: TourStepDef, element: Element | null }

/** Drops steps whose target is not visible; steps without a target stay (centered welcome). */
export const resolveTourSteps = (defs: readonly TourStepDef[], root: TourRoot = document): ResolvedTourStep[] => {
  const resolved: ResolvedTourStep[] = []
  for (const def of defs) {
    if (!def.target) {
      resolved.push({ def, element: null })
      continue
    }
    const element = findVisibleTarget(def.target, root)
    if (element) {
      resolved.push({ def, element })
    }
  }
  return resolved
}
