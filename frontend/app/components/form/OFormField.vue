<script setup lang="ts">
import { useField, useSelector } from '@tanstack/vue-form'
import { FORM_RENDER_PROBE, clearServerError, firstErrorMessage, injectForm } from '~/utils/forms'

/**
 * Generic binding of one form field to a UI control. Subscribes (via `useField`) only to its own
 * field state, so typing here re-renders this field's shell and control and nothing else in the form.
 * The error is shown after the field was touched/blurred or after the first submit attempt;
 * a server error (applyServerErrors) is shown immediately and cleared when the field is edited. The control goes into the default
 * slot and gets everything it needs to be wired: value, handlers and ARIA ids.
 */
const props = defineProps<{
  name: string
  label?: string
  hint?: string
  required?: boolean
  /** Renders the shell as <fieldset>/<legend> (radio groups). */
  fieldset?: boolean
}>()

defineSlots<{
  default(props: {
    value: unknown
    setValue: (value: unknown) => void
    onBlur: () => void
    id: string
    describedBy: string | undefined
    invalid: boolean
    labelId: string
    error: string | undefined
  }): unknown
}>()

const form = injectForm()
const field = useField({ form, name: props.name })
const submitAttempted = useSelector(form.store, state => state.submissionAttempts > 0)

const error = computed<string | undefined>(() => {
  const { errorMap, errors, isTouched, isBlurred } = field.state.meta
  const serverError = firstErrorMessage([errorMap.onServer])
  if (serverError) {
    return serverError
  }
  return isTouched || isBlurred || submitAttempted.value ? firstErrorMessage(errors) : undefined
})

const setValue = (value: unknown) => {
  clearServerError(form, props.name)
  field.api.handleChange(value)
  // A blur error is not cleared by typing: it would stay on screen while the value is already valid and then
  // vanish on the next blur, shifting the layout under the pointer (the click on the next control is lost).
  // So a field that already shows an error is re-validated as it is edited.
  if (field.state.meta.errorMap.onBlur) {
    void field.api.validate('blur')
  }
}
const onBlur = () => field.api.handleBlur()

// The slot content (and so the value read) renders inside <OFieldShell>, so its update is the
// field's re-render. Dev/test instrumentation only; without a provider this is a no-op.
const probe = inject(FORM_RENDER_PROBE, null)
const reportRender = () => probe?.(props.name)
</script>

<template>
  <OFieldShell
    v-slot="shell"
    :label="props.label"
    :hint="props.hint"
    :required="props.required"
    :error="error ?? ''"
    :fieldset="props.fieldset"
    @vue:updated="reportRender"
  >
    <slot
      :id="shell.id"
      :value="field.state.value"
      :set-value="setValue"
      :on-blur="onBlur"
      :described-by="shell.describedBy"
      :invalid="shell.invalid"
      :label-id="shell.labelId"
      :error="error"
    />
  </OFieldShell>
</template>
