import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises, type VueWrapper } from '@vue/test-utils'
import { useForm } from '@tanstack/vue-form'
import { defineComponent, h } from 'vue'
import { z } from 'zod'
import OButton from '~/components/ui/OButton.vue'
import OForm from '~/components/form/OForm.vue'
import OFormInput from '~/components/form/OFormInput.vue'

let mounted: VueWrapper | undefined
afterEach(() => {
  mounted?.unmount()
  mounted = undefined
})

const deferred = () => {
  let release!: () => void
  const promise = new Promise<void>((resolve) => {
    release = resolve
  })
  return { promise, release }
}

describe('OButton async click', () => {
  it('shows the loading state until the returned Promise settles, then goes idle', async () => {
    const { promise, release } = deferred()
    const onClick = vi.fn(() => promise)
    mounted = await mountSuspended(OButton, { props: { onClick }, slots: { default: () => 'Сохранить' } })

    expect(mounted.get('button').attributes('aria-busy')).toBeUndefined()
    await mounted.get('button').trigger('click')
    expect(mounted.get('button').attributes('aria-busy')).toBe('true')
    expect(mounted.get('button').attributes('disabled')).toBeDefined()

    // Double click while busy is ignored (the button is disabled).
    await mounted.get('button').trigger('click')
    expect(onClick).toHaveBeenCalledTimes(1)

    release()
    await flushPromises()
    expect(mounted.get('button').attributes('aria-busy')).toBeUndefined()
    expect(mounted.get('button').attributes('disabled')).toBeUndefined()
  })

  it('goes idle even when the handler rejects, and ignores sync handlers', async () => {
    const failing = vi.fn(() => Promise.reject(new Error('boom')))
    mounted = await mountSuspended(OButton, { props: { onClick: failing } })
    await mounted.get('button').trigger('click')
    await flushPromises()
    expect(mounted.get('button').attributes('aria-busy')).toBeUndefined()
    mounted.unmount()

    const sync = vi.fn()
    mounted = await mountSuspended(OButton, { props: { onClick: sync } })
    await mounted.get('button').trigger('click')
    expect(sync).toHaveBeenCalledTimes(1)
    expect(mounted.get('button').attributes('aria-busy')).toBeUndefined()
  })

  it('keeps the explicit loading prop working', async () => {
    mounted = await mountSuspended(OButton, { props: { loading: true } })
    expect(mounted.get('button').attributes('aria-busy')).toBe('true')
  })
})

const schema = z.object({
  name: z.string().min(1, 'Введите имя'),
  email: z.email('Укажите почту'),
})

const mountSheetLikeForm = async (onSubmit: () => unknown) => {
  const Harness = defineComponent({
    setup() {
      const form = useForm({
        defaultValues: { name: '', email: '' },
        validators: { onBlur: schema, onSubmit: schema },
        onSubmit,
      })
      return () => h('div', [
        h(OForm, { form, id: 'sheet-form' }, () => [
          h(OFormInput, { name: 'name', label: 'Имя', required: true }),
          h(OFormInput, { name: 'email', label: 'Почта', type: 'email', required: true }),
        ]),
        // Outside the <form>, like a side-sheet footer: linked only by the `form` attribute.
        h(OButton, { type: 'submit', form: 'sheet-form' }, () => 'Сохранить'),
      ])
    },
  })
  mounted = await mountSuspended(Harness, { attachTo: document.body })
  return mounted
}

describe('submit feedback', () => {
  beforeEach(() => {
    useToast().toasts.value = []
  })

  it('shows loading on a submit button linked by form id while the form submits', async () => {
    const { promise, release } = deferred()
    const wrapper = await mountSheetLikeForm(() => promise)
    await wrapper.get('input[type="text"]').setValue('Анна')
    await wrapper.get('input[type="email"]').setValue('anna@example.kz')

    const button = () => wrapper.get('button[type="submit"]')
    expect(button().attributes('aria-busy')).toBeUndefined()

    await wrapper.get('form').trigger('submit')
    await vi.waitFor(() => expect(button().attributes('aria-busy')).toBe('true'))
    expect(button().attributes('disabled')).toBeDefined()

    release()
    await flushPromises()
    expect(button().attributes('aria-busy')).toBeUndefined()
  })

  it('on an invalid submit focuses the first invalid field and shows a toast', async () => {
    const onSubmit = vi.fn()
    const wrapper = await mountSheetLikeForm(onSubmit)
    const scrollIntoView = vi.fn()
    Element.prototype.scrollIntoView = scrollIntoView

    await wrapper.get('form').trigger('submit')
    await flushPromises()

    expect(onSubmit).not.toHaveBeenCalled()
    const nameInput = wrapper.get<HTMLInputElement>('input[type="text"]').element
    expect(nameInput.getAttribute('aria-invalid')).toBe('true')
    expect(document.activeElement).toBe(nameInput)
    expect(scrollIntoView).toHaveBeenCalledTimes(1)
    expect(useToast().toasts.value.map(item => item.title)).toEqual(['Проверьте отмеченные поля'])
  })

  it('marks required fields with an asterisk from one component', async () => {
    const wrapper = await mountSheetLikeForm(() => {})
    const marks = wrapper.findAll('label span[aria-hidden="true"]').map(node => node.text())
    expect(marks).toEqual(['*', '*'])
  })
})
