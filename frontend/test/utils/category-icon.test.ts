import { describe, expect, it } from 'vitest'
import { categoryIcon, categoryIconSlugs } from '~/utils/category-icon'
import { iconPaths } from '~/utils/icons'

const demoSlugs = [
  'demo-dairy', 'demo-produce', 'demo-grocery', 'demo-meat', 'demo-oils', 'demo-drinks', 'demo-cheese',
  'demo-eggs', 'demo-seafood', 'demo-deli', 'demo-greens', 'demo-bakery', 'demo-confectionery',
  'demo-spices', 'demo-canned', 'demo-frozen', 'demo-coffee-tea', 'demo-packaging', 'demo-household',
]

describe('categoryIcon', () => {
  it('gives every demo category its own non-fallback icon', () => {
    const icons = demoSlugs.map(categoryIcon)
    expect(icons.every(icon => icon !== 'grid')).toBe(true)
    expect(new Set(icons).size).toBe(demoSlugs.length)
    expect(icons.every(icon => icon in iconPaths)).toBe(true)
  })

  it('covers exactly the demo set', () => {
    expect([...categoryIconSlugs].sort()).toEqual([...demoSlugs].sort())
  })

  it('falls back to the grid icon for unknown or missing codes', () => {
    expect(categoryIcon('something-new')).toBe('grid')
    expect(categoryIcon(null)).toBe('grid')
    expect(categoryIcon(undefined)).toBe('grid')
  })
})
