import { afterEach, describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises, type VueWrapper } from '@vue/test-utils'
import LoginPage from '~/pages/auth/login.vue'
import PhonePage from '~/pages/auth/phone.vue'

let wrapper: VueWrapper | undefined
afterEach(() => wrapper?.unmount())

describe('phone-first auth pages', () => {
  it('opens on SMS and Telegram without requiring an e-mail/password', async () => {
    wrapper = await mountSuspended(LoginPage, { route: '/auth/login' })
    expect(wrapper.find('input[type="email"]').exists()).toBe(false)
    expect(wrapper.find('input[type="password"]').exists()).toBe(false)
    expect(wrapper.text()).not.toMatch(/демонстраци|макет|демо/i)
    expect(wrapper.findAll('[role="group"] button').map(button => button.text())).toEqual([
      'Войти по номеру телефона', 'Продолжить через Telegram',
    ])
  })

  it('reveals and focuses the optional e-mail form only after choosing it', async () => {
    wrapper = await mountSuspended(LoginPage, { route: '/auth/login?providers=email', attachTo: document.body })
    const trigger = wrapper.get('[aria-controls="email-sign-in"]')
    expect(wrapper.find('#email-sign-in').exists()).toBe(false)
    await trigger.trigger('click')
    await flushPromises()
    expect(wrapper.find('#email-sign-in input[type="email"]').exists()).toBe(true)
    expect(document.activeElement).toBe(wrapper.get('#email-sign-in input').element)
    await trigger.trigger('click')
    expect(wrapper.find('#email-sign-in').exists()).toBe(false)
  })

  it('uses WhatsApp when SMS is not available and never says an SMS was sent', async () => {
    wrapper = await mountSuspended(PhonePage, { route: '/auth/phone?providers=whatsapp-only&channel=SMS', attachTo: document.body })
    await wrapper.get('input[type="tel"]').setValue('+7 700 000 00 08')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(document.activeElement).toBe(wrapper.get('input[autocomplete="one-time-code"]').element)
    expect(wrapper.text()).toContain('Выбранный способ: WhatsApp')
    expect(wrapper.text()).not.toMatch(/мы отправили|сообщение отправлено/i)
    expect(wrapper.text()).not.toContain('Выбранный способ: SMS')
  })

  it('does not expose a phone or code form when phone login is disabled, even on a direct code URL', async () => {
    wrapper = await mountSuspended(PhonePage, { route: '/auth/phone?providers=none&step=code' })
    expect(wrapper.find('form').exists()).toBe(false)
    expect(wrapper.find('input').exists()).toBe(false)
    expect(wrapper.text()).toContain('Вход временно недоступен')
  })

  it('rejects an invalid phone without moving to the code screen', async () => {
    wrapper = await mountSuspended(PhonePage, { route: '/auth/phone' })
    await wrapper.get('input[type="tel"]').setValue('123')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.find('input[type="tel"]').exists()).toBe(true)
    expect(wrapper.find('input[autocomplete="one-time-code"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('Проверьте номер')
  })
})
