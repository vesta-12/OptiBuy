<script setup lang="ts">
import { splitFieldAttrs, type RadioOption } from '~/utils/forms'

/**
 * Radio group bound to the surrounding <OForm>; the field value is the chosen option `value`.
 * The field label becomes the fieldset legend. Own props: name, label, hint, required, options,
 * orientation.
 */
defineOptions({ inheritAttrs: false })

const props = defineProps<{
  name: string
  options: RadioOption[]
  orientation?: 'vertical' | 'horizontal'
  label?: string
  hint?: string
  required?: boolean
}>()

const toModel = (value: unknown) => (value ?? null) as string | null
</script>

<template>
  <OFormField
    v-slot="field"
    v-bind="splitFieldAttrs($attrs).root"
    :name="props.name"
    :label="props.label"
    :hint="props.hint"
    :required="props.required"
    fieldset
  >
    <ORadioGroup
      v-bind="splitFieldAttrs($attrs).control"
      :id="field.id"
      :model-value="toModel(field.value)"
      :options="props.options"
      :orientation="props.orientation"
      :labelled-by="props.label ? field.labelId : undefined"
      :described-by="field.describedBy"
      :invalid="field.invalid"
      :required="props.required"
      @update:model-value="field.setValue"
      @blur="field.onBlur"
    />
  </OFormField>
</template>
