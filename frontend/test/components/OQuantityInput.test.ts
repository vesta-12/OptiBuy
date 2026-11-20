import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OQuantityInput from '~/components/ui/OQuantityInput.vue'

const lastEmitted = (wrapper: Awaited<ReturnType<typeof mountSuspended>>) =>
  wrapper.emitted('update:modelValue')?.at(-1)

describe('OQuantityInput', () => {
  it('shows the explicit unit and reads value plus unit out to assistive tech', async () => {
    const wrapper = await mountSuspended(OQuantityInput, {
      props: { modelValue: 20, unit: 'l', label: 'Нужно купить' },
    })
    const input = wrapper.get('input[role="spinbutton"]')
    expect(wrapper.text()).toContain('л')
    expect(input.attributes('aria-valuetext')).toBe('20 л')
    expect(wrapper.get('label').attributes('for')).toBe(input.attributes('id'))
  })

  it('keeps an empty field as null instead of coercing it to 0', async () => {
    const wrapper = await mountSuspended(OQuantityInput, { props: { modelValue: 20, unit: 'kg' } })
    const input = wrapper.get('input')

    ;(input.element as HTMLInputElement).value = ''
    await input.trigger('blur')

    expect(lastEmitted(wrapper)).toEqual([null])
    expect(wrapper.emitted('update:modelValue')?.flat()).not.toContain(0)
    expect(wrapper.get('input').attributes('aria-valuetext')).toBeUndefined()
  })

  it('renders null as an empty field without emitting anything', async () => {
    const wrapper = await mountSuspended(OQuantityInput, { props: { modelValue: null, unit: 'pcs' } })
    expect(wrapper.get('input').element.value).toBe('')
    expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  })

  it('clamps typed values to min and max', async () => {
    const wrapper = await mountSuspended(OQuantityInput, {
      props: { modelValue: 5, unit: 'l', min: 1, max: 10 },
    })
    const input = wrapper.get('input')

    ;(input.element as HTMLInputElement).value = '15'
    await input.trigger('blur')
    expect(lastEmitted(wrapper)).toEqual([10])

    ;(input.element as HTMLInputElement).value = '0'
    await input.trigger('blur')
    expect(lastEmitted(wrapper)).toEqual([1])
  })

  it('disables the step buttons at the limits and labels them', async () => {
    const atMax = await mountSuspended(OQuantityInput, { props: { modelValue: 10, unit: 'l', min: 0, max: 10 } })
    const [decrease, increase] = atMax.findAll('button')
    expect(decrease!.attributes('aria-label')).toBe('Уменьшить')
    expect(increase!.attributes('aria-label')).toBe('Увеличить')
    expect(increase!.attributes('disabled')).toBeDefined()
    expect(decrease!.attributes('disabled')).toBeUndefined()

    const atMin = await mountSuspended(OQuantityInput, { props: { modelValue: 0, unit: 'l', min: 0, max: 10 } })
    expect(atMin.findAll('button')[0]!.attributes('disabled')).toBeDefined()
  })

  it('steps with the arrow keys and never below min', async () => {
    const wrapper = await mountSuspended(OQuantityInput, {
      props: { modelValue: 1, unit: 'l', min: 0, step: 0.5, maxFractionDigits: 1 },
    })
    const input = wrapper.get('input')

    await input.trigger('keydown', { key: 'ArrowUp' })
    expect(lastEmitted(wrapper)).toEqual([1.5])
    await wrapper.setProps({ modelValue: 0.5 })
    await input.trigger('keydown', { key: 'ArrowDown' })
    expect(lastEmitted(wrapper)).toEqual([0])
    await wrapper.setProps({ modelValue: 0 })
    const emittedBefore = wrapper.emitted('update:modelValue')?.length
    await input.trigger('keydown', { key: 'ArrowDown' })
    expect(wrapper.emitted('update:modelValue')?.length).toBe(emittedBefore)
  })

  it('marks the field invalid and wires the error', async () => {
    const wrapper = await mountSuspended(OQuantityInput, {
      props: { modelValue: null, unit: 'l', label: 'Количество', error: 'Укажите количество больше нуля' },
    })
    const input = wrapper.get('input')
    expect(input.attributes('aria-invalid')).toBe('true')
    expect(wrapper.get(`#${input.attributes('aria-describedby')}`).text()).toBe('Укажите количество больше нуля')
  })
})

describe('OQuantityInput layout', () => {
  it('centres value and unit as one group between two equal step buttons', async () => {
    const wrapper = await mountSuspended(OQuantityInput, { props: { modelValue: 20, unit: 'pcs' } })
    const input = wrapper.get('input')
    expect(input.classes()).toContain('text-center')
    expect(input.classes()).not.toContain('text-right')
    expect(input.classes()).toContain('tabular-nums')
    expect(input.attributes('style')).toContain('ch')

    const buttons = wrapper.findAll('button')
    expect(buttons).toHaveLength(2)
    expect(buttons[0]!.classes()).toEqual(buttons[1]!.classes())
    expect(buttons[0]!.classes()).toContain('size-8.5')
    expect(input.element.parentElement?.classList.contains('justify-center')).toBe(true)
  })

  it('keeps the step buttons accessible and disabled at the bounds', async () => {
    const wrapper = await mountSuspended(OQuantityInput, { props: { modelValue: 1, unit: 'kg', min: 1, max: 1 } })
    const [decrease, increase] = wrapper.findAll('button')
    expect(decrease!.attributes('aria-label')).toBeTruthy()
    expect(increase!.attributes('aria-label')).toBeTruthy()
    expect(decrease!.attributes('disabled')).toBeDefined()
    expect(increase!.attributes('disabled')).toBeDefined()
  })
})
