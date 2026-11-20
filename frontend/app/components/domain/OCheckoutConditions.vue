<script setup lang="ts">
import { minDeliveryDate } from '~/utils/cart-view'

/**
 * Conditions of the checkout calculation (D-35): «Искать альтернативы», «Разрешить лишний объём из-за фасовки»
 * and the desired delivery date, which now takes part in the calculation (a supplier that cannot deliver by the date is
 * not admitted). Nothing is recalculated while the user changes them: the calculation runs only on «Пересчитать».
 * Switches start OFF — they are consents, never defaults.
 */
const alternatives = defineModel<boolean>('alternatives', { default: false })
const overbuy = defineModel<boolean>('overbuy', { default: false })
const date = defineModel<string>('date', { default: '' })

const props = withDefaults(defineProps<{
  dateError?: string
  /** The shown calculation no longer matches the conditions or the cart: the button is the main action. */
  stale?: boolean
  /** Returns a Promise so the button shows its loading state until the calculation is back. */
  recalculate: () => Promise<void> | void
}>(), { dateError: undefined, stale: false })

const emit = defineEmits<{ blur: [] }>()
</script>

<template>
  <OCard
    as="section"
    aria-labelledby="checkout-conditions-title"
    data-tour="checkout-conditions"
  >
    <h2
      id="checkout-conditions-title"
      class="font-display text-base font-semibold text-ink"
    >
      {{ $t('checkout.conditions.title') }}
    </h2>
    <div class="grid gap-4 @3xl:grid-cols-2">
      <OSwitch
        v-model="alternatives"
        :label="$t('checkout.conditions.alternatives')"
        :description="$t('checkout.conditions.alternativesHint')"
        class="gap-3"
      />
      <OSwitch
        v-model="overbuy"
        :label="$t('checkout.conditions.overbuy')"
        :description="$t('checkout.conditions.overbuyHint')"
        class="gap-3"
      />
    </div>
    <OInput
      v-model="date"
      type="date"
      :min="minDeliveryDate()"
      :label="$t('checkout.date.label')"
      :hint="$t('checkout.date.hint')"
      :error="props.dateError"
      required
      class="max-w-xs"
      @blur="emit('blur')"
    />
    <div>
      <OButton
        :variant="props.stale ? 'primary' : 'secondary'"
        icon-left="refresh"
        :disabled="Boolean(props.dateError)"
        @click="props.recalculate"
      >
        {{ $t('checkout.conditions.recalculate') }}
      </OButton>
    </div>
  </OCard>
</template>
