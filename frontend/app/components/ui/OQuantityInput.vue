<script setup lang="ts">
import { NumberFieldDecrement, NumberFieldIncrement, NumberFieldInput, NumberFieldRoot } from 'reka-ui'
import { fieldSurface, joinIds, splitFieldAttrs } from '~/utils/forms'
import { unitLabel, type QuantityUnit } from '~/utils/format'
import { cn } from '~/utils/variants'

/**
 * Quantity with an explicit unit (MVP contract C-02/C-06) on Reka `NumberField*`: −/+ capsule
 * buttons, arrow/Page/Home/End keys and wheel come from Reka. `v-model` is `number | null`;
 * an empty field is `null` and is never coerced to 0.
 * The unit is shown next to the number and read out through `aria-valuetext`.
 */
defineOptions({ inheritAttrs: false })

const LOCALE = 'ru-RU'

const props = withDefaults(defineProps<{
  unit: QuantityUnit
  min?: number
  max?: number
  step?: number
  maxFractionDigits?: number
  placeholder?: string
  disabled?: boolean
  readonly?: boolean
  invalid?: boolean
  required?: boolean
  name?: string
  id?: string
  describedBy?: string
  label?: string
  hint?: string
  error?: string
}>(), {
  min: 0,
  max: undefined,
  step: 1,
  maxFractionDigits: 3,
  placeholder: undefined,
  name: undefined,
  id: undefined,
  describedBy: undefined,
  label: undefined,
  hint: undefined,
  error: undefined,
})

const model = defineModel<number | null>({ default: null })
const emit = defineEmits<{ blur: [event: FocusEvent] }>()

const formatOptions = computed(() => ({
  minimumFractionDigits: 0,
  maximumFractionDigits: props.maxFractionDigits,
}))
// Pressing −/+ on an empty field starts from the smallest sensible quantity instead of 0.
const startingValue = computed(() => Math.max(props.min, props.step))

// Reka reports an emptied field as `undefined`; the contract keeps it `null`.
const onUpdate = (value: number | null | undefined) => {
  model.value = value ?? null
}

const surface = (invalid: boolean) => cn(
  fieldSurface({ invalid: invalid || props.invalid, disabled: props.disabled }),
  'max-w-xs justify-between gap-1 p-1',
  invalid || props.invalid ? '' : 'border-transparent bg-mint',
)
// Number and unit are one centered group; the input is sized to its text in `ch` (tabular digits)
// so the group stays centered between two equal, fixed-size buttons whatever the number's width.
const valueWidth = (text: string | undefined) =>
  `${Math.max((text || props.placeholder || '').length, 1) + 0.5}ch`
const stepButton = 'inline-flex size-8.5 shrink-0 items-center justify-center rounded-full bg-surface text-action transition-colors duration-short hover:not-disabled:bg-tint disabled:cursor-not-allowed disabled:opacity-40'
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
    <NumberFieldRoot
      :id="shell.id"
      v-slot="{ textValue }"
      :model-value="model"
      :min="props.min"
      :max="props.max"
      :step="props.step"
      :step-snapping="false"
      :starting-value="startingValue"
      :format-options="formatOptions"
      :locale="LOCALE"
      :disabled="props.disabled"
      :readonly="props.readonly"
      :name="props.name"
      :required="props.required"
      :class="surface(shell.invalid)"
      @update:model-value="onUpdate"
    >
      <NumberFieldDecrement
        :aria-label="$t('forms.quantity.decrease')"
        :class="stepButton"
      >
        <OIcon
          name="minus"
          :size="16"
        />
      </NumberFieldDecrement>
      <div class="flex min-w-0 flex-1 items-baseline justify-center gap-1 text-center">
        <NumberFieldInput
          v-bind="splitFieldAttrs($attrs).control"
          :placeholder="props.placeholder"
          :aria-roledescription="$t('forms.quantity.roleDescription')"
          :aria-valuetext="textValue ? `${textValue} ${unitLabel(props.unit)}` : undefined"
          :aria-invalid="shell.invalid || props.invalid ? 'true' : undefined"
          :aria-describedby="joinIds(shell.describedBy, props.describedBy)"
          :style="{ width: valueWidth(textValue) }"
          class="min-w-[2ch] max-w-full bg-transparent py-1 text-center text-sm font-semibold text-ink tabular-nums outline-hidden placeholder:font-normal placeholder:text-muted"
          @blur="emit('blur', $event)"
        />
        <span class="shrink-0 text-sm text-muted">{{ unitLabel(props.unit) }}</span>
      </div>
      <NumberFieldIncrement
        :aria-label="$t('forms.quantity.increase')"
        :class="stepButton"
      >
        <OIcon
          name="plus"
          :size="16"
        />
      </NumberFieldIncrement>
    </NumberFieldRoot>
  </OFieldShell>
</template>
