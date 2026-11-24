<script setup lang="ts">
import type { SubOrderStatus } from '~/utils/api-types-purchases'
import { REQUEST_STATUS_ORDER, toViewStatus } from '~/utils/purchase-model'
import { toApiError } from '~/utils/api-client'

/**
 * Закупки (C-12, C-04; F-HIS-01, F-HIS-03, D-33). One task: return to a past purchase. History keeps the
 * offers and the totals of the moment of checkout; a new price list never rewrites it. «Повторить»
 * puts the lines into the cart at CURRENT prices — old prices and confirmations are not carried over.
 * The open cart lives in /cart, not here. Data: the real API (`GET …/purchases`).
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
useHead({ title: () => t('purchasePages.list.title') })

const session = useSession()
const branchStore = useBranches()
const procurement = useProcurementApi()
const { handle } = useErrorHandling()
const { repeat, busy: repeating } = useRepeatPurchase()
const history = usePurchases()

const canEdit = computed(() => session.can('PURCHASES_EDIT'))

/* ---------------------------------------------------------------- filters */

const ALL = 'all'

const suppliers = ref<{ id: string, name: string }[]>([])

onMounted(() => {
  branchStore.load().catch(error => handle(error))
  procurement.listSuppliers()
    .then((page) => {
      suppliers.value = page.items.map(item => ({ id: item.supplier.id, name: item.supplier.name }))
    })
    .catch(() => {
      suppliers.value = []
    })
})

const branchOptions = computed(() => [
  { value: ALL, label: t('purchasePages.list.filters.branchAll') },
  ...branchStore.active.value.map(branch => ({ value: branch.id, label: branch.name })),
])
const supplierOptions = computed(() => [
  { value: ALL, label: t('purchasePages.list.filters.supplierAll') },
  ...suppliers.value.map(supplier => ({ value: supplier.id, label: supplier.name })),
])
const statusOptions = computed(() => [
  { value: ALL, label: t('purchasePages.list.filters.statusAll') },
  ...REQUEST_STATUS_ORDER.map(status => ({ value: status, label: t(`status.request.${toViewStatus(status)}`) })),
])
const periodOptions = computed(() => [
  { value: ALL, label: t('purchasePages.list.filters.periodAll') },
  { value: '7', label: t('purchasePages.list.filters.period7') },
  { value: '30', label: t('purchasePages.list.filters.period30') },
])

// The selects work with a string; «all» is `null` in the filters of the API.
const branchId = computed<string>({
  get: () => history.filters.branchId ?? ALL,
  set: (value) => {
    history.filters.branchId = value === ALL ? null : value
  },
})
const supplierId = computed<string>({
  get: () => history.filters.supplierId ?? ALL,
  set: (value) => {
    history.filters.supplierId = value === ALL ? null : value
  },
})
const statusFilter = computed<string>({
  get: () => history.filters.status ?? ALL,
  set: (value) => {
    history.filters.status = value === ALL ? null : value as SubOrderStatus
  },
})
const period = computed<string>({
  get: () => (history.filters.periodDays === null ? ALL : String(history.filters.periodDays)),
  set: (value) => {
    history.filters.periodDays = value === ALL ? null : Number(value)
  },
})

const hasFilters = computed(() => history.hasFilters.value)

const activeChips = computed(() => {
  const chips: { id: string, label: string, reset: () => void }[] = []
  if (history.filters.branchId !== null) {
    chips.push({ id: 'branch', label: branchStore.items.value.find(branch => branch.id === history.filters.branchId)?.name ?? '', reset: () => {
      history.filters.branchId = null
    } })
  }
  if (history.filters.supplierId !== null) {
    chips.push({ id: 'supplier', label: suppliers.value.find(supplier => supplier.id === history.filters.supplierId)?.name ?? '', reset: () => {
      history.filters.supplierId = null
    } })
  }
  if (history.filters.status !== null) {
    chips.push({ id: 'status', label: t(`status.request.${toViewStatus(history.filters.status)}`), reset: () => {
      history.filters.status = null
    } })
  }
  if (history.filters.periodDays !== null) {
    chips.push({ id: 'period', label: t(`purchasePages.list.filters.period${history.filters.periodDays}`), reset: () => {
      history.filters.periodDays = null
    } })
  }
  return chips
})

/* ---------------------------------------------------------------- cards */

const listError = computed(() => (history.error.value ? toApiError(history.error.value) : null))

// Returned so that the button shows its own loading state until the repeat settles.
const repeatFor = (id: string): Promise<void> => repeat(id)
</script>

<template>
  <div>
    <OPageHeader
      :title="t('purchasePages.list.heading')"
      :description="t('purchasePages.list.description')"
    >
      <template #actions>
        <div class="flex flex-wrap items-center gap-2">
          <OButton
            to="/purchases/insights"
            variant="secondary"
            icon-left="clock"
          >
            {{ t('purchasePages.list.insightsLink') }}
          </OButton>
          <OButton
            v-if="canEdit"
            to="/catalog"
            icon-left="plus"
            class="max-md:hidden"
          >
            {{ t('purchasePages.list.new') }}
          </OButton>
        </div>
      </template>
    </OPageHeader>

    <!-- loading -->
    <div
      v-if="history.pending.value && history.items.value.length === 0 && !listError"
      class="flex flex-col gap-4"
      aria-busy="true"
    >
      <p
        class="sr-only"
        role="status"
      >
        {{ t('common.loading') }}
      </p>
      <OSkeleton
        shape="block"
        height="3rem"
      />
      <OSkeleton
        shape="block"
        height="11rem"
      />
      <OSkeleton
        shape="block"
        height="11rem"
      />
    </div>

    <!-- error -->
    <OAlert
      v-else-if="listError"
      tone="error"
      :title="t('purchasePages.list.error.title')"
    >
      {{ t('purchasePages.list.error.text') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="history.refresh()"
        >
          {{ t('purchasePages.retry') }}
        </OButton>
      </template>
    </OAlert>

    <div
      v-else
      class="flex flex-col gap-6"
    >
      <OPrivacyNote variant="purchase" />

      <!-- filters -->
      <section
        class="flex flex-col gap-3"
        :aria-label="t('purchasePages.list.filters.title')"
      >
        <div
          class="grid grid-cols-[minmax(0,1fr)] gap-3 @3xl:grid-cols-4"
        >
          <OSelect
            v-model="branchId"
            :options="branchOptions"
            :label="t('purchasePages.list.filters.branch')"
          />
          <OSelect
            v-model="supplierId"
            :options="supplierOptions"
            :label="t('purchasePages.list.filters.supplier')"
          />
          <OSelect
            v-model="statusFilter"
            :options="statusOptions"
            :label="t('purchasePages.list.filters.status')"
          />
          <OSelect
            v-model="period"
            :options="periodOptions"
            :label="t('purchasePages.list.filters.period')"
          />
        </div>
        <div
          v-if="activeChips.length > 0"
          class="flex flex-wrap items-center gap-2"
        >
          <OChip
            v-for="chip in activeChips"
            :key="chip.id"
            removable
            :remove-label="t('purchasePages.list.filters.remove', { name: chip.label })"
            @remove="chip.reset"
          >
            {{ chip.label }}
          </OChip>
          <OButton
            variant="ghost"
            size="sm"
            @click="history.reset"
          >
            {{ t('purchasePages.list.filters.reset') }}
          </OButton>
        </div>
      </section>

      <section
        data-tour="purchase-history"
      >
        <OEmptyState
          v-if="history.items.value.length === 0 && hasFilters"
          kind="nothing-found"
          :title="t('purchasePages.list.nothingFound.title')"
          :description="t('purchasePages.list.nothingFound.text')"
        >
          <template #actions>
            <OButton
              variant="secondary"
              @click="history.reset"
            >
              {{ t('purchasePages.list.filters.reset') }}
            </OButton>
          </template>
        </OEmptyState>
        <OEmptyState
          v-else-if="history.items.value.length === 0"
          kind="no-data"
          icon="clipboard"
          :title="t('purchasePages.list.empty.title')"
          :description="t('purchasePages.list.empty.text')"
        >
          <template
            v-if="canEdit"
            #actions
          >
            <OButton
              to="/catalog"
              icon-left="search"
            >
              {{ t('purchasePages.list.empty.action') }}
            </OButton>
          </template>
        </OEmptyState>
        <template v-else>
          <ul
            class="grid grid-cols-[minmax(0,1fr)] gap-4 @3xl:grid-cols-2"
            :aria-busy="history.pending.value"
          >
            <li
              v-for="purchase in history.items.value"
              :key="purchase.id"
              class="flex min-w-0"
            >
              <OPurchaseCard
                :purchase="purchase"
                :can-edit="canEdit"
                :repeating="repeating"
                @repeat="repeatFor(purchase.id)"
              />
            </li>
          </ul>
          <OPagination
            v-if="history.totalElements.value > PURCHASES_PAGE_SIZE"
            class="mt-6"
            :page="history.page.value"
            :size="PURCHASES_PAGE_SIZE"
            :total-elements="history.totalElements.value"
            @update:page="history.page.value = $event"
          />
        </template>
      </section>
    </div>

    <OMobileAction v-if="canEdit">
      <OButton
        to="/catalog"
        block
        icon-left="plus"
      >
        {{ t('purchasePages.list.new') }}
      </OButton>
    </OMobileAction>
  </div>
</template>
