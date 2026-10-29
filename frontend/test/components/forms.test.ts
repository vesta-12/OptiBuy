import { afterEach, describe, expect, it, vi } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { useForm } from '@tanstack/vue-form'
import { defineComponent, h, nextTick, provide } from 'vue'
import { z } from 'zod'
import OForm from '~/components/form/OForm.vue'
import OFormInput from '~/components/form/OFormInput.vue'
import OFormSubmit from '~/components/form/OFormSubmit.vue'
import OFormSwitch from '~/components/form/OFormSwitch.vue'
import OFormCheckbox from '~/components/form/OFormCheckbox.vue'
import OFormRadioGroup from '~/components/form/OFormRadioGroup.vue'
import OFormQuantity from '~/components/form/OFormQuantity.vue'
import OFormTextarea from '~/components/form/OFormTextarea.vue'
import OFormSelect from '~/components/form/OFormSelect.vue'
import { FORM_RENDER_PROBE, applyServerErrors } from '~/utils/forms'

const schema = z.object({
  name: z.string().min(1, 'Введите имя'),
  email: z.email('Укажите почту'),
})
type Values = z.input<typeof schema>

let mounted: VueWrapper | undefined
afterEach(() => {
  mounted?.unmount()
  mounted = undefined
})

/** Two <OFormInput>s in an <OForm>, with a render probe that counts re-renders per field. */
const mountForm = async (onSubmit: (value: Values) => unknown) => {
  const renders: Record<string, number> = {}
  let formApi!: ReturnType<typeof useForm>

  const Harness = defineComponent({
    setup() {
      const form = useForm({
        defaultValues: { name: '', email: '' } as Values,
        validators: { onBlur: schema, onSubmit: schema },
        onSubmit: ({ value }) => onSubmit(value),
      })
      formApi = form as unknown as ReturnType<typeof useForm>
      provide(FORM_RENDER_PROBE, (fieldName) => {
        renders[fieldName] = (renders[fieldName] ?? 0) + 1
      })
      return () => h(OForm, { form }, () => [
        h(OFormInput, { name: 'name', label: 'Имя', required: true }),
        h(OFormInput, { name: 'email', label: 'Почта', type: 'email' }),
        h(OFormSubmit, null, () => 'Отправить'),
      ])
    },
  })

  mounted = await mountSuspended(Harness, { attachTo: document.body })
  const input = (name: string) => mounted!.get<HTMLInputElement>(`input[type="${name === 'email' ? 'email' : 'text'}"]`)
  const errorTexts = () => mounted!.findAll('[aria-live="polite"] p').map(node => node.text())
  return { wrapper: mounted, form: formApi, renders, input, errorTexts }
}

const submit = async (wrapper: VueWrapper) => {
  await wrapper.get('form').trigger('submit')
  await flushPromises()
}

describe('OForm + OFormInput (TanStack Form + Zod)', () => {
  it('shows errors and does not call onSubmit when the data is invalid', async () => {
    const onSubmit = vi.fn()
    const { wrapper, input, errorTexts } = await mountForm(onSubmit)

    // Nothing is shown before the first blur or submit attempt.
    expect(errorTexts()).toEqual([])

    await submit(wrapper)

    expect(onSubmit).not.toHaveBeenCalled()
    expect(errorTexts()).toEqual(['Введите имя', 'Укажите почту'])
    expect(input('name').attributes('aria-invalid')).toBe('true')
    expect(input('email').attributes('aria-invalid')).toBe('true')
    const describedBy = input('name').attributes('aria-describedby')!
    expect(wrapper.get(`#${describedBy}`).text()).toBe('Введите имя')
  })

  it('calls onSubmit with the typed values when the data is valid', async () => {
    const onSubmit = vi.fn()
    const { wrapper, input, errorTexts } = await mountForm(onSubmit)

    await input('name').setValue('Анна')
    await input('email').setValue('anna@example.kz')
    await submit(wrapper)

    expect(errorTexts()).toEqual([])
    expect(onSubmit).toHaveBeenCalledTimes(1)
    expect(onSubmit).toHaveBeenCalledWith({ name: 'Анна', email: 'anna@example.kz' })
  })

  it('shows an error after blur, not while the user is still typing', async () => {
    const { wrapper, input, errorTexts } = await mountForm(vi.fn())

    await input('email').setValue('anna')
    await flushPromises()
    expect(errorTexts()).toEqual([])

    await input('email').trigger('blur')
    await flushPromises()
    expect(errorTexts()).toEqual(['Укажите почту'])
    expect(wrapper.get('input[type="text"]').attributes('aria-invalid')).toBeUndefined()
  })

  it('does not re-render field B when typing into field A', async () => {
    const { input, renders } = await mountForm(vi.fn())
    await flushPromises()
    const before = { ...renders }

    for (const text of ['А', 'Ан', 'Анн', 'Анна']) {
      await input('name').setValue(text)
    }
    await flushPromises()

    expect(input('name').element.value).toBe('Анна')
    expect((renders.name ?? 0) - (before.name ?? 0)).toBeGreaterThanOrEqual(4)
    expect(renders.email ?? 0).toBe(before.email ?? 0)
  })

  it('shows a server error on its field and drops it once the field is edited', async () => {
    const onSubmit = vi.fn()
    const { wrapper, form, input, errorTexts } = await mountForm(onSubmit)
    await input('name').setValue('Анна')
    await input('email').setValue('anna@example.kz')

    applyServerErrors(form, {
      status: 400,
      code: 'VALIDATION_FAILED',
      errors: [{ field: 'name', message: 'Имя уже занято (ответ сервера)' }],
    })
    await nextTick()

    expect(errorTexts()).toEqual(['Имя уже занято (ответ сервера)'])
    expect(input('name').attributes('aria-invalid')).toBe('true')
    expect(input('email').attributes('aria-invalid')).toBeUndefined()

    await input('name').setValue('Анна К')
    await flushPromises()
    expect(errorTexts()).toEqual([])
    expect(input('name').attributes('aria-invalid')).toBeUndefined()

    await submit(wrapper)
    expect(onSubmit).toHaveBeenCalledWith({ name: 'Анна К', email: 'anna@example.kz' })
  })

  it('renders the submit button in the loading state while submitting', async () => {
    let release!: () => void
    const pending = new Promise<void>((resolve) => {
      release = resolve
    })
    const { wrapper, input } = await mountForm(() => pending)
    await input('name').setValue('Анна')
    await input('email').setValue('anna@example.kz')

    const button = wrapper.get('button[type="submit"]')
    expect(button.attributes('aria-busy')).toBeUndefined()

    await wrapper.get('form').trigger('submit')
    await vi.waitFor(() => expect(wrapper.get('button[type="submit"]').attributes('aria-busy')).toBe('true'))
    expect(wrapper.get('button[type="submit"]').attributes('disabled')).toBeDefined()

    release()
    await flushPromises()
    expect(wrapper.get('button[type="submit"]').attributes('aria-busy')).toBeUndefined()
  })
})

describe('OForm* control wrappers', () => {
  const settingsSchema = z.object({
    comment: z.string().max(10, 'Слишком длинно'),
    allowAnalogs: z.boolean(),
    allowOverbuy: z.boolean(),
    brandLock: z.union([z.boolean(), z.literal('indeterminate')]),
    strategy: z.string().nullable(),
    quantity: z.number().nullable().refine(value => value !== null && value > 0, 'Укажите количество'),
    unit: z.string().nullable(),
  })
  type Settings = z.input<typeof settingsSchema>

  const mountSettings = async () => {
    let formApi!: { state: { values: Settings } }
    const Harness = defineComponent({
      setup() {
        const form = useForm({
          defaultValues: {
            comment: '',
            allowAnalogs: false,
            allowOverbuy: false,
            brandLock: false,
            strategy: null,
            quantity: null,
            unit: null,
          } as Settings,
          validators: { onSubmit: settingsSchema },
        })
        formApi = form as unknown as typeof formApi
        return () => h(OForm, { form }, () => [
          h(OFormTextarea, { name: 'comment', label: 'Комментарий', maxlength: 10, counter: true }),
          h(OFormSwitch, { name: 'allowAnalogs', label: 'Разрешить аналоги', description: 'Согласие явное' }),
          h(OFormSwitch, { name: 'allowOverbuy', label: 'Разрешить перепокупку' }),
          h(OFormCheckbox, { name: 'brandLock', label: 'Зафиксировать бренд' }),
          h(OFormRadioGroup, {
            name: 'strategy',
            label: 'Стратегия',
            options: [
              { value: 'cost', label: 'Ниже стоимость' },
              { value: 'few', label: 'Меньше поставщиков' },
            ],
          }),
          h(OFormQuantity, { name: 'quantity', label: 'Количество', unit: 'l', required: true }),
          h(OFormSelect, { name: 'unit', label: 'Единица', placeholder: 'Выберите единицу', options: [{ value: 'l', label: 'л' }] }),
        ])
      },
    })
    mounted = await mountSuspended(Harness, { attachTo: document.body })
    return { wrapper: mounted, values: () => formApi.state.values }
  }

  it('keeps consent switches OFF and writes real booleans back to the form', async () => {
    const { wrapper, values } = await mountSettings()
    const [analogs, overbuy] = wrapper.findAll('[role="switch"]')
    expect(analogs!.attributes('aria-checked')).toBe('false')
    expect(overbuy!.attributes('aria-checked')).toBe('false')
    expect(values()).toMatchObject({ allowAnalogs: false, allowOverbuy: false })

    await analogs!.trigger('click')
    expect(values()).toMatchObject({ allowAnalogs: true, allowOverbuy: false })
    expect(analogs!.attributes('aria-checked')).toBe('true')
  })

  it('writes checkbox, radio and textarea values and shows the counter', async () => {
    const { wrapper, values } = await mountSettings()

    await wrapper.get('[role="checkbox"]').trigger('click')
    expect(values().brandLock).toBe(true)

    expect(wrapper.get('fieldset legend').text()).toContain('Стратегия')
    const radios = wrapper.findAll('[role="radio"]')
    await radios[1]!.trigger('click')
    expect(values().strategy).toBe('few')
    expect(wrapper.get('[role="radiogroup"]').attributes('aria-labelledby')).toBe(wrapper.get('legend').attributes('id'))

    await wrapper.get('textarea').setValue('привет')
    expect(values().comment).toBe('привет')
    expect(wrapper.text()).toContain('6 из 10')
  })

  it('keeps an empty quantity as null, and shows the select placeholder', async () => {
    const { wrapper, values } = await mountSettings()
    expect(values().quantity).toBeNull()
    expect(values().unit).toBeNull()
    expect(wrapper.get('[role="combobox"]').text()).toContain('Выберите единицу')

    const input = wrapper.get('input[role="spinbutton"]')
    ;(input.element as HTMLInputElement).value = '12'
    await input.trigger('blur')
    expect(values().quantity).toBe(12)

    ;(input.element as HTMLInputElement).value = ''
    await input.trigger('blur')
    expect(values().quantity).toBeNull()
  })
})
