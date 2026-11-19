<script setup lang="ts">
import { useSelector, type AnyFormApi } from '@tanstack/vue-form'
import { FORM_SUBMITTING, registerFormSubmitting, unregisterFormSubmitting } from '~/utils/forms'

/**
 * Form root: puts the TanStack form into `provide` for the `OForm*` fields and wires submit.
 * It deliberately reads no form state, so typing never re-renders it (or its fields) as a whole.
 * Browser validation is off (`novalidate`): rules live in the Zod schema, messages are ours.
 *
 * Submit feedback:
 * - `isSubmitting` is shared with submit buttons: inside the form via provide/inject, and for a button
 *   outside it (`<OButton type="submit" form="<id>">`) through a registry keyed by the `id` of this
 *   `<form>` (pass `id` to <OForm>). Either way the button shows its loading state on its own.
 * - A submit blocked by validation is made visible: the first invalid control is scrolled into view
 *   (also inside a scrollable sheet/dialog), focused, and a toast «Проверьте отмеченные поля» appears.
 *   Scrolling is instant under `prefers-reduced-motion: reduce`.
 */
const props = defineProps<{
  form: AnyFormApi
}>()

const attrs = useAttrs()
const { t } = useI18n()
const { toast } = useToast()

provideForm(props.form)

const isSubmitting = useSelector(props.form.store, state => state.isSubmitting)
provide(FORM_SUBMITTING, isSubmitting)

const root = useTemplateRef<HTMLFormElement>('root')
let registeredId: string | undefined
onMounted(() => {
  if (typeof attrs.id === 'string' && attrs.id) {
    registeredId = attrs.id
    registerFormSubmitting(registeredId, isSubmitting)
  }
})
onBeforeUnmount(() => {
  if (registeredId) {
    unregisterFormSubmitting(registeredId, isSubmitting)
  }
})

const FOCUSABLE = 'input:not([type="hidden"]),textarea,select,button,[tabindex]:not([tabindex="-1"])'

const firstInvalidControl = (): HTMLElement | undefined => {
  const invalid = root.value?.querySelector<HTMLElement>('[aria-invalid="true"]')
  if (!invalid) {
    return undefined
  }
  const focusable = invalid.matches(FOCUSABLE) ? invalid : invalid.querySelector<HTMLElement>(FOCUSABLE)
  return focusable ?? invalid
}

const revealInvalid = async () => {
  toast({ title: t('ui.form.invalidSubmit'), tone: 'warn' })
  // Errors and aria-invalid render after the failed attempt; wait for them before looking.
  await nextTick()
  const control = firstInvalidControl()
  if (!control) {
    return
  }
  const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  control.scrollIntoView({ block: 'center', behavior: reduceMotion ? 'auto' : 'smooth' })
  control.focus({ preventScroll: true })
}

const onSubmit = async () => {
  await props.form.handleSubmit()
  // `isSubmitSuccessful` is true only when `onSubmit` ran to the end, so this is exactly the
  // «blocked by validation» case (a throwing `onSubmit` rejects above and never gets here).
  if (!props.form.state.isSubmitSuccessful) {
    await revealInvalid()
  }
}
</script>

<template>
  <form
    ref="root"
    class="flex flex-col gap-4"
    novalidate
    @submit.prevent.stop="onSubmit"
  >
    <slot />
  </form>
</template>
