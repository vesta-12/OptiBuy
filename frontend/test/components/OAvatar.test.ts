import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OAvatar from '~/components/ui/OAvatar.vue'

describe('OAvatar', () => {
  it('shows the first letters of the first two words, uppercased', async () => {
    const wrapper = await mountSuspended(OAvatar, { props: { name: 'иван петров сидоров' } })
    expect(wrapper.text()).toBe('ИП')
  })

  it('shows one initial for a single word', async () => {
    const wrapper = await mountSuspended(OAvatar, { props: { name: 'lagoon' } })
    expect(wrapper.text()).toBe('L')
  })

  it('skips quotes and punctuation when picking initials', async () => {
    const wrapper = await mountSuspended(OAvatar, { props: { name: 'Кафе «Лагуна»' } })
    expect(wrapper.text()).toBe('КЛ')
  })

  it('falls back to an icon when the name has no letters', async () => {
    const wrapper = await mountSuspended(OAvatar, { props: { name: '   ' } })
    expect(wrapper.text()).toBe('')
    expect(wrapper.find('svg').exists()).toBe(true)
  })

  it('is decorative (aria-hidden, no role) by default', async () => {
    const wrapper = await mountSuspended(OAvatar, { props: { name: 'Анна Ким' } })
    const root = wrapper.get('span')
    expect(root.attributes('aria-hidden')).toBe('true')
    expect(root.attributes('role')).toBeUndefined()
    expect(root.attributes('aria-label')).toBeUndefined()
  })

  it('becomes a named image when not decorative', async () => {
    const wrapper = await mountSuspended(OAvatar, { props: { name: 'Анна Ким', decorative: false } })
    const root = wrapper.get('span')
    expect(root.attributes('role')).toBe('img')
    expect(root.attributes('aria-label')).toBe('Анна Ким')
    expect(root.attributes('aria-hidden')).toBeUndefined()
  })

  it('renders the photo when src is set and falls back to initials if it fails to load', async () => {
    const wrapper = await mountSuspended(OAvatar, { props: { name: 'Анна Ким', src: '/brand/missing.png' } })
    const image = wrapper.get('img')
    expect(image.attributes('src')).toBe('/brand/missing.png')
    expect(image.attributes('alt')).toBe('')

    await image.trigger('error')
    expect(wrapper.find('img').exists()).toBe(false)
    expect(wrapper.text()).toBe('АК')
  })

  it('maps sizes to 28 / 36 / 48 px classes', async () => {
    const sm = await mountSuspended(OAvatar, { props: { name: 'А', size: 'sm' } })
    const md = await mountSuspended(OAvatar, { props: { name: 'А' } })
    const lg = await mountSuspended(OAvatar, { props: { name: 'А', size: 'lg' } })
    expect(sm.get('span').classes()).toContain('size-7')
    expect(md.get('span').classes()).toContain('size-9')
    expect(lg.get('span').classes()).toContain('size-12')
  })
})
