import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OStatusTile from '~/components/ui/OStatusTile.vue'

describe('OStatusTile', () => {
  it('shows the title and the description slot', async () => {
    const wrapper = await mountSuspended(OStatusTile, {
      props: { tone: 'warn', title: 'Доставка требует уточнения' },
      slots: { default: () => 'Неизвестная сумма не считается бесплатной.' },
    })
    expect(wrapper.text()).toContain('Доставка требует уточнения')
    expect(wrapper.text()).toContain('Неизвестная сумма не считается бесплатной.')
  })

  it('tints the icon backdrop by tone and keeps the icon decorative', async () => {
    const wrapper = await mountSuspended(OStatusTile, { props: { tone: 'success', title: 'Цена подтверждена' } })
    expect(wrapper.html()).toContain('bg-success-bg')
    expect(wrapper.get('svg').attributes('aria-hidden')).toBe('true')
  })

  it('omits the description block when the slot is empty', async () => {
    const wrapper = await mountSuspended(OStatusTile, { props: { title: 'Только заголовок' } })
    expect(wrapper.findAll('p')).toHaveLength(1)
    expect(wrapper.find('.leading-relaxed').exists()).toBe(false)
  })
})
