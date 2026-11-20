import { describe, expect, it } from 'vitest'
import { brandIsInName, displayNameOf, productDisplayName } from '~/utils/product-name'

describe('productDisplayName (D-34)', () => {
  it('appends the brand in guillemets', () => {
    expect(productDisplayName('Сметана 20 % 400 г', 'Ферма Алатау')).toBe('Сметана 20 % 400 г «Ферма Алатау»')
  })

  it('keeps the name alone without a brand', () => {
    expect(productDisplayName('Огурцы', null)).toBe('Огурцы')
    expect(productDisplayName('Огурцы', undefined)).toBe('Огурцы')
    expect(productDisplayName('Огурцы', '  ')).toBe('Огурцы')
  })

  it('does not repeat a brand already in the name, ignoring case', () => {
    expect(productDisplayName('Молоко DAILY 1 л', 'Daily')).toBe('Молоко DAILY 1 л')
    expect(productDisplayName('Молоко «Daily» 1 л', 'daily')).toBe('Молоко «Daily» 1 л')
  })

  it('trims name and brand', () => {
    expect(productDisplayName('  Кофе ', ' Roast Lab ')).toBe('Кофе «Roast Lab»')
  })
})

describe('displayNameOf', () => {
  it('prefers the server displayName', () => {
    expect(displayNameOf({ name: 'A', brand: 'B', displayName: 'A «B»!' })).toBe('A «B»!')
  })

  it('builds it when the response has none', () => {
    expect(displayNameOf({ name: 'A', brand: 'B' })).toBe('A «B»')
  })
})

describe('brandIsInName', () => {
  it('is true when there is no brand or the name shows it', () => {
    expect(brandIsInName('Кофе', null)).toBe(true)
    expect(brandIsInName('Кофе «Roast Lab»', 'Roast Lab')).toBe(true)
    expect(brandIsInName('Кофе', 'Roast Lab')).toBe(false)
  })
})
