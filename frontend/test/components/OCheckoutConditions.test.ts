import { describe, expect, it, vi } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OCheckoutConditions from '~/components/domain/OCheckoutConditions.vue'

describe('OCheckoutConditions', () => {
  it('starts with both consents OFF and explains them', async () => {
    const wrapper = await mountSuspended(OCheckoutConditions, { props: { date: '2026-11-21', recalculate: vi.fn() } })
    const switches = wrapper.findAll('[role="switch"]')
    expect(switches).toHaveLength(2)
    expect(switches.every(item => item.attributes('aria-checked') === 'false')).toBe(true)
    expect(wrapper.text()).toContain('Искать альтернативы')
    expect(wrapper.text()).toContain('Строки «Только этот товар» не заменяются')
    expect(wrapper.text()).toContain('Разрешить лишний объём из-за фасовки')
  })

  it('changing a condition recalculates nothing; only the button does', async () => {
    const recalculate = vi.fn()
    const wrapper = await mountSuspended(OCheckoutConditions, { props: { date: '2026-11-21', recalculate } })
    await wrapper.get('[role="switch"]').trigger('click')
    expect(wrapper.emitted('update:alternatives')?.at(-1)).toEqual([true])
    expect(recalculate).not.toHaveBeenCalled()
    const button = wrapper.findAll('button').find(item => item.text() === 'Пересчитать')
    await button!.trigger('click')
    expect(recalculate).toHaveBeenCalledTimes(1)
  })

  it('cannot recalculate with an invalid date', async () => {
    const wrapper = await mountSuspended(OCheckoutConditions, { props: { date: '', dateError: 'Выберите дату', recalculate: vi.fn() } })
    const button = wrapper.findAll('button').find(item => item.text() === 'Пересчитать')
    expect(button!.attributes('disabled')).toBeDefined()
  })
})
