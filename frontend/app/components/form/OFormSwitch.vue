<script setup lang="ts">
import { splitFieldAttrs } from '~/utils/forms'

/**
 * Switch bound to the surrounding <OForm>; the field value is a boolean (default it to `false`
 * for consent-type options). `label` is the switch's own label.
 * Own props: name, label, description, hint.
 */
defineOptions({ inheritAttrs: false })

const props = defineProps<{
  name: string
  label: string
  description?: string
  hint?: string
}>()
</script>

<template>
  <OFormField
    v-slot="field"
    v-bind="splitFieldAttrs($attrs).root"
    :name="props.name"
    :hint="props.hint"
  >
    <OSwitch
      v-bind="splitFieldAttrs($attrs).control"
      :id="field.id"
      :model-value="Boolean(field.value)"
      :label="props.label"
      :description="props.description"
      :described-by="field.describedBy"
      :invalid="field.invalid"
      @update:model-value="field.setValue"
      @blur="field.onBlur"
    />
  </OFormField>
</template>
