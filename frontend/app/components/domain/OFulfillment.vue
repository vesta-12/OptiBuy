<script setup lang="ts">
import type { SubOrder } from '~/utils/api-types-purchases'
import { fulfillmentView } from '~/utils/purchase-model'
import { addressLine } from '~/utils/supplier-address'

/**
 * D-38/D-39: how one supplier request is handed over — «Самовывоз» with the supplier's address, or «Доставка» to the
 * address saved at checkout with the badge «Адрес изменён» when it is not the branch's. The request text itself
 * is the server's; this line only restates the choice.
 */
const props = defineProps<{
  sub: Pick<SubOrder, 'fulfillment' | 'pickupAddress' | 'deliveryAddress' | 'deliveryAddressChanged'>
}>()

const { t } = useI18n()
const view = computed(() => fulfillmentView(props.sub))
const deliveryLine = computed(() => (view.value.kind === 'delivery' && view.value.address ? addressLine(view.value.address, t('ui.addressFields.cityAlmaty')) : null))
</script>

<template>
  <p
    class="flex flex-wrap items-center gap-x-2 gap-y-1 text-sm text-ink"
    data-test="fulfillment"
  >
    <template v-if="view.kind === 'pickup'">
      <OBadge
        tone="info"
        icon="store"
        size="sm"
      >
        {{ $t('purchasePages.fulfillment.pickup') }}
      </OBadge>
      <span
        v-if="view.address"
        class="min-w-0 break-words text-muted"
        data-test="fulfillment-address"
      >{{ view.address }}</span>
    </template>
    <template v-else>
      <OBadge
        tone="neutral"
        icon="truck"
        size="sm"
      >
        {{ $t('purchasePages.fulfillment.delivery') }}
      </OBadge>
      <span
        v-if="deliveryLine"
        class="min-w-0 break-words text-muted"
        data-test="fulfillment-address"
      >{{ deliveryLine }}</span>
      <OBadge
        v-if="view.changed"
        tone="warn"
        icon="pin"
        size="sm"
        data-test="fulfillment-changed"
      >
        {{ $t('purchasePages.fulfillment.changed') }}
      </OBadge>
    </template>
  </p>
</template>
