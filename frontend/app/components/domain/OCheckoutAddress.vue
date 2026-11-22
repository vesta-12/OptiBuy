<script setup lang="ts">
import type { Address } from '~/utils/api-types'
import { effectiveAddress, hasChangedAddress, type DeliveryAddresses } from '~/utils/delivery-address'
import { addressLine } from '~/utils/supplier-address'

/**
 * D-39: «Адрес доставки» of the checkout. By default the goods go to the branch address; the cafe may replace it for
 * all suppliers («Изменить адрес для всех») or for one («Другой адрес для этого поставщика»); the supplier's own
 * address wins over the common one. A pickup part (D-38) has no address. The delivery cost stays calculated by the
 * branch zone — the note says so. Addresses live in the page state only: they are not part of the calculation.
 */
const addresses = defineModel<DeliveryAddresses>('addresses', { required: true })

const props = withDefaults(defineProps<{
  /** The branch the goods are delivered to by default. */
  branchAddress: Address
  parts: { supplierId: string, name: string, pickup: boolean }[]
  /** Server field messages of a refused checkout: for the common form, then per supplier id. */
  errorsAll?: Record<string, string>
  errorsBySupplier?: Record<string, Record<string, string>>
}>(), { errorsAll: () => ({}), errorsBySupplier: () => ({}) })

const { t } = useI18n()
const city = computed(() => t('ui.addressFields.cityAlmaty'))
const line = (address: Address): string => addressLine(address, city.value)
const branchLine = computed(() => line(props.branchAddress))

const deliveryParts = computed(() => props.parts.filter(part => !part.pickup))
const changed = computed(() => hasChangedAddress(addresses.value, props.branchAddress, props.parts))
const rows = computed(() => props.parts.map(part => ({
  ...part,
  effective: part.pickup ? null : effectiveAddress(part.supplierId, addresses.value, props.branchAddress),
})))

const allOpen = ref(false)
const supplierOpen = ref<string | null>(null)
const supplierDialog = computed({
  get: () => supplierOpen.value !== null,
  set: (value) => {
    if (!value) {
      supplierOpen.value = null
    }
  },
})
const supplierName = computed(() => props.parts.find(part => part.supplierId === supplierOpen.value)?.name ?? '')
const supplierInitial = computed(() => {
  const id = supplierOpen.value
  return id ? effectiveAddress(id, addresses.value, props.branchAddress).address : props.branchAddress
})

const setAll = (address: Address): void => {
  addresses.value = { ...addresses.value, all: address }
}
const resetAll = (): void => {
  addresses.value = { all: null, bySupplier: {} }
}
const setSupplier = (address: Address): void => {
  const id = supplierOpen.value
  if (id) {
    addresses.value = { ...addresses.value, bySupplier: { ...addresses.value.bySupplier, [id]: address } }
  }
}
const resetSupplier = (supplierId: string): void => {
  addresses.value = { ...addresses.value, bySupplier: Object.fromEntries(Object.entries(addresses.value.bySupplier).filter(([id]) => id !== supplierId)) }
}

defineExpose({
  /** The page opens the form that holds a field error of the server. */
  openAll: () => {
    allOpen.value = true
  },
  openSupplier: (supplierId: string) => {
    supplierOpen.value = supplierId
  },
})
</script>

<template>
  <OCard
    as="section"
    aria-labelledby="checkout-address-title"
    data-test="checkout-address"
  >
    <div class="flex flex-wrap items-start justify-between gap-2">
      <div class="min-w-0">
        <h2
          id="checkout-address-title"
          class="font-display text-base font-semibold text-ink"
        >
          {{ $t('checkout.address.title') }}
        </h2>
        <p
          v-if="deliveryParts.length > 0"
          class="mt-0.5 text-sm text-muted"
          data-test="address-default"
        >
          {{ addresses.all ? $t('checkout.address.allTo', { address: line(addresses.all) }) : $t('checkout.address.default', { address: branchLine }) }}
        </p>
        <p
          v-else
          class="mt-0.5 text-sm text-muted"
        >
          {{ $t('checkout.address.allPickup') }}
        </p>
      </div>
      <div
        v-if="deliveryParts.length > 0"
        class="flex flex-wrap gap-2"
      >
        <OButton
          variant="secondary"
          size="sm"
          icon-left="pin"
          data-test="address-change-all"
          @click="allOpen = true"
        >
          {{ $t('checkout.address.changeAll') }}
        </OButton>
        <OButton
          v-if="addresses.all || Object.keys(addresses.bySupplier).length > 0"
          variant="ghost"
          size="sm"
          data-test="address-reset-all"
          @click="resetAll"
        >
          {{ $t('checkout.address.resetAll') }}
        </OButton>
      </div>
    </div>

    <ul class="flex flex-col divide-y divide-line">
      <li
        v-for="row in rows"
        :key="row.supplierId"
        class="flex flex-wrap items-start justify-between gap-x-4 gap-y-1 py-2.5 text-sm"
        :data-test="`address-row-${row.supplierId}`"
      >
        <div class="min-w-0">
          <p class="font-semibold text-ink">
            {{ row.name }}
          </p>
          <p
            v-if="row.pickup"
            class="text-muted"
            data-test="address-pickup"
          >
            {{ $t('checkout.address.pickup') }}
          </p>
          <p
            v-else-if="row.effective"
            class="break-words text-muted"
            data-test="address-effective"
          >
            {{ line(row.effective.address) }}
            <span
              v-if="row.effective.source === 'SUPPLIER'"
              class="text-xs"
            >· {{ $t('checkout.address.own') }}</span>
          </p>
        </div>
        <div
          v-if="!row.pickup"
          class="flex flex-wrap items-center gap-x-3"
        >
          <button
            type="button"
            class="rounded-control py-1 text-xs font-semibold text-action focus-visible:ring-2 focus-visible:ring-action focus-visible:outline-hidden"
            data-test="address-change-supplier"
            @click="supplierOpen = row.supplierId"
          >
            {{ $t('checkout.address.changeSupplier') }}
          </button>
          <button
            v-if="addresses.bySupplier[row.supplierId]"
            type="button"
            class="rounded-control py-1 text-xs font-semibold text-muted hover:text-ink focus-visible:ring-2 focus-visible:ring-action focus-visible:outline-hidden"
            data-test="address-reset-supplier"
            @click="resetSupplier(row.supplierId)"
          >
            {{ $t('checkout.address.resetSupplier') }}
          </button>
        </div>
      </li>
    </ul>

    <p
      v-if="changed"
      class="flex items-start gap-1.5 text-xs text-ink"
      data-test="address-cost-note"
    >
      <OIcon
        name="question"
        :size="14"
        class="mt-px shrink-0 text-warn"
        aria-hidden="true"
      />
      {{ $t('checkout.address.costNote') }}
    </p>

    <OAddressDialog
      v-model:open="allOpen"
      :title="$t('checkout.address.dialogAll')"
      :description="$t('checkout.address.dialogHint')"
      :initial="addresses.all ?? props.branchAddress"
      :errors="props.errorsAll"
      @save="setAll"
    />
    <OAddressDialog
      v-model:open="supplierDialog"
      :title="$t('checkout.address.dialogSupplier', { name: supplierName })"
      :description="$t('checkout.address.dialogHint')"
      :initial="supplierInitial"
      :errors="supplierOpen ? props.errorsBySupplier[supplierOpen] : undefined"
      @save="setSupplier"
    />
  </OCard>
</template>
