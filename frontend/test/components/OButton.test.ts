import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OButton from '~/components/ui/OButton.vue'

describe('OButton', () => {
  it('renders a native button with type="button" by default', async () => {
    const wrapper = await mountSuspended(OButton, { slots: { default: () => 'Сохранить' } })
    const button = wrapper.get('button')
    expect(button.attributes('type')).toBe('button')
    expect(button.text()).toBe('Сохранить')
  })

  it('labels icon-only buttons for assistive tech', async () => {
    const wrapper = await mountSuspended(OButton, { props: { icon: 'copy', label: 'Скопировать запрос' } })
    expect(wrapper.get('button').attributes('aria-label')).toBe('Скопировать запрос')
  })

  it('is disabled and busy while loading', async () => {
    const wrapper = await mountSuspended(OButton, { props: { loading: true }, slots: { default: () => 'Ждём' } })
    const button = wrapper.get('button')
    expect(button.attributes('disabled')).toBeDefined()
    expect(button.attributes('aria-busy')).toBe('true')
  })

  it('never uses on-action (white) text on the pear variant', async () => {
    const wrapper = await mountSuspended(OButton, { props: { variant: 'pear' } })
    const classes = wrapper.get('button').classes()
    expect(classes).toContain('text-pear-ink')
    expect(classes).not.toContain('text-on-action')
  })
})
