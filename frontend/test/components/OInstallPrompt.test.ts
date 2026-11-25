import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OInstallPrompt from '~/components/layout/OInstallPrompt.vue'

describe('OInstallPrompt', () => {
  it('is a labelled region', async () => {
    const wrapper = await mountSuspended(OInstallPrompt, { props: { variant: 'android', contained: true } })
    expect(wrapper.attributes('aria-label')).toBe('Установка приложения')
    expect(wrapper.text()).toContain('Установите OptiBuy')
  })

  it('android: shows «Установить» and emits install', async () => {
    const wrapper = await mountSuspended(OInstallPrompt, { props: { variant: 'android', contained: true } })
    const action = wrapper.findAll('button').find(button => button.text() === 'Установить')
    expect(action).toBeDefined()
    expect(wrapper.text()).not.toContain('Как установить')
    await action!.trigger('click')
    expect(wrapper.emitted('install')).toHaveLength(1)
    expect(wrapper.emitted('how')).toBeUndefined()
  })

  it('ios: shows «Как установить» and emits how', async () => {
    const wrapper = await mountSuspended(OInstallPrompt, { props: { variant: 'ios', contained: true } })
    const action = wrapper.findAll('button').find(button => button.text() === 'Как установить')
    expect(action).toBeDefined()
    await action!.trigger('click')
    expect(wrapper.emitted('how')).toHaveLength(1)
    expect(wrapper.emitted('install')).toBeUndefined()
  })

  it('emits dismiss from «Не сейчас»', async () => {
    const wrapper = await mountSuspended(OInstallPrompt, { props: { variant: 'ios', contained: true } })
    const dismiss = wrapper.findAll('button').find(button => button.text() === 'Не сейчас')
    expect(dismiss).toBeDefined()
    await dismiss!.trigger('click')
    expect(wrapper.emitted('dismiss')).toHaveLength(1)
  })
})
