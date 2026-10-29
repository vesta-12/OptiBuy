<script setup lang="ts">
import { fieldSurface, joinIds, splitFieldAttrs } from '~/utils/forms'

/**
 * Multi-line text field (UI kit `.field textarea`, 12px radius). `v-model` is a string.
 * `maxlength` is enforced natively; `counter` adds a «n из max» line below the field.
 * Extra attrs (name, autocomplete…) go to the native <textarea>, `class`/`style` to the outer element.
 */
defineOptions({ inheritAttrs: false })

const props = withDefaults(defineProps<{
  modelValue?: string | null
  rows?: number
  maxlength?: number
  counter?: boolean
  placeholder?: string
  disabled?: boolean
  readonly?: boolean
  invalid?: boolean
  required?: boolean
  id?: string
  describedBy?: string
  label?: string
  hint?: string
  error?: string
}>(), {
  modelValue: '',
  rows: 4,
  maxlength: undefined,
  placeholder: undefined,
  id: undefined,
  describedBy: undefined,
  label: undefined,
  hint: undefined,
  error: undefined,
})

const emit = defineEmits<{
  'update:modelValue': [value: string]
  'blur': [event: FocusEvent]
  'focus': [event: FocusEvent]
}>()

const length = computed(() => props.modelValue?.length ?? 0)
const surface = (invalid: boolean) => fieldSurface({ shape: 'box', invalid: invalid || props.invalid, disabled: props.disabled })
</script>

<template>
  <OFieldShell
    v-bind="splitFieldAttrs($attrs).root"
    :id="props.id"
    v-slot="shell"
    :label="props.label"
    :hint="props.hint"
    :error="props.error"
    :required="props.required"
  >
    <div :class="surface(shell.invalid)">
      <textarea
        v-bind="splitFieldAttrs($attrs).control"
        :id="shell.id"
        :value="props.modelValue ?? ''"
        :rows="props.rows"
        :maxlength="props.maxlength"
        :placeholder="props.placeholder"
        :disabled="props.disabled"
        :readonly="props.readonly"
        :required="props.required"
        :aria-invalid="shell.invalid || props.invalid ? 'true' : undefined"
        :aria-describedby="joinIds(shell.describedBy, props.describedBy)"
        class="min-h-16 min-w-0 flex-1 resize-y bg-transparent text-sm leading-relaxed text-ink outline-hidden placeholder:text-muted disabled:cursor-not-allowed"
        @input="emit('update:modelValue', ($event.target as HTMLTextAreaElement).value)"
        @blur="emit('blur', $event)"
        @focus="emit('focus', $event)"
      />
    </div>
    <p
      v-if="props.counter && props.maxlength"
      class="mt-1.5 text-end text-xs text-muted tabular-nums"
    >
      {{ $t('forms.counter', { count: length, max: props.maxlength }) }}
    </p>
  </OFieldShell>
</template>
