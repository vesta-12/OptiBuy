<script setup lang="ts">
import { splitFieldAttrs } from '~/utils/forms'

/**
 * Multi-line text bound to the surrounding <OForm>. Own props: name, label, hint, required.
 * Every other attr (rows, maxlength, counter, placeholder…) goes to <OTextarea>.
 */
defineOptions({ inheritAttrs: false })

const props = defineProps<{
  name: string
  label?: string
  hint?: string
  required?: boolean
}>()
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
    <OTextarea
      v-bind="splitFieldAttrs($attrs).control"
      :id="field.id"
      :model-value="(field.value ?? '') as string"
      :described-by="field.describedBy"
      :invalid="field.invalid"
      :required="props.required"
      @update:model-value="field.setValue"
      @blur="field.onBlur"
    />
  </OFormField>
</template>
