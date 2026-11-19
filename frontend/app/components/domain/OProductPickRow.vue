<script setup lang="ts">
import type { SupplierProductPick } from '~/utils/api-types-supplier'

/**
 * Compact row of a catalog product (D-32): photo, name, brand · category and the «На модерации» badge for a product
 * the operator has not reviewed yet. Display only: the parent wraps it in a button when it is a choice.
 */
const props = defineProps<{
  product: SupplierProductPick
  categoryName?: string | null
}>()

const failed = ref(false)
watch(() => props.product.imageUrl, () => {
  failed.value = false
})
const details = computed(() => [props.product.brand, props.categoryName].filter(Boolean).join(' · '))
</script>

<template>
  <div class="flex min-w-0 items-center gap-3">
    <span class="flex size-12 shrink-0 items-center justify-center overflow-hidden rounded-field border border-line bg-canvas text-muted">
      <img
        v-if="props.product.imageUrl && !failed"
        :src="props.product.imageUrl"
        alt=""
        loading="lazy"
        class="size-full object-cover"
        @error="failed = true"
      >
      <OIcon
        v-else
        name="package"
        :size="20"
      />
    </span>
    <span class="flex min-w-0 flex-1 flex-col gap-0.5 text-left">
      <span class="text-sm font-semibold wrap-break-word text-ink">{{ props.product.name }}</span>
      <span
        v-if="details"
        class="text-xs wrap-break-word text-muted"
      >{{ details }}</span>
    </span>
    <OBadge
      v-if="props.product.reviewStatus === 'UNREVIEWED'"
      tone="info"
      icon="clock"
      size="sm"
      class="shrink-0"
    >
      {{ $t('supplierCabinet.productPicker.onModeration') }}
    </OBadge>
  </div>
</template>
