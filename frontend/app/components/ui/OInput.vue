<script setup lang="ts">
import type { IconName } from '~/utils/icons'
import { fieldSurface, joinIds, splitFieldAttrs } from '~/utils/forms'
import { cn } from '~/utils/variants'

/**
 * Capsule text field (UI kit `.field input`). `v-model` is a string, or `number | null` for
 * `type="number"` (empty stays `null`, never 0). Extra attrs (name, autocomplete, maxlength, min…)
 * go to the native <input>; `class`/`style` go to the outermost element.
 * Label/hint/error/required render the shared <OFieldShell> chrome; without them the input is bare
 * and relies on `id`/`describedBy`/`invalid` coming from a surrounding <OFormField>.
 */
defineOptions({ inheritAttrs: false })

const props = withDefaults(defineProps<{
  modelValue?: string | number | null
  type?: string
  placeholder?: string
  iconLeft?: IconName
  /** Unit or trailing text inside the field, e.g. «л». */
  suffix?: string
  clearable?: boolean
  disabled?: boolean
  readonly?: boolean
  invalid?: boolean
  required?: boolean
  id?: string
  /** Extra ids for `aria-describedby` (merged with the shell's hint/error ids). */
  describedBy?: string
  label?: string
  hint?: string
  error?: string
}>(), {
  modelValue: null,
  type: 'text',
  placeholder: undefined,
  iconLeft: undefined,
  suffix: undefined,
  id: undefined,
  describedBy: undefined,
  label: undefined,
  hint: undefined,
  error: undefined,
})

const emit = defineEmits<{
  'update:modelValue': [value: string | number | null]
  'blur': [event: FocusEvent]
  'focus': [event: FocusEvent]
  'clear': []
}>()

const isNumber = computed(() => props.type === 'number')
const inputRef = useTemplateRef<HTMLInputElement>('inputRef')

const toText = (value: string | number | null): string => (value === null ? '' : String(value))
const parse = (text: string): string | number | null => {
  if (!isNumber.value) {
    return text
  }
  const parsed = Number(text)
  return text === '' || Number.isNaN(parsed) ? null : parsed
}

// Local text keeps partial input ("1.", "-") intact while the parent only sees parsed values.
const text = ref(toText(props.modelValue))
watch(() => props.modelValue, (value) => {
  if (parse(text.value) !== value) {
    text.value = toText(value)
  }
})

const onInput = (event: Event) => {
  text.value = (event.target as HTMLInputElement).value
  emit('update:modelValue', parse(text.value))
}

const showClear = computed(() => props.clearable && !props.disabled && !props.readonly && text.value !== '')
const clear = () => {
  text.value = ''
  emit('update:modelValue', isNumber.value ? null : '')
  emit('clear')
  inputRef.value?.focus()
}

const surface = (invalid: boolean) => fieldSurface({ invalid: invalid || props.invalid, disabled: props.disabled })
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
    <div
      :class="surface(shell.invalid)"
      @click="inputRef?.focus()"
    >
      <OIcon
        v-if="props.iconLeft"
        :name="props.iconLeft"
        :size="18"
        class="text-muted"
      />
      <input
        v-bind="splitFieldAttrs($attrs).control"
        :id="shell.id"
        ref="inputRef"
        :type="props.type"
        :value="text"
        :placeholder="props.placeholder"
        :disabled="props.disabled"
        :readonly="props.readonly"
        :required="props.required"
        :aria-invalid="shell.invalid || props.invalid ? 'true' : undefined"
        :aria-describedby="joinIds(shell.describedBy, props.describedBy)"
        :class="cn(
          'min-w-0 flex-1 bg-transparent py-2.5 text-sm text-ink outline-hidden placeholder:text-muted [&::-webkit-search-cancel-button]:appearance-none',
          'disabled:cursor-not-allowed',
          isNumber && '[appearance:textfield] [&::-webkit-inner-spin-button]:appearance-none',
        )"
        @input="onInput"
        @blur="emit('blur', $event)"
        @focus="emit('focus', $event)"
      >
      <span
        v-if="props.suffix"
        class="shrink-0 text-sm text-muted"
      >{{ props.suffix }}</span>
      <button
        v-if="showClear"
        type="button"
        :aria-label="$t('common.clear')"
        class="-mr-2 inline-flex size-8 shrink-0 items-center justify-center rounded-full text-muted hover:bg-tint hover:text-ink"
        @click.stop="clear"
      >
        <OIcon
          name="x"
          :size="16"
        />
      </button>
    </div>
  </OFieldShell>
</template>
