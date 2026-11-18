<script setup lang="ts">
import type { IconName } from '~/utils/icons'

/**
 * Honest «позже» state for the parts of the supplier cabinet that the backend does not have yet
 * (documents, verification requests, claiming a profile, price upload by the supplier: D-27).
 * It shows no fake data and no disabled forms; it says what happens meanwhile.
 */
const props = defineProps<{
  section: 'documents' | 'verification' | 'claim' | 'imports'
  icon?: IconName
}>()
</script>

<template>
  <div>
    <OPageHeader
      :title="$t(`supplierCabinet.later.${props.section}.title`)"
      :description="$t(`supplierCabinet.later.${props.section}.description`)"
      :back="{ to: '/supplier', label: $t('supplierCabinet.common.backToOverview') }"
    />
    <OEmptyState
      kind="no-data"
      :icon="props.icon ?? 'clock'"
      :title="$t('supplierCabinet.later.badge')"
      :description="$t(`supplierCabinet.later.${props.section}.body`)"
    >
      <template #actions>
        <OButton
          to="/supplier"
          variant="secondary"
        >
          {{ $t('supplierCabinet.common.backToOverview') }}
        </OButton>
      </template>
    </OEmptyState>
  </div>
</template>
