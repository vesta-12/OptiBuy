import { afterEach, describe, expect, it, vi } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import OOneTimePassword from '~/components/domain/OOneTimePassword.vue'

const mountIt = () => mountSuspended(OOneTimePassword, { props: { login: 'owner@cafe.kz', password: 'Temp-Pass-42', siteUrl: 'https://optibuy.example' } })

afterEach(() => {
  vi.restoreAllMocks()
})

describe('OOneTimePassword', () => {
  it('shows the password once with a warning, the login and a message with the sign-in address', async () => {
    const wrapper = await mountIt()
    expect(wrapper.get('[data-testid="otp-value"]').text()).toBe('Temp-Pass-42')
    expect(wrapper.text()).toContain('owner@cafe.kz')
    const message = wrapper.get('[data-testid="otp-message"]').text()
    expect(message).toContain('https://optibuy.example/auth/login')
    expect(message).toContain('owner@cafe.kz')
    expect(message).toContain('Temp-Pass-42')
    expect(wrapper.find('[role="alert"]').exists()).toBe(true)
  })

  it('copies the password and the message and says so', async () => {
    const writeText = vi.fn(async (_text: string) => undefined)
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
    const wrapper = await mountIt()
    const buttons = wrapper.findAll('button')
    await buttons[0]!.trigger('click')
    await flushPromises()
    expect(writeText).toHaveBeenLastCalledWith('Temp-Pass-42')
    expect(wrapper.get('[role="status"]').text().length).toBeGreaterThan(0)
    await buttons[1]!.trigger('click')
    await flushPromises()
    expect(writeText.mock.calls.at(-1)![0]).toContain('https://optibuy.example/auth/login')
    vi.unstubAllGlobals()
  })

  it('tells when the clipboard is not available', async () => {
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText: () => Promise.reject(new Error('denied')) } })
    const wrapper = await mountIt()
    await wrapper.findAll('button')[0]!.trigger('click')
    await flushPromises()
    expect(wrapper.get('[role="status"]').classes()).toContain('text-error')
    vi.unstubAllGlobals()
  })
})
