import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OQuantityStepper from '~/components/ui/OQuantityStepper.vue'
import type { SaleUnit } from '~/utils/api-types-procurement'

const pack: SaleUnit = { kind: 'PACK', label: 'Бутылка 1,5 л' }
const cheese: SaleUnit = { kind: 'WEIGHT', unit: 'KG', step: '0.5', min: '1', label: 'кг' }

const mount = (modelValue: number, saleUnit: SaleUnit) =>
  mountSuspended(OQuantityStepper, { props: { modelValue, saleUnit, label: 'Вода' } })

const emitted = (wrapper: Awaited<ReturnType<typeof mount>>) => wrapper.emitted('update:modelValue')?.map(args => args[0])

describe('OQuantityStepper', () => {
  it('steps packs by one with + and −', async () => {
    const wrapper = await mount(3, pack)
    const buttons = wrapper.findAll('button')
    await buttons[1]!.trigger('click')
    await buttons[0]!.trigger('click')
    expect(emitted(wrapper)).toEqual([4, 2])
  })

  it('turns − into «Убрать» at the minimum and emits 0', async () => {
    const wrapper = await mount(1, pack)
    const minus = wrapper.findAll('button')[0]!
    expect(minus.attributes('aria-label')).toContain('Убрать из корзины')
    await minus.trigger('click')
    expect(emitted(wrapper)).toEqual([0])
  })

  it('steps weight by the supplier step and shows the decimal comma and the unit', async () => {
    const wrapper = await mount(1.5, cheese)
    expect((wrapper.get('input').element as HTMLInputElement).value).toBe('1,5')
    expect(wrapper.text()).toContain('кг')
    await wrapper.findAll('button')[1]!.trigger('click')
    expect(emitted(wrapper)).toEqual([2])
  })

  it('brings a typed value to the nearest allowed one on blur', async () => {
    const wrapper = await mount(2, cheese)
    const input = wrapper.get('input')
    await input.trigger('focus')
    await input.setValue('1,3')
    await input.trigger('blur')
    expect(emitted(wrapper)).toEqual([1.5])
  })

  it('rounds typed packs to a whole number and treats 0 as removal', async () => {
    const wrapper = await mount(2, pack)
    const input = wrapper.get('input')
    await input.trigger('focus')
    await input.setValue('4,4')
    await input.trigger('blur')
    await input.trigger('focus')
    await input.setValue('0')
    await input.trigger('blur')
    expect(emitted(wrapper)).toEqual([4, 0])
  })

  it('ignores text that is not a number', async () => {
    const wrapper = await mount(2, pack)
    const input = wrapper.get('input')
    await input.trigger('focus')
    await input.setValue('abc')
    await input.trigger('blur')
    expect(emitted(wrapper)).toBeUndefined()
  })

  it('moves with ArrowUp and ArrowDown and labels the group for assistive tech', async () => {
    const wrapper = await mount(3, pack)
    await wrapper.get('input').trigger('keydown', { key: 'ArrowUp' })
    await wrapper.get('input').trigger('keydown', { key: 'ArrowDown' })
    expect(emitted(wrapper)).toEqual([4, 2])
    expect(wrapper.get('[role="group"]').attributes('aria-label')).toContain('Вода')
  })

  it('cannot change anything while disabled', async () => {
    const wrapper = await mountSuspended(OQuantityStepper, { props: { modelValue: 3, saleUnit: pack, label: 'Вода', disabled: true } })
    expect(wrapper.findAll('button').every(button => button.attributes('disabled') !== undefined)).toBe(true)
  })
})

describe('OQuantityStepper layout', () => {
  it('centres value and unit as one group between two equal buttons', async () => {
    const wrapper = await mount(2, cheese)
    const input = wrapper.get('input')
    expect(input.classes()).toContain('text-center')
    expect(input.classes()).not.toContain('text-right')
    expect(input.classes()).toContain('tabular-nums')
    expect(input.attributes('style')).toContain('ch')
    expect(input.element.parentElement?.classList.contains('justify-center')).toBe(true)
    const [minus, plus] = wrapper.findAll('button')
    const size = (classes: string[]) => classes.filter(name => name.startsWith('size-'))
    expect(size(minus!.classes())).toEqual(size(plus!.classes()))
  })

  it('keeps the same button size when − turns into the trash button', async () => {
    const wrapper = await mount(1, pack)
    const minus = wrapper.findAll('button')[0]!
    const plus = wrapper.findAll('button')[1]!
    expect(minus.classes()).toContain('size-9')
    expect(plus.classes()).toContain('size-9')
  })
})
