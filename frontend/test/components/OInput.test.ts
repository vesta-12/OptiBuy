import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OInput from '~/components/ui/OInput.vue'

describe('OInput', () => {
  it('links the label to the input and renders the unit as a suffix', async () => {
    const wrapper = await mountSuspended(OInput, { props: { label: 'Объём', suffix: 'л', modelValue: '20' } })
    const input = wrapper.get('input')
    const label = wrapper.get('label')
    expect(label.attributes('for')).toBe(input.attributes('id'))
    expect(label.text()).toContain('Объём')
    expect(wrapper.text()).toContain('л')
    expect(input.element.value).toBe('20')
  })

  it('points aria-describedby at the hint', async () => {
    const wrapper = await mountSuspended(OInput, { props: { label: 'Название', hint: 'Увидят поставщики' } })
    const input = wrapper.get('input')
    const hint = wrapper.get(`#${input.attributes('aria-describedby')}`)
    expect(hint.text()).toBe('Увидят поставщики')
    expect(input.attributes('aria-invalid')).toBeUndefined()
  })

  it('marks the input invalid and announces the error through a polite live region', async () => {
    const wrapper = await mountSuspended(OInput, {
      props: { label: 'Название', hint: 'Подсказка', error: 'Укажите название', required: true },
    })
    const input = wrapper.get('input')
    expect(input.attributes('aria-invalid')).toBe('true')

    const describedBy = input.attributes('aria-describedby')?.split(' ') ?? []
    expect(describedBy).toHaveLength(2)
    const error = wrapper.get(`#${describedBy[1]}`)
    expect(error.text()).toBe('Укажите название')
    expect(error.attributes('aria-live')).toBe('polite')
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)

    // Required is a visual mark plus screen-reader text, and the native attribute.
    expect(wrapper.get('label').find('[aria-hidden="true"]').text()).toBe('*')
    expect(wrapper.get('label .sr-only').text()).toContain('Обязательное поле')
    expect(input.attributes('required')).toBeDefined()
  })

  it('merges an external describedBy and the invalid flag without rendering chrome', async () => {
    const wrapper = await mountSuspended(OInput, { props: { id: 'outer', describedBy: 'outer-error', invalid: true } })
    const input = wrapper.get('input')
    expect(input.attributes('id')).toBe('outer')
    expect(input.attributes('aria-describedby')).toBe('outer-error')
    expect(input.attributes('aria-invalid')).toBe('true')
    expect(wrapper.find('label').exists()).toBe(false)
    expect(wrapper.find('[aria-live]').exists()).toBe(false)
  })

  it('clears the value through a labelled button', async () => {
    const wrapper = await mountSuspended(OInput, { props: { modelValue: 'молоко', clearable: true } })
    const clear = wrapper.get('button')
    expect(clear.attributes('aria-label')).toBe('Очистить')
    expect(clear.attributes('type')).toBe('button')

    await clear.trigger('click')
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([''])
    expect(wrapper.emitted('clear')).toHaveLength(1)
    expect(wrapper.find('button').exists()).toBe(false)
  })

  it('shows the clear button only for a non-empty, editable value', async () => {
    const empty = await mountSuspended(OInput, { props: { modelValue: '', clearable: true } })
    expect(empty.find('button').exists()).toBe(false)
    const readonly = await mountSuspended(OInput, { props: { modelValue: 'a', clearable: true, readonly: true } })
    expect(readonly.find('button').exists()).toBe(false)
  })

  it('emits null (not 0) for an empty number input', async () => {
    const wrapper = await mountSuspended(OInput, { props: { type: 'number', modelValue: 5 } })
    const input = wrapper.get('input')
    await input.setValue('12')
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([12])
    await input.setValue('')
    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([null])
  })

  it('passes native attrs to the input and class to the outer element', async () => {
    const wrapper = await mountSuspended(OInput, {
      props: { label: 'Почта' },
      attrs: { name: 'email', autocomplete: 'email', class: 'col-span-2' },
    })
    const input = wrapper.get('input')
    expect(input.attributes('name')).toBe('email')
    expect(input.attributes('autocomplete')).toBe('email')
    expect(wrapper.classes()).toContain('col-span-2')
    expect(input.classes()).not.toContain('col-span-2')
  })
})
