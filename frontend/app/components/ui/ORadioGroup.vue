<script setup lang="ts">
import { RadioGroupIndicator, RadioGroupItem, RadioGroupRoot } from 'reka-ui'
import { joinIds, splitFieldAttrs, type RadioOption } from '~/utils/forms'

/**
 * Radio group on Reka `RadioGroup*` (roving tabindex, arrow keys). With a `label` it renders as
 * <fieldset> + <legend>. `v-model` is the chosen option `value` or `null` (nothing chosen).
 * Inside <OFormField> pass its `labelId` as `labelledBy` so the group keeps its accessible name.
 */
defineOptions({ inheritAttrs: false })

const props = withDefaults(defineProps<{
  options: RadioOption[]
  orientation?: 'vertical' | 'horizontal'
  disabled?: boolean
  invalid?: boolean
  required?: boolean
  name?: string
  id?: string
  describedBy?: string
  labelledBy?: string
  label?: string
  hint?: string
  error?: string
}>(), {
  orientation: 'vertical',
  name: undefined,
  id: undefined,
  describedBy: undefined,
  labelledBy: undefined,
  label: undefined,
  hint: undefined,
  error: undefined,
})

const model = defineModel<string | null>({ default: null })
const emit = defineEmits<{ blur: [event: FocusEvent] }>()

const itemId = (shellId: string, value: string) => `${shellId}-${value}`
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
    :fieldset="Boolean(props.label)"
  >
    <RadioGroupRoot
      v-bind="splitFieldAttrs($attrs).control"
      v-model="model"
      :orientation="props.orientation"
      :disabled="props.disabled"
      :required="props.required"
      :name="props.name"
      :aria-labelledby="props.labelledBy ?? (props.label ? shell.labelId : undefined)"
      :aria-invalid="shell.invalid || props.invalid ? 'true' : undefined"
      :aria-describedby="joinIds(shell.describedBy, props.describedBy)"
      :class="props.orientation === 'vertical' ? 'flex flex-col gap-3' : 'flex flex-wrap gap-x-6 gap-y-3'"
    >
      <div
        v-for="option in props.options"
        :key="option.value"
        class="flex items-start gap-3"
      >
        <RadioGroupItem
          :id="itemId(shell.id, option.value)"
          :value="option.value"
          :disabled="option.disabled"
          :aria-describedby="option.description ? `${itemId(shell.id, option.value)}-description` : undefined"
          :class="[
            'mt-px inline-flex size-5 shrink-0 cursor-pointer items-center justify-center rounded-full border bg-surface transition-colors duration-short',
            'data-[state=checked]:border-action disabled:cursor-not-allowed disabled:opacity-50',
            shell.invalid || props.invalid ? 'border-error' : 'border-line-strong',
          ]"
          @blur="emit('blur', $event)"
        >
          <RadioGroupIndicator class="block size-2.5 rounded-full bg-action" />
        </RadioGroupItem>
        <div class="min-w-0">
          <label
            :for="itemId(shell.id, option.value)"
            :class="['text-sm leading-5 text-ink', props.disabled || option.disabled ? 'cursor-not-allowed opacity-50' : 'cursor-pointer']"
          >{{ option.label }}</label>
          <p
            v-if="option.description"
            :id="`${itemId(shell.id, option.value)}-description`"
            class="mt-0.5 text-xs text-muted"
          >
            {{ option.description }}
          </p>
        </div>
      </div>
    </RadioGroupRoot>
  </OFieldShell>
</template>
