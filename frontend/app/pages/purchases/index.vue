<script setup lang="ts">
import type { CartSummary } from '~/utils/api-types-procurement'
import type { PurchaseSummary, SubOrderStatus } from '~/utils/api-types-purchases'
import { pluralForm } from '~/utils/catalog-view'
import { formatDate } from '~/utils/format'
import { confirmedOf, REQUEST_STATUS_ORDER, toViewStatus } from '~/utils/purchase-model'
import { toApiError } from '~/utils/api-client'

/**
 * Закупки (C-12, C-04; F-HIS-01, F-HIS-03). One task: return to a draft or to a past purchase.
 * History keeps the offers and the totals of the moment of calculation; a new price list never
 * rewrites it. «Повторить» creates a NEW draft with the need only — old prices, confirmations
 * and the delivery date are not carried over. Data: the real API (`GET …/purchases`, `GET …/carts`).
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
useHead({ title: () => t('purchasePages.list.title') })

const session = useSession()
const branchStore = useBranches()
const procurement = useProcurementApi()
const carts = useCarts()
const { handle } = useErrorHandling()
const { repeat, busy: repeating } = useRepeatPurchase()
const history = usePurchases()

const canEdit = computed(() => session.can('PURCHASES_EDIT'))

/* ---------------------------------------------------------------- filters */

const ALL = 'all'
const tab = ref('drafts')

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
  carts.load(true).catch(error => handle(error))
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

const sinceIso = computed(() => {
  if (history.filters.periodDays === null) {
    return null
  }
  const date = new Date()
  date.setDate(date.getDate() - history.filters.periodDays)
  return date.toISOString().slice(0, 10)
})

/** Drafts are the open needs; the branch and the period are the filters that make sense for them. */
const drafts = computed<CartSummary[]>(() =>
  carts.open.value.filter((draft) => {
    if (history.filters.branchId !== null && draft.branch?.id !== history.filters.branchId) {
      return false
    }
    return sinceIso.value === null || draft.updatedAt.slice(0, 10) >= sinceIso.value
  }))

const draftFilters = computed(() => history.filters.branchId !== null || history.filters.periodDays !== null)
const hasFilters = computed(() => (tab.value === 'purchases' ? history.hasFilters.value : draftFilters.value))

const activeChips = computed(() => {
  const chips: { id: string, label: string, reset: () => void }[] = []
  if (history.filters.branchId !== null) {
    chips.push({ id: 'branch', label: branchStore.items.value.find(branch => branch.id === history.filters.branchId)?.name ?? '', reset: () => {
      history.filters.branchId = null
    } })
  }
  if (tab.value === 'purchases' && history.filters.supplierId !== null) {
    chips.push({ id: 'supplier', label: suppliers.value.find(supplier => supplier.id === history.filters.supplierId)?.name ?? '', reset: () => {
      history.filters.supplierId = null
    } })
  }
  if (tab.value === 'purchases' && history.filters.status !== null) {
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

const tabs = computed(() => [
  { value: 'drafts', label: t('purchasePages.list.tabs.drafts'), count: drafts.value.length },
  { value: 'purchases', label: t('purchasePages.list.tabs.purchases'), count: history.totalElements.value },
])

/* ---------------------------------------------------------------- cards */

const draftSummary = (draft: CartSummary): string =>
  t(`purchasePages.list.draft.positions.${pluralForm(draft.itemsCount)}`, { count: draft.itemsCount })

const draftStatus = (draft: CartSummary): string =>
  draft.status === 'DRAFT' ? 'draft' : draft.status === 'CALCULATED' ? 'calculated' : 'recalculation_required'

const progress = (purchase: PurchaseSummary) => confirmedOf(purchase.statusCounts)
const visibleStatuses = (purchase: PurchaseSummary): SubOrderStatus[] =>
  REQUEST_STATUS_ORDER.filter(status => purchase.statusCounts[status] > 0)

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
      <template
        v-if="canEdit"
        #actions
      >
        <OButton
          to="/catalog"
          icon-left="plus"
          class="max-md:hidden"
        >
          {{ t('purchasePages.list.new') }}
        </OButton>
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
            v-if="tab === 'purchases'"
            v-model="supplierId"
            :options="supplierOptions"
            :label="t('purchasePages.list.filters.supplier')"
          />
          <OSelect
            v-if="tab === 'purchases'"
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

      <OTabs
        v-model="tab"
        :items="tabs"
        :label="t('purchasePages.list.tabs.label')"
      >
        <!-- drafts -->
        <template #panel-drafts>
          <OEmptyState
            v-if="drafts.length === 0 && hasFilters"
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
            v-else-if="drafts.length === 0"
            kind="no-data"
            icon="clipboard"
            :title="t('purchasePages.list.draft.emptyTitle')"
            :description="t('purchasePages.list.draft.emptyText')"
          >
            <template
              v-if="canEdit"
              #actions
            >
              <OButton
                to="/catalog"
                icon-left="search"
              >
                {{ t('purchasePages.list.draft.emptyAction') }}
              </OButton>
            </template>
          </OEmptyState>
          <ul
            v-else
            class="grid grid-cols-[minmax(0,1fr)] gap-4 @3xl:grid-cols-2"
          >
            <li
              v-for="draft in drafts"
              :key="draft.id"
              class="flex min-w-0"
            >
              <OCard
                as="article"
                class="w-full"
                :aria-labelledby="`draft-${draft.id}`"
              >
                <template #header>
                  <div class="min-w-0">
                    <h3
                      :id="`draft-${draft.id}`"
                      class="font-display text-base font-semibold wrap-break-word text-ink"
                    >
                      {{ draft.title ?? t('purchasePages.list.draft.untitled') }}
                    </h3>
                    <p class="mt-0.5 text-xs text-muted">
                      {{ t('purchasePages.list.draft.updated', { date: formatDate(draft.updatedAt) }) }}<template v-if="draft.branch">
                        · {{ draft.branch.name }}
                      </template>
                    </p>
                  </div>
                  <ODataStatus
                    kind="purchase"
                    :value="draftStatus(draft)"
                  />
                </template>
                <p class="text-sm font-semibold text-ink">
                  {{ draftSummary(draft) }}
                </p>
                <p v-if="draft.openItemsCount > 0">
                  <OBadge
                    tone="warn"
                    icon="alert"
                  >
                    {{ t('purchasePages.list.draft.open', { count: draft.openItemsCount }) }}
                  </OBadge>
                </p>
                <p
                  v-if="draft.status === 'RECALCULATION_REQUIRED'"
                  class="text-xs leading-relaxed text-warn"
                >
                  {{ t('purchasePages.list.draft.stale') }}
                </p>
                <template #footer>
                  <OButton
                    :to="`/carts/${draft.id}`"
                    :variant="canEdit ? 'primary' : 'secondary'"
                    icon-right="arrow"
                  >
                    {{ canEdit ? t('purchasePages.list.draft.continue') : t('purchasePages.list.draft.view') }}
                  </OButton>
                </template>
              </OCard>
            </li>
          </ul>
        </template>

        <!-- purchases -->
        <template #panel-purchases>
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
                <OCard
                  as="article"
                  class="w-full"
                  :aria-labelledby="`purchase-${purchase.id}`"
                >
                  <template #header>
                    <div class="min-w-0">
                      <h3
                        :id="`purchase-${purchase.id}`"
                        class="font-display text-base font-semibold wrap-break-word text-ink"
                      >
                        {{ t('purchasePages.list.card.title', { date: formatDate(purchase.createdAt) }) }}
                      </h3>
                      <p class="mt-0.5 text-xs text-muted">
                        {{ purchase.branch.name }}
                        <template v-if="purchase.desiredDeliveryDate">
                          · {{ t('purchasePages.list.card.delivery', { date: formatDate(`${purchase.desiredDeliveryDate}T12:00:00`) }) }}
                        </template>
                      </p>
                    </div>
                    <OBadge
                      v-if="purchase.needsRecalculation"
                      tone="warn"
                      icon="refresh"
                    >
                      {{ t('purchasePages.list.card.needsRecalculation') }}
                    </OBadge>
                  </template>

                  <p class="text-sm wrap-break-word text-ink">
                    <span class="text-xs font-semibold tracking-wide text-muted uppercase">{{ t('purchasePages.list.card.suppliers') }}</span>
                    <span class="block">{{ purchase.supplierNames.join(', ') }}</span>
                  </p>

                  <p class="flex flex-wrap items-baseline gap-x-2 text-sm">
                    <span class="text-muted">{{ purchase.total ? t('purchasePages.list.card.total') : t('money.knownTotal') }}:</span>
                    <OPrice
                      :value="purchase.total ?? purchase.totalKnown"
                      size="sm"
                    />
                    <OBadge
                      v-if="!purchase.total"
                      tone="warn"
                      icon="circlealert"
                      size="sm"
                    >
                      {{ t('money.unconfirmedTotal') }}
                    </OBadge>
                  </p>

                  <section class="flex flex-col gap-2">
                    <p class="text-sm font-semibold text-ink">
                      {{ t('purchasePages.list.card.confirmedOf', { confirmed: progress(purchase).confirmed, total: progress(purchase).total }) }}
                    </p>
                    <ul class="flex flex-wrap gap-x-4 gap-y-2">
                      <li
                        v-for="status in visibleStatuses(purchase)"
                        :key="status"
                        class="flex items-center gap-1.5"
                      >
                        <span class="font-display text-base font-semibold text-ink tabular-nums">{{ purchase.statusCounts[status] }}</span>
                        <ODataStatus
                          kind="request"
                          :value="toViewStatus(status)"
                          size="sm"
                        />
                      </li>
                    </ul>
                    <p class="text-xs leading-relaxed text-muted">
                      {{ t('purchasePages.list.card.note') }}
                    </p>
                  </section>

                  <template #footer>
                    <div class="flex flex-wrap items-center gap-2">
                      <OButton
                        :to="`/purchases/${purchase.id}`"
                        variant="secondary"
                        icon-right="arrow"
                      >
                        {{ t('purchasePages.list.openPurchase') }}
                      </OButton>
                      <OButton
                        v-if="canEdit"
                        variant="ghost"
                        icon-left="repeat"
                        :disabled="repeating"
                        :aria-label="t('purchasePages.list.card.repeatFor', { date: formatDate(purchase.createdAt) })"
                        @click="repeatFor(purchase.id)"
                      >
                        {{ t('purchasePages.repeat.button') }}
                      </OButton>
                    </div>
                    <p class="basis-full text-xs text-muted">
                      {{ t('purchasePages.list.card.repeatHint') }}
                    </p>
                  </template>
                </OCard>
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
        </template>
      </OTabs>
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
