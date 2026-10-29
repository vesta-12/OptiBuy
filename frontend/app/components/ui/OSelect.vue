<script setup lang="ts">
import {
  SelectContent,
  SelectIcon,
  SelectItem,
  SelectItemIndicator,
  SelectItemText,
  SelectPortal,
  SelectRoot,
  SelectTrigger,
  SelectValue,
  SelectViewport,
} from 'reka-ui'
import { fieldSurface, joinIds, splitFieldAttrs, type SelectOption } from '~/utils/forms'

/**
 * Single select on Reka `Select*` (keyboard, typeahead and focus handling come from Reka);
 * the list opens in a portal and is styled with tokens only. `v-model` is the option `value`
 * or `null` while nothing is chosen (option values must not be empty strings).
 * `blur` fires when the trigger loses focus while closed and when the list closes.
 */
defineOptions({ inheritAttrs: false })

const props = withDefaults(defineProps<{
  options: SelectOption[]
  placeholder?: string
  disabled?: boolean
  invalid?: boolean
  required?: boolean
  name?: string
  id?: string
  describedBy?: string
  label?: string
  hint?: string
  error?: string
}>(), {
  placeholder: undefined,
  name: undefined,
  id: undefined,
  describedBy: undefined,
  label: undefined,
  hint: undefined,
  error: undefined,
})

const model = defineModel<string | null>({ default: null })
const emit = defineEmits<{ blur: [] }>()

const open = ref(false)
const onOpenChange = (value: boolean) => {
  open.value = value
  if (!value) {
    emit('blur')
  }
}
const onTriggerBlur = () => {
  if (!open.value) {
    emit('blur')
  }
}

const surface = (invalid: boolean) => fieldSurface({ invalid: invalid || props.invalid, disabled: props.disabled })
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
  >
    <SelectRoot
      v-model="model"
      :disabled="props.disabled"
      :required="props.required"
      :name="props.name"
      @update:open="onOpenChange"
    >
      <SelectTrigger
        v-bind="splitFieldAttrs($attrs).control"
        :id="shell.id"
        :aria-invalid="shell.invalid || props.invalid ? 'true' : undefined"
        :aria-describedby="joinIds(shell.describedBy, props.describedBy)"
        :class="[surface(shell.invalid), 'cursor-pointer justify-between text-left outline-hidden data-placeholder:text-muted']"
        @blur="onTriggerBlur"
      >
        <SelectValue
          :placeholder="props.placeholder ?? $t('forms.select.placeholder')"
          class="min-w-0 truncate"
        />
        <SelectIcon class="shrink-0 text-muted">
          <OIcon
            name="down"
            :size="16"
          />
        </SelectIcon>
      </SelectTrigger>
      <SelectPortal>
        <SelectContent
          position="popper"
          :side-offset="6"
          class="z-50 max-h-(--reka-select-content-available-height) min-w-(--reka-select-trigger-width) overflow-hidden rounded-field border border-line bg-surface text-ink shadow-lift"
        >
          <SelectViewport class="p-1">
            <SelectItem
              v-for="option in props.options"
              :key="option.value"
              :value="option.value"
              :disabled="option.disabled"
              class="flex min-h-10 cursor-pointer items-center justify-between gap-3 rounded-lg px-3 py-2 text-sm outline-hidden select-none data-disabled:cursor-not-allowed data-disabled:opacity-50 data-highlighted:bg-mint data-[state=checked]:font-semibold"
            >
              <SelectItemText>{{ option.label }}</SelectItemText>
              <SelectItemIndicator class="shrink-0 text-action">
                <OIcon
                  name="check"
                  :size="16"
                />
              </SelectItemIndicator>
            </SelectItem>
          </SelectViewport>
        </SelectContent>
      </SelectPortal>
    </SelectRoot>
  </OFieldShell>
</template>
