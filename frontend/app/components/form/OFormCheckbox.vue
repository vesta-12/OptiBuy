<script setup lang="ts">
import { splitFieldAttrs } from '~/utils/forms'

/**
 * Checkbox bound to the surrounding <OForm>; the field value is `boolean | 'indeterminate'`.
 * `label` is the checkbox's own label (right of the box), not a field label above it.
 * Own props: name, label, description, hint, required.
 */
defineOptions({ inheritAttrs: false })

const props = defineProps<{
  name: string
  label: string
  description?: string
  hint?: string
  required?: boolean
}>()

const toModel = (value: unknown) => (value ?? false) as boolean | 'indeterminate'
</script>

<template>
  <OFormField
    v-slot="field"
    v-bind="splitFieldAttrs($attrs).root"
    :name="props.name"
    :hint="props.hint"
  >
    <OCheckbox
      v-bind="splitFieldAttrs($attrs).control"
      :id="field.id"
      :model-value="toModel(field.value)"
      :label="props.label"
      :description="props.description"
      :described-by="field.describedBy"
      :invalid="field.invalid"
      :required="props.required"
      @update:model-value="field.setValue"
      @blur="field.onBlur"
    />
  </OFormField>
</template>
