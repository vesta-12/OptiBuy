<script setup lang="ts">
import { splitFieldAttrs, type SelectOption } from '~/utils/forms'

/**
 * Select bound to the surrounding <OForm>; the field value is the option `value` (or null).
 * Own props: name, label, hint, required, options, placeholder.
 */
defineOptions({ inheritAttrs: false })

const props = defineProps<{
  name: string
  options: SelectOption[]
  placeholder?: string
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
  >
    <OSelect
      v-bind="splitFieldAttrs($attrs).control"
      :id="field.id"
      :model-value="toModel(field.value)"
      :options="props.options"
      :placeholder="props.placeholder"
      :described-by="field.describedBy"
      :invalid="field.invalid"
      :required="props.required"
      @update:model-value="field.setValue"
      @blur="field.onBlur"
    />
  </OFormField>
</template>
