<script setup lang="ts">
import { useId } from 'vue'
import { joinIds } from '~/utils/forms'

/**
 * Shared field chrome: label (or fieldset legend), hint, error and the ARIA wiring between them.
 * The default slot receives `{ id, describedBy, invalid, labelId }` for the control to apply
 * (`id`, `aria-describedby`, `aria-invalid`).
 *
 * Without `label`, `hint` and `error` the shell is an inert wrapper (just the control), so a control
 * can sit inside another shell (e.g. <OFormField>) without doubling the chrome. Pass `error=""`
 * to reserve the live region before the first error appears.
 *
 * The error text lives in an `aria-live="polite"` region instead of `role="alert"`, so validation
 * messages are announced without interrupting the user while typing.
 */
const props = withDefaults(defineProps<{
  label?: string
  hint?: string
  error?: string
  required?: boolean
  /** Control id; generated with `useId()` when omitted. */
  id?: string
  /** Renders `<fieldset>` + `<legend>` (radio groups) instead of `<label for>`. */
  fieldset?: boolean
}>(), {
  label: undefined,
  hint: undefined,
  error: undefined,
  id: undefined,
})

defineSlots<{
  default(props: { id: string, describedBy: string | undefined, invalid: boolean, labelId: string }): unknown
}>()

const generatedId = useId()
const controlId = computed(() => props.id ?? generatedId)
const labelId = computed(() => `${controlId.value}-label`)
const hintId = computed(() => `${controlId.value}-hint`)
const errorId = computed(() => `${controlId.value}-error`)

const invalid = computed(() => Boolean(props.error))
const describedBy = computed(() => joinIds(props.hint && hintId.value, props.error && errorId.value))
const hasLiveRegion = computed(() => Boolean(props.label || props.hint || props.error !== undefined))
</script>

<template>
  <component
    :is="props.fieldset ? 'fieldset' : 'div'"
    :class="props.fieldset ? 'm-0 min-w-0 border-0 p-0' : undefined"
  >
    <component
      :is="props.fieldset ? 'legend' : 'label'"
      v-if="props.label"
      :id="labelId"
      :for="props.fieldset ? undefined : controlId"
      class="mb-1.5 block p-0 text-xs font-semibold text-ink"
    >
      {{ props.label }}
      <template v-if="props.required">
        <span
          aria-hidden="true"
          class="text-error"
        > *</span>
        <span class="sr-only"> ({{ $t('common.required') }})</span>
      </template>
    </component>
    <slot
      :id="controlId"
      :described-by="describedBy"
      :invalid="invalid"
      :label-id="labelId"
    />
    <p
      v-if="props.hint"
      :id="hintId"
      class="mt-1.5 text-xs text-muted"
    >
      {{ props.hint }}
    </p>
    <div
      v-if="hasLiveRegion"
      :id="errorId"
      aria-live="polite"
    >
      <p
        v-if="props.error"
        class="mt-1.5 text-xs text-error"
      >
        {{ props.error }}
      </p>
    </div>
  </component>
</template>
