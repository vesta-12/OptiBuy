import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OAlert from '~/components/ui/OAlert.vue'

describe('OAlert', () => {
  it.each([
    ['error', 'alert'],
    ['warn', 'alert'],
    ['info', 'status'],
    ['success', 'status'],
  ] as const)('tone %s has role="%s"', async (tone, role) => {
    const wrapper = await mountSuspended(OAlert, { props: { tone, title: 'Заголовок' } })
    expect(wrapper.attributes('role')).toBe(role)
  })

  it('is an info status by default and shows title and description', async () => {
    const wrapper = await mountSuspended(OAlert, {
      props: { title: 'Цены загружены' },
      slots: { default: () => 'Дата и источник рядом с ценой.' },
    })
    expect(wrapper.attributes('role')).toBe('status')
    expect(wrapper.text()).toContain('Цены загружены')
    expect(wrapper.text()).toContain('Дата и источник рядом с ценой.')
  })

  it('has no close button unless dismissible', async () => {
    const wrapper = await mountSuspended(OAlert, { props: { title: 'Без закрытия' } })
    expect(wrapper.find('button').exists()).toBe(false)
  })

  it('emits close from a button labelled with common.close', async () => {
    const wrapper = await mountSuspended(OAlert, { props: { dismissible: true, title: 'Закрой меня' } })
    const close = wrapper.get('button')
    expect(close.attributes('aria-label')).toBe('Закрыть')
    await close.trigger('click')
    expect(wrapper.emitted('close')).toHaveLength(1)
  })

  it('renders the actions slot', async () => {
    const wrapper = await mountSuspended(OAlert, {
      props: { tone: 'error', title: 'Не удалось' },
      slots: { actions: () => 'Повторить' },
    })
    expect(wrapper.text()).toContain('Повторить')
  })
})
