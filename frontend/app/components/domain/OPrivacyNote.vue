<script setup lang="ts">
import type { IconName } from '~/utils/icons'

/**
 * Compact data-privacy notice (MVP_USER_STORIES §10, C-05). The sentence is fixed per variant so
 * every screen promises the same thing; the default slot may add a detail or a «Почему?» link.
 * Mint tone: this reassures, it is not a warning.
 */
type PrivacyVariant = 'private-price' | 'purchase' | 'request' | 'contacts'

const variants = {
  'private-price': { icon: 'lock', key: 'catalog.privacy.privatePrice' },
  'purchase': { icon: 'lock', key: 'catalog.privacy.purchase' },
  'request': { icon: 'shield', key: 'catalog.privacy.request' },
  'contacts': { icon: 'shield', key: 'catalog.privacy.contacts' },
} as const satisfies Record<PrivacyVariant, { icon: IconName, key: string }>

const props = defineProps<{
  variant: PrivacyVariant
}>()

const meta = computed(() => variants[props.variant])
</script>

<template>
  <div
    role="note"
    class="flex items-start gap-2 rounded-field bg-mint px-3 py-2 text-xs leading-snug text-ink"
  >
    <OIcon
      :name="meta.icon"
      :size="16"
      class="mt-px text-action"
    />
    <div class="min-w-0">
      <p>{{ $t(meta.key) }}</p>
      <div
        v-if="$slots.default"
        class="mt-0.5 text-muted"
      >
        <slot />
      </div>
    </div>
  </div>
</template>
