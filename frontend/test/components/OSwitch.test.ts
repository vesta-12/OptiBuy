import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OSwitch from '~/components/ui/OSwitch.vue'

describe('OSwitch', () => {
  it('keeps the switch at the top of the row when a description makes it taller', async () => {
    const wrapper = await mountSuspended(OSwitch, { props: { label: 'Только с подтверждённым профилем', description: 'Подтверждено право управления профилем.' } })
    expect(wrapper.get('div').classes()).toContain('items-start')
    expect(wrapper.get('div').classes()).not.toContain('items-center')
  })

  it('is OFF by default (consent is never pre-given)', async () => {
    const wrapper = await mountSuspended(OSwitch, { props: { label: 'Разрешить аналоги' } })
    const control = wrapper.get('[role="switch"]')
    expect(control.attributes('aria-checked')).toBe('false')
    expect(control.attributes('data-state')).toBe('unchecked')
  })

  it('toggles on click and reports the new value', async () => {
    const wrapper = await mountSuspended(OSwitch, { props: { label: 'Разрешить аналоги' } })
    await wrapper.get('[role="switch"]').trigger('click')
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([true])
    expect(wrapper.get('[role="switch"]').attributes('aria-checked')).toBe('true')
  })

  it('follows v-model and links the label and the consent description', async () => {
    const wrapper = await mountSuspended(OSwitch, {
      props: {
        label: 'Разрешить перепокупку из-за упаковки',
        description: 'Согласие явное',
        modelValue: false,
      },
    })
    const control = wrapper.get('[role="switch"]')
    expect(wrapper.get('label').attributes('for')).toBe(control.attributes('id'))
    expect(wrapper.get(`#${control.attributes('aria-describedby')}`).text()).toBe('Согласие явное')

    await wrapper.setProps({ modelValue: true })
    expect(control.attributes('aria-checked')).toBe('true')
  })

  it('does not toggle while disabled', async () => {
    const wrapper = await mountSuspended(OSwitch, { props: { label: 'Аналоги', disabled: true } })
    await wrapper.get('[role="switch"]').trigger('click')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  })
})
