import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OProductCard from '~/components/domain/OProductCard.vue'
import type { OfferSummary, ProductView } from '~/utils/catalog-view'

const product: ProductView = {
  id: 'milk',
  name: 'Молоко 3,2% (демо)',
  brand: 'Пример',
  category: 'Молочные',
  characteristics: ['3,2%', 'Пастеризованное'],
}

const offer: OfferSummary = {
  offersCount: 3,
  pack: { count: 12, size: 1, unit: 'l' },
  packPrice: { amount: '7200', currency: 'KZT' },
  unitPrice: { amount: '600', currency: 'KZT' },
  unit: 'l',
  priceStatus: 'confirmed_by_supplier',
  availability: 'unknown',
}

const mountCard = (props: { product?: Partial<ProductView>, offer?: OfferSummary | null, layout?: 'grid' | 'row' } = {}) =>
  mountSuspended(OProductCard, {
    props: { product: { ...product, ...props.product }, offer: props.offer === undefined ? offer : props.offer, layout: props.layout },
  })

const text = (wrapper: Awaited<ReturnType<typeof mountSuspended>>) => wrapper.text().replace(/\s+/g, ' ')

describe('OProductCard', () => {
  it('with `to` the whole card opens the product: the title is a link stretched over the card, buttons stay above it', async () => {
    const wrapper = await mountSuspended(OProductCard, { props: { product, offer, summary: true, to: '/catalog/milk' } })
    const link = wrapper.get('a[data-card-link]')
    expect(link.attributes('href')).toBe('/catalog/milk')
    expect(link.classes()).toContain('after:inset-0')
    expect(wrapper.get('h3').text()).toContain('Молоко')
    expect(wrapper.find('article').classes()).toContain('relative')
  })

  it('without `to` there is no card link', async () => {
    const wrapper = await mountSuspended(OProductCard, { props: { product, offer, summary: true } })
    expect(wrapper.find('a[data-card-link]').exists()).toBe(false)
  })

  it('summary shows only the offers count: no price and no availability on a catalog card', async () => {
    const wrapper = await mountSuspended(OProductCard, { props: { product, offer, summary: true } })
    const content = text(wrapper)
    expect(content).toContain('Цены и условия — внутри')
    expect(content).not.toContain('₸')
    expect(content).not.toContain('Наличие')
  })

  it('shows the brand in the title as «Название «Бренд»» and not as a second line (D-34)', async () => {
    const wrapper = await mountSuspended(OProductCard, { props: { product, offer, summary: true } })
    expect(wrapper.get('h3').text()).toBe('Молоко 3,2% (демо) «Пример»')
    expect(wrapper.find('[data-testid="product-brand"]').exists()).toBe(false)
  })

  it('does not repeat a brand the name already has', async () => {
    const wrapper = await mountSuspended(OProductCard, { props: { product: { ...product, name: 'Молоко «Пример» 1 л' }, offer, summary: true } })
    expect(wrapper.get('h3').text()).toBe('Молоко «Пример» 1 л')
  })

  it('labels price per unit and price per pack separately', async () => {
    const content = text(await mountCard())
    expect(content).toMatch(/600 ₸ ?за л/)
    expect(content).toMatch(/7 200 ₸ ?за упаковку/)
    expect(content).toContain('Упаковка 12 × 1 л')
  })

  it('shows an unknown price as an explicit state, never as 0', async () => {
    const content = text(await mountCard({ offer: { ...offer, packPrice: null, unitPrice: null } }))
    expect(content).toContain('Цена неизвестна')
    expect(content).not.toMatch(/\b0\s?₸/)
  })

  it('says there are no offers when there are none', async () => {
    const content = text(await mountCard({ offer: null }))
    expect(content).toContain('Нет предложений')
    expect(content).toContain('Цена неизвестна')
    expect(content).not.toContain('Наличие')
  })

  it.each([
    [1, '1 предложение'],
    [3, '3 предложения'],
    [5, '5 предложений'],
    [21, '21 предложение'],
  ])('uses the Russian plural for %i offers', async (offersCount, expected) => {
    expect(text(await mountCard({ offer: { ...offer, offersCount } }))).toContain(expected)
  })

  it('treats missing availability as unknown, never as in stock', async () => {
    const content = text(await mountCard({ offer: { ...offer, availability: undefined } }))
    expect(content).toContain('Наличие неизвестно')
    expect(content).not.toContain('Наличие подтверждено')
  })

  it('shows key characteristics as chips, brand and category', async () => {
    const content = text(await mountCard())
    expect(content).toContain('3,2%')
    expect(content).toContain('Пастеризованное')
    expect(content).toContain('«Пример»')
    expect(content).toContain('Молочные')
  })

  it('shows a placeholder icon instead of an image when there is none, and the image when given', async () => {
    const plain = await mountCard()
    expect(plain.find('img').exists()).toBe(false)

    const withImage = await mountCard({ product: { imageUrl: '/demo/milk.png' } })
    expect(withImage.get('img').attributes('src')).toBe('/demo/milk.png')
  })

  it('emits add from the default action', async () => {
    const wrapper = await mountCard()
    const add = wrapper.get('button')
    expect(add.text()).toBe('Добавить в закупку')
    expect(add.attributes('aria-label')).toBe('Добавить в закупку: Молоко 3,2% (демо) «Пример»')
    await add.trigger('click')
    expect(wrapper.emitted('add')).toHaveLength(1)
  })

  it('marks a custom position as not closed, without a price or an add action (C-03)', async () => {
    const wrapper = await mountCard({ product: { custom: true }, offer: null })
    const content = text(wrapper)
    expect(content).toContain('Своя позиция — без предложения')
    expect(content).toContain('Позиция не закрыта')
    expect(content).not.toContain('Цена неизвестна')
    expect(content).not.toContain('Нет предложений')
    expect(wrapper.find('button').exists()).toBe(false)
  })

  it('renders both layouts', async () => {
    const grid = await mountCard({ layout: 'grid' })
    const row = await mountCard({ layout: 'row' })
    expect(grid.get('article').attributes('aria-labelledby')).toBeTruthy()
    expect(row.get('article').attributes('aria-labelledby')).toBeTruthy()
    expect(row.html()).toContain('sm:flex-row')
    expect(grid.html()).not.toContain('sm:flex-row')
  })
})
