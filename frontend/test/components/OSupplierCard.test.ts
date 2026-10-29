import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OSupplierCard from '~/components/domain/OSupplierCard.vue'
import type { SupplierSummary } from '~/utils/catalog-view'

const base: SupplierSummary = {
  id: 's1',
  name: 'Поставщик A (демо)',
  categories: ['Молочные продукты'],
  deliveryStatus: 'needs_clarification',
  contacts: [],
  origin: 'claimed',
}

const mountCard = (supplier: Partial<SupplierSummary> = {}, props: { mine?: boolean } = {}) =>
  mountSuspended(OSupplierCard, { props: { supplier: { ...base, ...supplier }, ...props } })

describe('OSupplierCard', () => {
  it('renders only the contact channels that exist', async () => {
    const wrapper = await mountCard({ contacts: [{ channel: 'phone', value: '+7 700 123-45-67' }] })
    const links = wrapper.findAll('a')
    expect(links).toHaveLength(1)
    expect(links[0]!.attributes('href')).toBe('tel:+77001234567')
    expect(wrapper.text()).toContain('Телефон')
    expect(wrapper.text()).not.toContain('WhatsApp')
    expect(wrapper.text()).not.toContain('Почта')
  })

  it('says contacts are not specified instead of inventing channels', async () => {
    const wrapper = await mountCard({ contacts: [] })
    expect(wrapper.findAll('a')).toHaveLength(0)
    expect(wrapper.text()).toContain('Контакты не указаны')
  })

  it('does not render a channel whose value cannot form a link', async () => {
    const wrapper = await mountCard({ contacts: [{ channel: 'whatsapp', value: '' }] })
    expect(wrapper.findAll('a')).toHaveLength(0)
    expect(wrapper.text()).toContain('Контакты не указаны')
  })

  it('opens WhatsApp in a new tab without leaking the opener', async () => {
    const wrapper = await mountCard({ contacts: [{ channel: 'whatsapp', value: '+7 700 123-45-67' }] })
    const link = wrapper.get('a')
    expect(link.attributes('href')).toBe('https://wa.me/77001234567')
    expect(link.attributes('target')).toBe('_blank')
    expect(link.attributes('rel')).toContain('noopener')
  })

  it('shows an unknown minimum order as «Минимум не указан», never as 0', async () => {
    const wrapper = await mountCard({ minOrder: null })
    expect(wrapper.text()).toContain('Минимум не указан')
    expect(wrapper.text()).not.toMatch(/\b0\s?₸/)

    const missing = await mountCard({ minOrder: undefined })
    expect(missing.text()).toContain('Минимум не указан')
  })

  it('shows a known minimum order', async () => {
    const wrapper = await mountCard({ minOrder: { amount: '10000', currency: 'KZT' } })
    expect(wrapper.text().replace(/\s/g, ' ')).toContain('10 000 ₸')
    expect(wrapper.text()).not.toContain('Минимум не указан')
  })

  it('keeps unclear delivery as a status, never as free delivery', async () => {
    const wrapper = await mountCard({ deliveryStatus: 'needs_clarification' })
    expect(wrapper.text()).toContain('Доставка требует уточнения')
    expect(wrapper.text()).not.toContain('Бесплатная')
  })

  it('marks «Мой поставщик» as the cafe choice and never as «Надёжный»', async () => {
    const mine = await mountCard({}, { mine: true })
    expect(mine.text()).toContain('Мой поставщик')
    expect(mine.text()).not.toMatch(/Надёжн/i)

    const other = await mountCard({}, { mine: false })
    expect(other.text()).not.toContain('Мой поставщик')
    expect(other.text()).not.toMatch(/Надёжн/i)
  })

  it('distinguishes a profile managed by the supplier from one found in sources', async () => {
    const claimed = await mountCard({ origin: 'claimed' })
    expect(claimed.text()).toContain('Профиль ведёт поставщик')
    expect(claimed.text()).not.toContain('не подтверждён поставщиком')

    const found = await mountCard({ origin: 'found_in_sources' })
    expect(found.text()).toContain('Профиль из открытых источников — не подтверждён поставщиком')
    expect(found.text()).not.toContain('Профиль ведёт поставщик')
  })

  it('shows the source and the date of the information', async () => {
    const wrapper = await mountCard({ source: 'демопрайс', updatedAt: '2026-10-28T12:00:00' })
    expect(wrapper.text()).toContain('Источник: демопрайс, от 28 октября 2026')
  })

  it('emits open from the details button', async () => {
    const wrapper = await mountCard()
    await wrapper.get('button').trigger('click')
    expect(wrapper.emitted('open')).toHaveLength(1)
  })
})
