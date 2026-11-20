import type { IconName } from '~/utils/icons'

/**
 * Icon for a reference category, keyed by the stable category `slug` (the API has no separate code).
 * Unknown slugs (categories added later) fall back to the generic grid icon.
 */
const categoryIcons: Record<string, IconName> = {
  'demo-dairy': 'milk',
  'demo-produce': 'apple',
  'demo-grocery': 'wheat',
  'demo-meat': 'drumstick',
  'demo-oils': 'bottle',
  'demo-drinks': 'cup',
  'demo-cheese': 'cheese',
  'demo-eggs': 'egg',
  'demo-seafood': 'fish',
  'demo-deli': 'sausage',
  'demo-greens': 'leaf',
  'demo-bakery': 'bread',
  'demo-confectionery': 'cake',
  'demo-spices': 'pepper',
  'demo-canned': 'can',
  'demo-frozen': 'snowflake',
  'demo-coffee-tea': 'coffee',
  'demo-packaging': 'package',
  'demo-household': 'spray',
}

export const categoryIconSlugs = Object.keys(categoryIcons)

export const categoryIcon = (code: string | null | undefined): IconName =>
  (code ? categoryIcons[code] : undefined) ?? 'grid'
