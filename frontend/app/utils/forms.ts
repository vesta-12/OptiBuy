/**
 * Form wiring on top of TanStack Form (Vue) + Zod 4 (Standard Schema).
 *
 * Why TanStack Form: every field subscribes only to its own slice of the store, so typing
 * in one input re-renders that field component only — not the whole form.
 *
 * Usage:
 *   const form = useForm({ defaultValues, validators: { onBlur: schema, onSubmit: schema }, onSubmit })
 *   <OForm :form="form"> <OFormInput name="email" label="Почта" /> <OFormSubmit>Войти</OFormSubmit> </OForm>
 */
import type { AnyFormApi } from '@tanstack/vue-form'
import { shallowReactive, type InjectionKey, type Ref } from 'vue'
import type { IconName } from './icons'
import type { Problem } from './problem'
import { tv } from './variants'

export type SelectOption = {
  value: string
  label: string
  disabled?: boolean
}

export type RadioOption = {
  value: string
  label: string
  description?: string
  disabled?: boolean
}

export type SearchItem = {
  value: string
  label: string
  description?: string
  icon?: IconName
}

export const FORM_CONTEXT: InjectionKey<AnyFormApi> = Symbol('optibuy-form')

/**
 * Optional instrumentation: when a parent provides this callback, every <OFormField> calls it
 * after each re-render of its own shell+control (vnode `updated` hook). Used by the dev showcase and tests to prove
 * that typing in one field does not re-render the others. No provider → no-op.
 */
export const FORM_RENDER_PROBE: InjectionKey<(fieldName: string) => void> = Symbol('optibuy-form-render-probe')

/**
 * Submit state shared with buttons. Inside an <OForm> a submit <OButton> injects `FORM_SUBMITTING`.
 * A submit button OUTSIDE the <form> element (side-sheet footer) is linked with the native
 * `form="<id>"` attribute; for it, <OForm> publishes its submitting flag in a registry keyed by the
 * form element id. The registry is filled in `onMounted` only, so it is client-only and never shared
 * between SSR requests.
 */
export const FORM_SUBMITTING: InjectionKey<Readonly<Ref<boolean>>> = Symbol('optibuy-form-submitting')

const submittingByFormId = shallowReactive(new Map<string, Readonly<Ref<boolean>>>())

export const registerFormSubmitting = (id: string, submitting: Readonly<Ref<boolean>>): void => {
  submittingByFormId.set(id, submitting)
}

export const unregisterFormSubmitting = (id: string, submitting: Readonly<Ref<boolean>>): void => {
  if (submittingByFormId.get(id) === submitting) {
    submittingByFormId.delete(id)
  }
}

/** Whether the form with this element id is submitting right now (false when unknown). */
export const isFormSubmitting = (id: string | undefined): boolean =>
  id ? (submittingByFormId.get(id)?.value ?? false) : false

export const provideForm = (form: AnyFormApi) => provide(FORM_CONTEXT, form)

export const injectForm = (): AnyFormApi => {
  const form = inject(FORM_CONTEXT, null)
  if (!form) {
    throw new Error('Form field components must be rendered inside <OForm :form="…">')
  }
  return form
}

/** First human-readable message from TanStack field errors (strings or Standard Schema issues). */
export const firstErrorMessage = (errors: readonly unknown[]): string | undefined => {
  for (const error of errors) {
    if (typeof error === 'string' && error) {
      return error
    }
    if (error && typeof error === 'object' && 'message' in error && typeof error.message === 'string') {
      return error.message
    }
  }
  return undefined
}

/** Puts backend validation errors (problem+json `errors[]`) onto the matching fields. */
export const applyServerErrors = (form: AnyFormApi, problem: Problem): void => {
  for (const { field, message } of problem.errors ?? []) {
    form.setFieldMeta(field, meta => ({
      ...meta,
      errorMap: { ...meta.errorMap, onServer: message },
    }))
  }
}

/**
 * Drops a server error from a field once the user edits it. TanStack resets `errorMap.onServer`
 * only through field-level validators; with form-level (schema) validators it would stay forever.
 */
export const clearServerError = (form: AnyFormApi, field: string): void => {
  if (form.getFieldMeta(field)?.errorMap?.onServer === undefined) {
    return
  }
  form.setFieldMeta(field, meta => ({
    ...meta,
    errorMap: { ...meta.errorMap, onServer: undefined },
  }))
}

/** Space-separated ids for `aria-describedby`; `undefined` when there is nothing to reference. */
export const joinIds = (...ids: (string | false | null | undefined)[]): string | undefined =>
  ids.filter(Boolean).join(' ') || undefined

/**
 * Splits fallthrough attrs of a field control: `class`/`style` belong to the outermost element,
 * everything else (name, autocomplete, maxlength, data-*) to the native control.
 */
export const splitFieldAttrs = (attrs: Record<string, unknown>) => {
  const { class: className, style, ...control } = attrs
  return { root: { class: className, style }, control }
}

/**
 * Visual shell shared by every text-like control (input, select trigger, quantity, search).
 * Focus ring lives on the shell (`focus-within`), the inner native control hides its own outline.
 */
export const fieldSurface = tv({
  base: [
    'flex w-full items-center gap-2 border text-sm text-ink',
    'transition-[border-color,background-color] duration-short',
    'focus-within:outline-2 focus-within:outline-offset-2 focus-within:outline-focus',
  ],
  variants: {
    shape: {
      capsule: 'min-h-11 rounded-control px-4',
      box: 'items-start rounded-field px-4 py-3',
    },
    invalid: {
      true: 'border-error bg-error-bg',
      false: 'border-line-strong bg-surface',
    },
    disabled: {
      true: 'cursor-not-allowed opacity-50',
      false: '',
    },
  },
  compoundVariants: [
    { invalid: false, disabled: false, class: 'hover:border-action' },
  ],
  defaultVariants: { shape: 'capsule', invalid: false, disabled: false },
})
