<script setup lang="ts">
import { splitFieldAttrs } from '~/utils/forms'

/**
 * Text field bound to the surrounding <OForm>. Own props: name, label, hint, required.
 * Every other attr (type, placeholder, iconLeft, suffix, clearable, autocomplete…) goes to <OInput>.
 * Number inputs (`type="number"`) write `number | null`, text inputs write a string.
 */
defineOptions({ inheritAttrs: false })

const props = defineProps<{
  name: string
  label?: string
  hint?: string
  required?: boolean
}>()

const toModel = (value: unknown) => (value ?? null) as string | number | null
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
    <OInput
      v-bind="splitFieldAttrs($attrs).control"
      :id="field.id"
      :model-value="toModel(field.value)"
      :described-by="field.describedBy"
      :invalid="field.invalid"
      :required="props.required"
      @update:model-value="field.setValue"
      @blur="field.onBlur"
    />
  </OFormField>
</template>
