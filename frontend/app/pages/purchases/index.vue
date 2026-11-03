<script setup lang="ts">
import { useDemoCart } from '~/mocks/cart'
import { demoSuppliers } from '~/mocks/catalog'
import {
  DEMO_TODAY,
  REQUEST_STATUS_ORDER,
  startDraftFromPurchase,
  toHistoryEntry,
  usePurchases,
  type DemoPurchase,
} from '~/mocks/procurement'
import { demoBranches, useDemoSession } from '~/mocks/session'
import { useDemoViewState } from '~/mocks/state'
import { pluralForm } from '~/utils/catalog-view'
import { formatDate } from '~/utils/format'

/**
 * Закупки (C-12, C-04; F-HIS-01, F-HIS-03). One task: return to a draft or to a past purchase.
 * History keeps the offers and the totals of the moment of calculation; a new price list never
 * rewrites it. «Повторить» creates a NEW draft with the need only — old prices, confirmations
 * and the delivery date are not carried over.
 * MOCKUP: data comes from `~/mocks/procurement` and the demo draft in `~/mocks/cart`.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
useHead({ title: () => t('purchasePages.list.title') })

const route = useRoute()
const router = useRouter()
const { toast } = useToast()
const session = useDemoSession()
const viewState = useDemoViewState()
const cartApi = useDemoCart()
const { cart } = cartApi
const { purchases } = usePurchases()

const canEdit = computed(() => session.can('PURCHASES_EDIT'))

/* ---------------------------------------------------------------- filters */

const tab = ref('drafts')
const branchId = ref<string | null>('all')
const supplierId = ref<string | null>('all')
const statusFilter = ref<string | null>('all')
const period = ref<string | null>('all')

const branchOptions = computed(() => [
  { value: 'all', label: t('purchasePages.list.filters.branchAll') },
  ...demoBranches.map(branch => ({ value: branch.id, label: branch.name })),
])
const supplierOptions = computed(() => [
  { value: 'all', label: t('purchasePages.list.filters.supplierAll') },
  ...demoSuppliers.map(supplier => ({ value: supplier.id, label: supplier.name })),
])
const statusOptions = computed(() => [
  { value: 'all', label: t('purchasePages.list.filters.statusAll') },
  ...REQUEST_STATUS_ORDER.map(status => ({ value: status, label: t(`status.request.${status}`) })),
])
const periodOptions = computed(() => [
  { value: 'all', label: t('purchasePages.list.filters.periodAll') },
  { value: '7', label: t('purchasePages.list.filters.period7') },
  { value: '30', label: t('purchasePages.list.filters.period30') },
])

const since = computed(() => {
  if (period.value === null || period.value === 'all') {
    return null
  }
  const date = new Date(`${DEMO_TODAY}T12:00:00Z`)
  date.setUTCDate(date.getUTCDate() - Number(period.value))
  return date.toISOString().slice(0, 10)
})

const isActive = (value: string | null): boolean => value !== null && value !== 'all'

const matchesPurchase = (purchase: DemoPurchase): boolean => {
  if (isActive(branchId.value) && purchase.branch.id !== branchId.value) {
    return false
  }
  if (isActive(supplierId.value) && !purchase.subOrders.some(sub => sub.supplierId === supplierId.value)) {
    return false
  }
  if (isActive(statusFilter.value) && !purchase.subOrders.some(sub => sub.status === statusFilter.value)) {
    return false
  }
  return since.value === null || purchase.createdAt.slice(0, 10) >= since.value
}

const filteredPurchases = computed(() =>
  viewState.value === 'empty' ? [] : purchases.value.filter(matchesPurchase))

/** The one demo draft; it belongs to the branch chosen in the header. */
type Draft = {
  id: string
  title: string
  status: typeof cart.value.status
  positions: number
  open: number
  summary: string
  branchName: string
  updatedAt: string
}

const drafts = computed<Draft[]>(() => {
  if (viewState.value === 'empty') {
    return []
  }
  const branch = session.currentBranch.value
  const draft: Draft = {
    id: cart.value.id,
    title: cart.value.title,
    status: cart.value.status,
    positions: cart.value.items.length,
    open: cart.value.items.filter(item => item.productId === null).length,
    summary: cart.value.items.map(item => item.name).join(', '),
    branchName: branch?.name ?? '',
    updatedAt: cart.value.updatedAt,
  }
  const branchMatches = !isActive(branchId.value) || branch?.id === branchId.value
  const periodMatches = since.value === null || draft.updatedAt.slice(0, 10) >= since.value
  return branchMatches && periodMatches ? [draft] : []
})

const hasFilters = computed(() =>
  tab.value === 'purchases'
    ? [branchId, supplierId, statusFilter, period].some(filter => isActive(filter.value))
    : [branchId, period].some(filter => isActive(filter.value)))

const resetBranch = () => {
  branchId.value = 'all'
}
const resetSupplier = () => {
  supplierId.value = 'all'
}
const resetStatus = () => {
  statusFilter.value = 'all'
}
const resetPeriod = () => {
  period.value = 'all'
}

const activeChips = computed(() => {
  const chips: { id: string, label: string, reset: () => void }[] = []
  if (isActive(branchId.value)) {
    chips.push({ id: 'branch', label: demoBranches.find(branch => branch.id === branchId.value)?.name ?? '', reset: resetBranch })
  }
  if (tab.value === 'purchases' && isActive(supplierId.value)) {
    chips.push({ id: 'supplier', label: demoSuppliers.find(supplier => supplier.id === supplierId.value)?.name ?? '', reset: resetSupplier })
  }
  if (tab.value === 'purchases' && isActive(statusFilter.value)) {
    chips.push({ id: 'status', label: t(`status.request.${statusFilter.value}`), reset: resetStatus })
  }
  if (isActive(period.value)) {
    chips.push({ id: 'period', label: t(`purchasePages.list.filters.period${period.value}`), reset: resetPeriod })
  }
  return chips
})

const resetFilters = () => {
  branchId.value = 'all'
  supplierId.value = 'all'
  statusFilter.value = 'all'
  period.value = 'all'
}

const tabs = computed(() => [
  { value: 'drafts', label: t('purchasePages.list.tabs.drafts'), count: drafts.value.length },
  { value: 'purchases', label: t('purchasePages.list.tabs.purchases'), count: filteredPurchases.value.length },
])

/* ---------------------------------------------------------------- actions */

const repeat = (id: string) => {
  const purchase = purchases.value.find(item => item.id === id)
  if (!purchase) {
    return
  }
  if (!canEdit.value) {
    toast({ title: t('purchasePages.list.repeatDenied'), tone: 'warn' })
    return
  }
  startDraftFromPurchase(cartApi, purchase, t('purchasePages.repeat.title', { title: purchase.title }))
  toast({ title: t('purchasePages.repeat.done'), description: t('purchasePages.repeat.doneHint'), tone: 'success' })
  router.push(`/carts/${cart.value.id}`)
}

const draftSummary = (draft: Draft): string =>
  t(`purchasePages.list.draft.positions.${pluralForm(draft.positions)}`, { count: draft.positions })

const retry = () => router.replace({ query: { ...route.query, state: undefined } })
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
      v-if="viewState === 'loading'"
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
      v-else-if="viewState === 'error'"
      tone="error"
      :title="t('purchasePages.list.error.title')"
    >
      {{ t('purchasePages.list.error.text') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="retry"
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
            @click="resetFilters"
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
                @click="resetFilters"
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
                      {{ draft.title }}
                    </h3>
                    <p class="mt-0.5 text-xs text-muted">
                      {{ t('purchasePages.list.draft.updated', { date: formatDate(draft.updatedAt) }) }} · {{ draft.branchName }}
                    </p>
                  </div>
                  <ODataStatus
                    kind="purchase"
                    :value="draft.status"
                  />
                </template>
                <p class="text-sm text-ink">
                  <span class="font-semibold">{{ draftSummary(draft) }}</span>
                  <span
                    v-if="draft.summary"
                    class="block text-muted wrap-break-word"
                  >{{ draft.summary }}</span>
                </p>
                <p v-if="draft.open > 0">
                  <OBadge
                    tone="warn"
                    icon="alert"
                  >
                    {{ t('purchasePages.list.draft.open', { count: draft.open }) }}
                  </OBadge>
                </p>
                <p
                  v-if="draft.status === 'recalculation_required'"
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
                    {{ canEdit ? t('purchasePages.list.draft.continue') : t('purchasePages.list.draft.open') }}
                  </OButton>
                </template>
              </OCard>
            </li>
          </ul>
        </template>

        <!-- purchases -->
        <template #panel-purchases>
          <OEmptyState
            v-if="filteredPurchases.length === 0 && hasFilters"
            kind="nothing-found"
            :title="t('purchasePages.list.nothingFound.title')"
            :description="t('purchasePages.list.nothingFound.text')"
          >
            <template #actions>
              <OButton
                variant="secondary"
                @click="resetFilters"
              >
                {{ t('purchasePages.list.filters.reset') }}
              </OButton>
            </template>
          </OEmptyState>
          <OEmptyState
            v-else-if="filteredPurchases.length === 0"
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
          <ul
            v-else
            class="grid grid-cols-[minmax(0,1fr)] gap-4 @3xl:grid-cols-2"
          >
            <li
              v-for="purchase in filteredPurchases"
              :key="purchase.id"
              class="flex min-w-0 flex-col gap-2"
            >
              <OHistoryItem
                :entry="toHistoryEntry(purchase)"
                class="flex-1"
                @repeat="repeat"
              />
              <div class="flex flex-wrap items-center gap-x-3 gap-y-1">
                <OButton
                  variant="ghost"
                  size="sm"
                  :to="`/purchases/${purchase.id}`"
                  icon-right="arrow"
                >
                  {{ t('purchasePages.list.openPurchase') }}
                </OButton>
                <span class="text-xs text-muted">{{ purchase.branch.name }}</span>
              </div>
            </li>
          </ul>
        </template>
      </OTabs>
    </div>

    <OMobileAction v-if="canEdit && viewState === 'ready'">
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
