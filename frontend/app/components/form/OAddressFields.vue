<script setup lang="ts">
/**
 * D-37: the address fields of the surrounding <OForm> whose values are `street`, `building`, `unit`, `comment`
 * (see `utils/supplier-address`). The city is fixed to Almaty and shown, not edited.
 */
withDefaults(defineProps<{
  /** Marks street and building as required (the supplier's address is optional as a whole in the cabinet). */
  required?: boolean
}>(), { required: true })
</script>

<template>
  <div class="flex flex-col gap-4">
    <p class="flex flex-wrap items-baseline gap-x-2 text-sm">
      <span class="text-xs font-semibold text-ink">{{ $t('ui.addressFields.city') }}</span>
      <span
        class="text-ink"
        data-test="address-city"
      >{{ $t('ui.addressFields.cityAlmaty') }}</span>
      <span class="text-xs text-muted">{{ $t('ui.addressFields.cityFixed') }}</span>
    </p>
    <div class="grid gap-4 sm:grid-cols-[minmax(0,2fr)_minmax(0,1fr)]">
      <OFormInput
        name="street"
        :label="$t('ui.addressFields.street')"
        autocomplete="off"
        :required="required"
      />
      <OFormInput
        name="building"
        :label="$t('ui.addressFields.building')"
        autocomplete="off"
        :required="required"
      />
    </div>
    <OFormInput
      name="unit"
      :label="$t('ui.addressFields.unit')"
      :hint="$t('ui.addressFields.unitHint')"
      autocomplete="off"
    />
    <OFormTextarea
      name="comment"
      :label="$t('ui.addressFields.comment')"
      :hint="$t('ui.addressFields.commentHint')"
      :rows="2"
      :maxlength="500"
    />
  </div>
</template>
