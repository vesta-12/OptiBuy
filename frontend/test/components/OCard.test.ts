import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OCard from '~/components/ui/OCard.vue'

describe('OCard', () => {
  it('is a plain surface with the component radius by default', async () => {
    const wrapper = await mountSuspended(OCard, { slots: { default: () => 'Содержимое' } })
    expect(wrapper.element.tagName).toBe('DIV')
    expect(wrapper.classes()).toEqual(expect.arrayContaining(['bg-surface', 'rounded-component', 'shadow-soft']))
    expect(wrapper.text()).toBe('Содержимое')
  })

  it('applies variant and radius', async () => {
    const wrapper = await mountSuspended(OCard, { props: { variant: 'pear', radius: 'screen-card' } })
    expect(wrapper.classes()).toEqual(expect.arrayContaining(['bg-pear', 'text-pear-ink', 'rounded-screen-card']))
    expect(wrapper.classes()).not.toContain('text-on-action')
  })

  it('renders as the requested tag and lifts only when interactive', async () => {
    const link = await mountSuspended(OCard, { props: { as: 'a', interactive: true }, attrs: { href: '#x' } })
    expect(link.element.tagName).toBe('A')
    expect(link.classes()).toContain('hover:shadow-lift')

    const still = await mountSuspended(OCard)
    expect(still.classes()).not.toContain('hover:shadow-lift')
  })

  it('gives a button card type="button"', async () => {
    const wrapper = await mountSuspended(OCard, { props: { as: 'button' } })
    expect(wrapper.attributes('type')).toBe('button')
  })

  it('renders header and footer slots only when given', async () => {
    const bare = await mountSuspended(OCard, { slots: { default: () => 'Тело' } })
    expect(bare.find('.border-t').exists()).toBe(false)

    const full = await mountSuspended(OCard, {
      slots: { header: () => 'Шапка', default: () => 'Тело', footer: () => 'Подвал' },
    })
    expect(full.text()).toContain('Шапка')
    expect(full.text()).toContain('Подвал')
    expect(full.find('.border-t').exists()).toBe(true)
  })

  it('clips content to the radius when padding is none', async () => {
    const wrapper = await mountSuspended(OCard, { props: { padding: 'none' } })
    expect(wrapper.classes()).toContain('overflow-hidden')
  })
})
