import { afterEach, describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import type { VueWrapper } from '@vue/test-utils'
import OSignInMethods from '~/components/domain/OSignInMethods.vue'
import type { AuthProviders } from '~/types/auth'

let wrapper: VueWrapper | undefined
afterEach(() => wrapper?.unmount())
const providers = (): AuthProviders => ({
  password: true, google: true, apple: true,
  phone: { sms: true, whatsapp: true },
  telegram: { enabled: true, botUsername: 'demo' },
})

describe('sign-in availability and priority (C-01)', () => {
  it('orders SMS/Telegram, WhatsApp and then e-mail before optional providers', async () => {
    wrapper = await mountSuspended(OSignInMethods, { props: { providers: providers() } })
    const buttons = wrapper.findAll('button')
    expect(buttons.map(button => button.text())).toEqual([
      'Войти по номеру телефона', 'Продолжить через Telegram', 'Получить код в WhatsApp',
      'Войти по почте', 'Продолжить через Google', 'Продолжить через Apple',
    ])
    await buttons[0]!.trigger('click')
    expect(wrapper.emitted('select')).toEqual([['sms']])
    expect(wrapper.findAll('a')).toHaveLength(0) // No unverified callback/navigation in this component.
  })

  it('does not expose disabled methods or an e-mail control', async () => {
    const flags = providers()
    flags.password = flags.google = flags.apple = flags.phone.whatsapp = false
    wrapper = await mountSuspended(OSignInMethods, { props: { providers: flags } })
    expect(wrapper.findAll('button').map(button => button.text())).toEqual([
      'Войти по номеру телефона', 'Продолжить через Telegram',
    ])
    expect(wrapper.find('[aria-controls="email-sign-in"]').exists()).toBe(false)
  })

  it('supports a WhatsApp-only installation without offering SMS', async () => {
    const flags = providers()
    flags.password = flags.google = flags.apple = flags.phone.sms = flags.telegram.enabled = false
    wrapper = await mountSuspended(OSignInMethods, { props: { providers: flags } })
    expect(wrapper.findAll('button')).toHaveLength(1)
    expect(wrapper.get('button').text()).toBe('Получить код в WhatsApp')
    await wrapper.get('button').trigger('click')
    expect(wrapper.emitted('select')).toEqual([['whatsapp']])
  })

  it('shows an unavailable state with no login actions when all methods are disabled', async () => {
    const flags = providers()
    flags.password = flags.google = flags.apple = flags.phone.sms = flags.phone.whatsapp = flags.telegram.enabled = false
    wrapper = await mountSuspended(OSignInMethods, { props: { providers: flags } })
    expect(wrapper.findAll('button')).toHaveLength(0)
    expect(wrapper.text()).toContain('Вход временно недоступен')
  })

  it('announces the state of the optional e-mail form', async () => {
    wrapper = await mountSuspended(OSignInMethods, { props: { providers: providers(), emailOpen: false } })
    const button = wrapper.get('[aria-controls="email-sign-in"]')
    expect(button.attributes('aria-expanded')).toBe('false')
    await wrapper.setProps({ emailOpen: true })
    expect(button.attributes('aria-expanded')).toBe('true')
  })
})
