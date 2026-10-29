import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OBadge from '~/components/ui/OBadge.vue'

describe('OBadge', () => {
  it('renders the slot text and is neutral and md by default', async () => {
    const wrapper = await mountSuspended(OBadge, { slots: { default: () => 'Наличие неизвестно' } })
    expect(wrapper.text()).toBe('Наличие неизвестно')
    const classes = wrapper.classes()
    expect(classes).toContain('text-muted')
    expect(classes).toContain('rounded-control')
    expect(classes).toContain('text-xs')
  })

  it.each([
    ['info', 'bg-mint', 'text-action'],
    ['success', 'bg-success-bg', 'text-success'],
    ['warn', 'bg-warn-bg', 'text-warn'],
    ['error', 'bg-error-bg', 'text-error'],
  ] as const)('maps tone %s to its token classes', async (tone, background, text) => {
    const wrapper = await mountSuspended(OBadge, { props: { tone }, slots: { default: () => 'Статус' } })
    expect(wrapper.classes()).toEqual(expect.arrayContaining([background, text]))
  })

  it('draws a decorative icon only when asked', async () => {
    const plain = await mountSuspended(OBadge, { slots: { default: () => 'Без значка' } })
    expect(plain.find('svg').exists()).toBe(false)

    const withIcon = await mountSuspended(OBadge, { props: { icon: 'truck' }, slots: { default: () => 'Доставка' } })
    expect(withIcon.get('svg').attributes('aria-hidden')).toBe('true')
  })

  it('uses a smaller type size for sm', async () => {
    const wrapper = await mountSuspended(OBadge, { props: { size: 'sm' }, slots: { default: () => 'Мелко' } })
    expect(wrapper.classes()).toContain('text-[11px]')
  })
})
