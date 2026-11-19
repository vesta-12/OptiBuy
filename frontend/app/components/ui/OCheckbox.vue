<script setup lang="ts">
import { CheckboxIndicator, CheckboxRoot } from 'reka-ui'
import { useId } from 'vue'
import { joinIds } from '~/utils/forms'

/**
 * Checkbox on Reka `CheckboxRoot` with its own label and optional description.
 * `v-model` is `true | false | 'indeterminate'` (a click on «indeterminate» checks it).
 * `id`/`describedBy`/`invalid` come from <OFormField> when used inside a form.
 */
const props = withDefaults(defineProps<{
  label: string
  description?: string
  disabled?: boolean
  invalid?: boolean
  required?: boolean
  name?: string
  id?: string
  describedBy?: string
}>(), {
  description: undefined,
  name: undefined,
  id: undefined,
  describedBy: undefined,
})

const model = defineModel<boolean | 'indeterminate'>({ default: false })
const emit = defineEmits<{ blur: [event: FocusEvent] }>()

const generatedId = useId()
const controlId = computed(() => props.id ?? generatedId)
const descriptionId = computed(() => `${controlId.value}-description`)
</script>

<template>
  <div class="flex items-start gap-3">
    <CheckboxRoot
      :id="controlId"
      v-model="model"
      :name="props.name"
      :disabled="props.disabled"
      :required="props.required"
      :aria-invalid="props.invalid ? 'true' : undefined"
      :aria-describedby="joinIds(props.description && descriptionId, props.describedBy)"
      :class="[
        'mt-px inline-flex size-5 shrink-0 cursor-pointer items-center justify-center rounded-md border text-on-action transition-colors duration-short',
        'data-[state=checked]:border-action data-[state=checked]:bg-action data-[state=indeterminate]:border-action data-[state=indeterminate]:bg-action',
        'disabled:cursor-not-allowed disabled:opacity-50',
        props.invalid ? 'border-error bg-error-bg' : 'border-line-strong bg-surface',
      ]"
      @blur="emit('blur', $event)"
    >
      <CheckboxIndicator>
        <OIcon
          :name="model === 'indeterminate' ? 'minus' : 'check'"
          :size="14"
        />
      </CheckboxIndicator>
    </CheckboxRoot>
    <div class="min-w-0">
      <label
        :for="controlId"
        :class="['text-sm leading-5 text-ink', props.disabled ? 'cursor-not-allowed opacity-50' : 'cursor-pointer']"
      >
        {{ props.label }}<ORequiredMark v-if="props.required" />
      </label>
      <p
        v-if="props.description"
        :id="descriptionId"
        class="mt-0.5 text-xs text-muted"
      >
        {{ props.description }}
      </p>
    </div>
  </div>
</template>
