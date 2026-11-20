import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import type { Category, Offer, Page, ProductSummary } from '../../app/utils/api-types-catalog'
import {
  buildQuery,
  categoryTree,
  contactLink,
  offersQuery,
  packText,
  priceBasis,
  productsQuery,
  similarQuery,
  suppliersQuery,
  toOfferSummary,
  toProductView,
  viewAvailability,
  viewPriceStatus,
} from '../../app/utils/catalog-api'

const fixture = <T>(name: string): T =>
  (JSON.parse(readFileSync(join(process.cwd(), '..', 'docs', 'api', 'fixtures', 'catalog', `${name}.json`), 'utf8')) as { body: T }).body

describe('catalog query strings', () => {
  it('drops empty values and repeats array keys', () => {
    expect(buildQuery({ q: '', a: null, b: undefined, c: false, brand: ['x', 'y'], d: 1 })).toBe('?brand=x&brand=y&d=1')
    expect(buildQuery({})).toBe('')
  })

  it('builds the products query with branch, attributes and paging', () => {
    const query = productsQuery({
      q: ' молоко ',
      categoryId: 'cat',
      brands: ['Простоквашино'],
      attrs: { fat_percent: '3.2' },
      branchId: 'br',
      onlyWithOffers: true,
      sort: 'name,asc',
      page: 2,
      size: 12,
    })
    const params = new URLSearchParams(query)
    expect(params.get('q')).toBe('молоко')
    expect(params.get('categoryId')).toBe('cat')
    expect(params.getAll('brand')).toEqual(['Простоквашино'])
    expect(params.get('attr.fat_percent')).toBe('3.2')
    expect(params.get('branchId')).toBe('br')
    expect(params.get('onlyWithOffers')).toBe('true')
    expect(params.get('sort')).toBe('name,asc')
    expect(params.get('page')).toBe('2')
  })

  it('omits relevance sort, page 0 and a missing branch', () => {
    expect(productsQuery({ sort: 'relevance', page: 0 })).toBe('')
  })

  it('builds offers and suppliers queries', () => {
    expect(offersQuery({ sort: 'unitPrice', includeUnsuitable: true, branchId: 'b' })).toBe('?branchId=b&includeUnsuitable=true&sort=unitPrice')
    expect(suppliersQuery({ q: 'ал', verifiedOnly: true, sort: 'name' })).toBe('?q=%D0%B0%D0%BB&verifiedOnly=true&sort=name')
  })
})

describe('catalog adapters on contract fixtures', () => {
  const page = fixture<Page<ProductSummary>>('products-page')

  it('maps a product to the card view-model with attribute chips', () => {
    const view = toProductView(page.items[0]!)
    // D-34: the card title is the server `displayName` (name + «brand»)
    expect(view.name).toBe('Молоко 3,2 % «Алатау»')
    expect(view.characteristics).toEqual(['3,2 %'])
    expect(view.brand).toBe('Алатау')
  })

  it('shows a product without a brand under its plain name, and builds the display name when the response has none', () => {
    expect(toProductView(page.items[1]!).name).toBe('Помидоры')
    const { displayName: _omitted, ...bare } = page.items[0]!
    expect(toProductView(bare as ProductSummary).name).toBe('Молоко 3,2 % «Алатау»')
  })

  it('carries priceFrom as a known unit price and never invents one', () => {
    const withPrice = toOfferSummary(page.items[0]!)
    expect(withPrice.unit).toBe('l')
    expect(withPrice.unitPrice).toEqual({ amount: '1100.00', currency: 'KZT' })

    const noPrice = page.items.find(item => item.offers.priceFrom === null)
    expect(noPrice).toBeDefined()
    const summary = toOfferSummary(noPrice!)
    expect(summary.unitPrice).toBeUndefined()
    expect(summary.offersCount).toBe(noPrice!.offers.count)
  })

  it('keeps price status, availability and pack readable for offers', () => {
    const offers = fixture<Page<Offer>>('product-offers-page')
    for (const offer of offers.items) {
      expect(['confirmed_by_supplier', 'from_source', 'needs_update', 'unknown']).toContain(viewPriceStatus(offer))
      expect(['confirmed', 'unknown', 'absent']).toContain(viewAvailability(offer))
      expect(packText(offer.pack)).not.toBe('')
    }
  })

  it('formats packs and price bases', () => {
    expect(packText({ kind: 'CRATE', innerCount: 6, content: { value: '1', unit: 'L' }, label: null })).toBe('6 × 1 л')
    expect(packText({ kind: 'BAG', innerCount: 1, content: { value: '25', unit: 'KG' }, label: null })).toBe('25 кг')
    expect(priceBasis('PACK')).toBe('pack')
    expect(priceBasis('L')).toBe('l')
    expect(priceBasis('BUNCH')).toBeNull()
  })
})

describe('categories', () => {
  it('builds a tree by parentId ordered by sortOrder', () => {
    const base = { slug: '', attributeDefs: [] }
    const list: Category[] = [
      { ...base, id: 'b', parentId: null, name: 'B', sortOrder: 2 },
      { ...base, id: 'a', parentId: null, name: 'A', sortOrder: 1 },
      { ...base, id: 'a1', parentId: 'a', name: 'A1', sortOrder: 1 },
    ]
    const tree = categoryTree(list)
    expect(tree.map(node => node.id)).toEqual(['a', 'b'])
    expect(tree[0]!.children.map(node => node.id)).toEqual(['a1'])
  })
})

describe('contact links', () => {
  it('builds links only from usable values', () => {
    expect(contactLink({ kind: 'WHATSAPP', value: '+7 701 123-45-67' })).toBe('https://wa.me/77011234567')
    expect(contactLink({ kind: 'PHONE', value: '+77011234567' })).toBe('tel:+77011234567')
    expect(contactLink({ kind: 'EMAIL', value: 'a@b.kz' })).toBe('mailto:a@b.kz')
    expect(contactLink({ kind: 'TELEGRAM', value: '@alatau_milk' })).toBe('https://t.me/alatau_milk')
    expect(contactLink({ kind: 'WEBSITE', value: 'javascript:alert(1)' })).toBeNull()
    expect(contactLink({ kind: 'PHONE', value: '' })).toBeNull()
  })
})

describe('similar products query (D-35)', () => {
  it('passes the branch and caps the size at 12', () => {
    expect(similarQuery({ branchId: 'b1', size: 8 })).toBe('?branchId=b1&size=8')
    expect(similarQuery({ size: 50 })).toBe('?size=12')
    expect(similarQuery({})).toBe('')
  })

  it('passes only my suppliers where the contract has the filter', () => {
    expect(productsQuery({ onlyMySuppliers: true })).toBe('?onlyMySuppliers=true')
    expect(offersQuery({ onlyMySuppliers: true })).toBe('?onlyMySuppliers=true')
    expect(suppliersQuery({ onlyMySuppliers: false })).toBe('')
  })
})
