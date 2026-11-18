import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OCatalogOffer from '~/components/domain/OCatalogOffer.vue'
import type { Offer } from '~/utils/api-types-catalog'
import known from '../../../docs/api/fixtures/catalog/offer-detail.json'
import unknownPrice from '../../../docs/api/fixtures/catalog/offer-detail-unknown-price.json'

const withImage = (url: string | null): Offer => ({ ...(known.body as unknown as Offer), imageUrl: url })
const mountOffer = (offer: Offer) => mountSuspended(OCatalogOffer, { props: { offer } })
const text = (wrapper: Awaited<ReturnType<typeof mountOffer>>) => wrapper.text().replace(/\s+/g, ' ')

describe('OCatalogOffer tabs', () => {
  it('opens on «Главное» with the product picture, price and availability only', async () => {
    const offer = withImage('/_preview/milk.svg')
    const wrapper = await mountOffer(offer)
    const tabs = wrapper.findAll('[role="tab"]')
    expect(tabs.map(tab => tab.text())).toEqual(['Главное', 'Подробно'])
    expect(tabs[0]!.attributes('aria-selected')).toBe('true')
    expect(tabs[1]!.attributes('aria-selected')).toBe('false')

    const image = wrapper.find('img')
    expect(image.attributes('src')).toBe('/_preview/milk.svg')
    expect(image.attributes('alt')).toBe(offer.title)
    expect(image.attributes('loading')).toBe('lazy')

    const content = text(wrapper)
    expect(content).toContain('Наличие')
    expect(content).not.toContain('Зона доставки')
    expect(content).not.toContain('Фасовка')
  })

  it('shows a placeholder, not a broken image, when the offer has no picture', async () => {
    const wrapper = await mountOffer(withImage(null))
    expect(wrapper.find('img').exists()).toBe(false)
    expect(wrapper.find('svg').exists()).toBe(true)
  })

  it('«Подробно» holds the full facts: pack, price status, zone coverage', async () => {
    const wrapper = await mountOffer(withImage(null))
    await wrapper.findAll('[role="tab"]')[1]!.trigger('mousedown', { button: 0 })
    const content = text(wrapper)
    expect(content).toContain('Фасовка')
    expect(content).toContain('Зона доставки')
    expect(content).toContain('Наличие')
    expect(wrapper.findAll('[role="tab"]')[1]!.attributes('aria-selected')).toBe('true')
  })

  it('an unknown price stays «Цена не указана» on the main tab, never 0', async () => {
    const offer = unknownPrice.body as unknown as Offer
    const content = text(await mountOffer(offer))
    expect(content).toContain('Цена не указана')
    expect(content).not.toMatch(/\b0\s?₸/)
  })
})
