<script setup lang="ts">
import type { QuantityUnit } from '~/utils/format'
import { splitFieldAttrs } from '~/utils/forms'

/**
 * Quantity with an explicit unit bound to the surrounding <OForm>; the field value is
 * `number | null` (empty is null, never 0). Own props: name, label, hint, required, unit,
 * min, max, step, maxFractionDigits.
 */
defineOptions({ inheritAttrs: false })

const props = defineProps<{
  name: string
  unit: QuantityUnit
  min?: number
  max?: number
  step?: number
  maxFractionDigits?: number
  label?: string
  hint?: string
  required?: boolean
}>()

const toModel = (value: unknown) => (value ?? null) as number | null
</script>

<template>
  <OFormField
    v-slot="field"
    v-bind="splitFieldAttrs($attrs).root"
    :name="props.name"
    :label="props.label"
    :hint="props.hint"
    :required="props.required"
  >
    <OQuantityInput
      v-bind="splitFieldAttrs($attrs).control"
      :id="field.id"
      :model-value="toModel(field.value)"
      :unit="props.unit"
      :min="props.min"
      :max="props.max"
      :step="props.step"
      :max-fraction-digits="props.maxFractionDigits"
      :described-by="field.describedBy"
      :invalid="field.invalid"
      :required="props.required"
      @update:model-value="field.setValue"
      @blur="field.onBlur"
    />
  </OFormField>
</template>
