<script setup lang="ts">
import type { Tri } from '~/utils/api-types-catalog'

/**
 * Delivery-zone coverage of the branch the user works with — its own fact, separate from the price
 * status and the availability (§7.3). `null` means no branch was given, `UNKNOWN` that the supplier's
 * zones do not say; neither is shown as «доставляет».
 */
const props = withDefaults(defineProps<{
  value: Tri | null
  size?: 'sm' | 'md'
}>(), { size: 'md' })

const meta = computed(() => {
  switch (props.value) {
    case 'YES':
      return { tone: 'info', label: 'catalogPages.coverage.YES' } as const
    case 'NO':
      return { tone: 'error', label: 'catalogPages.coverage.NO' } as const
    case 'UNKNOWN':
      return { tone: 'warn', label: 'catalogPages.coverage.UNKNOWN' } as const
    default:
      return { tone: 'neutral', label: 'catalogPages.coverage.NO_BRANCH' } as const
  }
})
</script>

<template>
  <OBadge
    :tone="meta.tone"
    icon="truck"
    :size="props.size"
  >
    {{ $t(meta.label) }}
  </OBadge>
</template>
