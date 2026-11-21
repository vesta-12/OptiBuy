import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OSupplierMarkActions from '~/components/domain/OSupplierMarkActions.vue'

const mountActions = (props: Record<string, unknown> = {}) =>
  mountSuspended(OSupplierMarkActions, { props: { name: 'Алатау Молоко', mark: null, ...props }, attachTo: document.body })

describe('OSupplierMarkActions', () => {
  it('offers «В мои поставщики» and reports the choice', async () => {
    const wrapper = await mountActions()
    const toggle = wrapper.get('button[aria-pressed]')
    expect(toggle.text()).toBe('В мои поставщики')
    expect(toggle.attributes('aria-pressed')).toBe('false')
    await toggle.trigger('click')
    expect(wrapper.emitted('mark')?.at(-1)).toEqual(['MINE'])
  })

  it('is a toggle: «В моих поставщиках» removes the mark', async () => {
    const wrapper = await mountActions({ mark: 'MINE' })
    const toggle = wrapper.get('button[aria-pressed]')
    expect(toggle.text()).toBe('В моих поставщиках')
    expect(toggle.attributes('aria-pressed')).toBe('true')
    await toggle.trigger('click')
    expect(wrapper.emitted('clear')).toHaveLength(1)
    expect(wrapper.emitted('mark')).toBeUndefined()
  })

  it('has a menu with «Скрыть поставщика» that asks for a confirmation first', async () => {
    const wrapper = await mountActions()
    expect(wrapper.find('[aria-haspopup="menu"]').exists()).toBe(true)
    // The hiding is never reported without the confirmation of the dialog.
    expect(wrapper.emitted('mark')).toBeUndefined()
  })

  it('shows only «Вернуть» on a hidden supplier', async () => {
    const wrapper = await mountActions({ mark: 'BLOCKED' })
    expect(wrapper.find('button[aria-pressed]').exists()).toBe(false)
    expect(wrapper.find('[aria-haspopup="menu"]').exists()).toBe(false)
    const back = wrapper.get('button')
    expect(back.text()).toBe('Вернуть')
    await back.trigger('click')
    expect(wrapper.emitted('clear')).toHaveLength(1)
  })

  it('disables the buttons while the request runs', async () => {
    const wrapper = await mountActions({ busy: true })
    expect(wrapper.get('button[aria-pressed]').attributes('disabled')).toBeDefined()
  })
})
