import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OChip from '~/components/ui/OChip.vue'

describe('OChip', () => {
  it('toggles aria-pressed and emits update:pressed', async () => {
    const wrapper = await mountSuspended(OChip, { slots: { default: () => 'Молочное' } })
    const button = wrapper.get('button')
    expect(button.attributes('aria-pressed')).toBe('false')

    await button.trigger('click')
    expect(wrapper.emitted('update:pressed')?.[0]).toEqual([true])
    expect(button.attributes('aria-pressed')).toBe('true')

    await button.trigger('click')
    expect(wrapper.emitted('update:pressed')?.[1]).toEqual([false])
    expect(button.attributes('aria-pressed')).toBe('false')
  })

  it('reflects the controlled pressed prop', async () => {
    const wrapper = await mountSuspended(OChip, { props: { pressed: true }, slots: { default: () => 'Кофе' } })
    const button = wrapper.get('button')
    expect(button.attributes('aria-pressed')).toBe('true')
    expect(button.classes()).toContain('text-pear-ink')
    expect(button.classes()).not.toContain('text-on-action')
  })

  it('shows the count when given', async () => {
    const wrapper = await mountSuspended(OChip, { props: { count: 6 }, slots: { default: () => 'Выпечка' } })
    expect(wrapper.text()).toContain('6')
  })

  it('removable chip has a labelled remove button and emits remove', async () => {
    const wrapper = await mountSuspended(OChip, {
      props: { removable: true, removeLabel: 'Убрать фильтр: Молочное' },
      slots: { default: () => 'Молочное' },
    })
    expect(wrapper.find('[aria-pressed]').exists()).toBe(false)
    const remove = wrapper.get('button')
    expect(remove.attributes('aria-label')).toBe('Убрать фильтр: Молочное')

    await remove.trigger('click')
    expect(wrapper.emitted('remove')).toHaveLength(1)
  })

  it('falls back to the default remove label from i18n', async () => {
    const wrapper = await mountSuspended(OChip, { props: { removable: true }, slots: { default: () => 'Молочное' } })
    expect(wrapper.get('button').attributes('aria-label')).toBe('Убрать фильтр')
  })
})
