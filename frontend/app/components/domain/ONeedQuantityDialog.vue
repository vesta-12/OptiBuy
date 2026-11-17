<script setup lang="ts">
import type { NeedTarget } from '~/composables/useAddToNeed'
import { quantityStep, unitText, viewUnit } from '~/utils/catalog-api'

/**
 * Quantity dialog of «Добавить в потребность» (C-02, C-06): says WHAT and HOW MUCH is needed in the
 * product's base unit. It adds a need, not an order; replacements and extra volume stay off.
 * The parent owns the request (`useAddToNeed`); this only collects a positive number.
 */
const props = defineProps<{
  target: NeedTarget | null
  saving: boolean
}>()

const emit = defineEmits<{ submit: [quantity: number], close: [] }>()

const { t } = useI18n()
const quantity = ref<number | null>(1)
const error = ref('')

const open = computed({
  get: () => props.target !== null,
  set: (value: boolean) => {
    if (!value) {
      emit('close')
    }
  },
})

watch(() => props.target?.id, () => {
  quantity.value = 1
  error.value = ''
})

const unit = computed(() => (props.target ? viewUnit(props.target.baseUnit) : null))

const submit = (): void => {
  const value = quantity.value
  if (value === null || !Number.isFinite(value) || value <= 0) {
    error.value = t('catalogPages.addToNeed.quantityInvalid')
    return
  }
  error.value = ''
  emit('submit', value)
}
</script>

<template>
  <ODialog
    v-model:open="open"
    :title="$t('catalogPages.addToNeed.title')"
    :description="props.target ? $t('catalogPages.addToNeed.lead', { name: props.target.name }) : undefined"
    size="sm"
  >
    <form
      id="need-quantity-form"
      class="flex flex-col gap-4"
      @submit.prevent="submit"
    >
      <OQuantityInput
        v-if="props.target && unit"
        v-model="quantity"
        :unit="unit"
        :step="quantityStep(props.target.baseUnit)"
        :label="$t('catalogPages.addToNeed.quantity')"
        :error="error || undefined"
      />
      <OInput
        v-else-if="props.target"
        :model-value="quantity"
        type="number"
        :suffix="unitText(props.target.baseUnit)"
        :label="$t('catalogPages.addToNeed.quantity')"
        :error="error || undefined"
        @update:model-value="quantity = $event === null || $event === '' ? null : Number($event)"
      />
      <p class="flex items-start gap-2 text-sm text-muted">
        <OIcon
          name="lock"
          :size="16"
          class="mt-0.5 shrink-0 text-action"
        />
        {{ $t('catalogPages.addToNeed.rules') }}
      </p>
    </form>
    <template #footer>
      <OButton
        variant="ghost"
        @click="emit('close')"
      >
        {{ $t('catalogPages.addToNeed.cancel') }}
      </OButton>
      <OButton
        type="submit"
        form="need-quantity-form"
        icon-left="plus"
        :loading="props.saving"
      >
        {{ $t('catalogPages.addToNeed.confirm') }}
      </OButton>
    </template>
  </ODialog>
</template>
