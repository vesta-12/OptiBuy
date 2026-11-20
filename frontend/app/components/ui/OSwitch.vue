<script setup lang="ts">
import { SwitchRoot, SwitchThumb } from 'reka-ui'
import { useId } from 'vue'
import { joinIds } from '~/utils/forms'

/**
 * On/off switch (UI kit `.switch`, 38×23 track) on Reka `SwitchRoot`.
 * OFF by default: consent-type options (analogs, overbuy) must never start enabled.
 * `description` explains the consequence of turning the option on.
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

const model = defineModel<boolean>({ default: false })
const emit = defineEmits<{ blur: [event: FocusEvent] }>()

const generatedId = useId()
const controlId = computed(() => props.id ?? generatedId)
const descriptionId = computed(() => `${controlId.value}-description`)
</script>

<template>
  <div class="flex items-start justify-between gap-4">
    <!-- pt-0.5 centres the first label line on the 23px switch; a long description grows downwards, the switch stays at the top -->
    <div class="min-w-0 pt-0.5">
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
    <SwitchRoot
      :id="controlId"
      v-model="model"
      :name="props.name"
      :disabled="props.disabled"
      :required="props.required"
      :aria-invalid="props.invalid ? 'true' : undefined"
      :aria-describedby="joinIds(props.description && descriptionId, props.describedBy)"
      :class="[
        'relative inline-flex h-5.75 w-9.5 shrink-0 cursor-pointer items-center rounded-full border transition-colors duration-short',
        'data-[state=checked]:border-pear-ink data-[state=checked]:bg-pear data-[state=unchecked]:bg-canvas',
        'disabled:cursor-not-allowed disabled:opacity-50',
        props.invalid ? 'border-error' : 'data-[state=unchecked]:border-line-strong',
      ]"
      @blur="emit('blur', $event)"
    >
      <SwitchThumb
        class="block size-4.25 translate-x-0.5 rounded-full bg-muted transition-transform duration-short data-[state=checked]:translate-x-3.75 data-[state=checked]:bg-pear-ink"
      />
    </SwitchRoot>
  </div>
</template>
