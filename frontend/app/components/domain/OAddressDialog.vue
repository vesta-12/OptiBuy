<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import type { Address } from '~/utils/api-types'
import { applyServerErrors } from '~/utils/forms'
import { addressFormToAddress, addressSchema, addressToForm } from '~/utils/supplier-address'

/**
 * D-39: an address form in a dialog (checkout: «Изменить адрес для всех» / «Другой адрес для этого поставщика»).
 * The fields are those of `OAddressFields` (the city is fixed to Almaty), prefilled with the address now in force.
 * `errors` are the server's field messages (`street`, `building`, …) of a refused checkout: they are shown on the
 * fields when the dialog opens. Saving only hands the address up; nothing is sent from here.
 */
const open = defineModel<boolean>('open', { default: false })

const props = withDefaults(defineProps<{
  title: string
  description?: string
  /** The address now in force: the form starts with it. */
  initial: Address
  /** Server messages by field name. */
  errors?: Record<string, string>
}>(), { description: undefined, errors: () => ({}) })

const emit = defineEmits<{ save: [address: Address] }>()

const { t } = useI18n()
const formId = useId()

const validation = addressSchema({
  streetRequired: t('auth.errors.streetRequired'),
  buildingRequired: t('auth.errors.buildingRequired'),
  max: t('auth.errors.nameMax'),
  commentMax: t('org.branches.errors.commentMax'),
})

const form = useForm({
  defaultValues: addressToForm(props.initial),
  validators: { onBlur: validation, onSubmit: validation },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    emit('save', addressFormToAddress(value))
    open.value = false
  },
})

watch(open, (isOpen) => {
  if (!isOpen) {
    return
  }
  form.reset(addressToForm(props.initial))
  void nextTick(() => {
    const entries = Object.entries(props.errors)
    if (entries.length > 0) {
      applyServerErrors(form, { status: 400, code: 'VALIDATION_FAILED', errors: entries.map(([field, message]) => ({ field, message })) })
    }
  })
})
</script>

<template>
  <ODialog
    v-model:open="open"
    :title="props.title"
    :description="props.description"
  >
    <OForm
      :id="formId"
      :form="form"
      class="gap-4"
    >
      <OAddressFields />
    </OForm>
    <template #footer>
      <OButton
        variant="ghost"
        @click="open = false"
      >
        {{ $t('checkout.address.cancel') }}
      </OButton>
      <OButton
        type="submit"
        :form="formId"
      >
        {{ $t('checkout.address.apply') }}
      </OButton>
    </template>
  </ODialog>
</template>
