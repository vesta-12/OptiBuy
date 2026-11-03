import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OStatCard from '~/components/ui/OStatCard.vue'

describe('OStatCard', () => {
  it('renders label, value and hint', async () => {
    const wrapper = await mountSuspended(OStatCard, {
      props: { label: 'Открытые запросы', value: 4, hint: 'Ждут ответа поставщиков' },
    })
    expect(wrapper.text()).toContain('Открытые запросы')
    expect(wrapper.text()).toContain('4')
    expect(wrapper.text()).toContain('Ждут ответа поставщиков')
    expect(wrapper.find('.font-display').classes()).toContain('tabular-nums')
  })

  it('shows a real zero as 0', async () => {
    const wrapper = await mountSuspended(OStatCard, { props: { label: 'Отклонено', value: 0 } })
    expect(wrapper.get('.font-display').text()).toBe('0')
  })

  it('shows «—» plus a screen-reader word for a null value, never 0', async () => {
    const wrapper = await mountSuspended(OStatCard, { props: { label: 'Сумма доставки', value: null } })
    const value = wrapper.get('.font-display')
    expect(value.get('[aria-hidden="true"]').text()).toBe('—')
    expect(value.get('.sr-only').text()).toBe('Значение неизвестно')
    expect(value.text()).not.toMatch(/\b0\b/)
  })

  it('is a plain block without `to`', async () => {
    const wrapper = await mountSuspended(OStatCard, { props: { label: 'Поставщики', value: '12' } })
    expect(wrapper.element.tagName).toBe('DIV')
    expect(wrapper.find('a').exists()).toBe(false)
  })

  it('becomes a link with a hover lift when `to` is set', async () => {
    const wrapper = await mountSuspended(OStatCard, { props: { label: 'Поставщики', value: 12, to: '/my-suppliers' } })
    expect(wrapper.element.tagName).toBe('A')
    expect(wrapper.attributes('href')).toBe('/my-suppliers')
    expect(wrapper.classes().join(' ')).toContain('hover:shadow-lift')
  })

  it('renders the icon chip only when an icon is given and tints it by tone', async () => {
    const without = await mountSuspended(OStatCard, { props: { label: 'A', value: 1 } })
    expect(without.find('svg').exists()).toBe(false)

    const withIcon = await mountSuspended(OStatCard, { props: { label: 'A', value: 1, icon: 'clock', tone: 'warn' } })
    expect(withIcon.find('svg').exists()).toBe(true)
    expect(withIcon.html()).toContain('bg-warn-bg')
  })
})
