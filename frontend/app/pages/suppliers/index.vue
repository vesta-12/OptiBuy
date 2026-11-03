<script setup lang="ts">
import { useDebounceFn } from '@vueuse/core'
import { demoCategories, demoSuppliers, type DemoSupplier } from '~/mocks/catalog'
import { coverageBadge, deliveryForBranch, useDemoMySuppliers } from '~/mocks/discovery'
import { useDemoSession } from '~/mocks/session'
import { useDemoViewState } from '~/mocks/state'
import { pluralForm } from '~/utils/catalog-view'
import type { SelectOption } from '~/utils/forms'

/**
 * Supplier catalog (F-CAT-05; C-09, C-05). One job: pick whom to look at. Each card shows the
 * supplier's facts as they are — unknown minimum or delivery stays unknown — and whether it delivers
 * to the zone of the CURRENT branch. «Мой поставщик» is the cafe's own choice, not a rating:
 * OptiBuy has no stars, reviews or «Надёжный» badge. `?state=empty|loading|error` preview other states.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const { can, currentBranch } = useDemoSession()
const { isMine } = useDemoMySuppliers()
const viewState = useDemoViewState()

useHead({ title: () => t('catalogPages.suppliers.meta.title') })

const branchZone = computed(() => currentBranch.value?.zone ?? null)
const zoneKnown = computed(() => branchZone.value !== null)

/* ------------------------------------------------------------ filters (URL is the source of truth) */

const queryString = (key: string): string => {
  const value = route.query[key]
  return typeof value === 'string' ? value : ''
}

const searchQuery = computed(() => queryString('q').trim())
const categoryId = computed(() => {
  const id = queryString('category')
  return demoCategories.some(category => category.id === id) ? id : null
})
const segment = computed<'all' | 'mine'>(() => (queryString('mine') === '1' ? 'mine' : 'all'))
const inZone = computed(() => queryString('zone') === '1' && zoneKnown.value)

type FilterPatch = Partial<{ q: string, category: string | null, mine: boolean, zone: boolean }>

const updateFilters = (patch: FilterPatch) => {
  const changes: Record<string, string | null | undefined> = {}
  if ('q' in patch) {
    changes.q = patch.q?.trim()
  }
  if ('category' in patch) {
    changes.category = patch.category
  }
  if ('mine' in patch) {
    changes.mine = patch.mine ? '1' : null
  }
  if ('zone' in patch) {
    changes.zone = patch.zone ? '1' : null
  }
  // Empty values leave the URL, other parameters (state, …) stay.
  const query = Object.fromEntries(
    Object.entries({ ...route.query, ...changes }).filter(([, value]) => value !== null && value !== undefined && value !== ''),
  )
  return router.replace({ query })
}

const searchText = ref(searchQuery.value)
watch(searchQuery, (value) => {
  if (value !== searchText.value.trim()) {
    searchText.value = value
  }
})
const pushSearch = useDebounceFn((value: string) => updateFilters({ q: value }), 300)
const onSearchInput = (value: string | number | null) => {
  searchText.value = value === null ? '' : String(value)
  pushSearch(searchText.value)
}

const resetSearch = () => {
  searchText.value = ''
  return updateFilters({ q: '' })
}

const resetFilters = () => {
  searchText.value = ''
  return updateFilters({ q: '', category: null, mine: false, zone: false })
}

const categoryOptions: SelectOption[] = demoCategories.map(category => ({ value: category.id, label: category.name }))
const segmentOptions = computed(() => [
  { value: 'all', label: t('catalogPages.suppliers.segment.all') },
  { value: 'mine', label: t('catalogPages.suppliers.segment.mine') },
])
const onSegmentChange = (value: string) => updateFilters({ mine: value === 'mine' })

/* ------------------------------------------------------------ results */

const normalize = (value: string): string => value.toLocaleLowerCase('ru').replaceAll('ё', 'е')
const searchIndex = new Map(demoSuppliers.map(supplier => [
  supplier.id,
  normalize([supplier.name, supplier.description, supplier.deliveryZone, ...(supplier.categories ?? [])].filter(Boolean).join(' ')),
]))

const results = computed<DemoSupplier[]>(() => {
  if (viewState.value === 'empty') {
    return []
  }
  const tokens = normalize(searchQuery.value).split(/\s+/).filter(Boolean)
  const categoryName = demoCategories.find(category => category.id === categoryId.value)?.name
  return demoSuppliers
    .filter((supplier) => {
      if (segment.value === 'mine' && !isMine(supplier.id)) {
        return false
      }
      if (categoryName && !supplier.categories?.includes(categoryName)) {
        return false
      }
      if (tokens.length && !tokens.every(token => searchIndex.get(supplier.id)?.includes(token))) {
        return false
      }
      return !inZone.value || deliveryForBranch(supplier.id, branchZone.value).coverage === 'YES'
    })
    .sort((a, b) => a.name.localeCompare(b.name, 'ru'))
})

const cards = computed(() => results.value.map(supplier => ({
  supplier,
  coverage: coverageBadge(deliveryForBranch(supplier.id, branchZone.value).coverage, branchZone.value),
})))

const activeFilters = computed(() => {
  const list: { id: string, label: string, remove: () => unknown }[] = []
  if (searchQuery.value) {
    list.push({ id: 'q', label: t('catalogPages.catalog.chips.query', { query: searchQuery.value }), remove: () => resetSearch() })
  }
  const category = demoCategories.find(item => item.id === categoryId.value)
  if (category) {
    list.push({ id: 'category', label: category.name, remove: () => updateFilters({ category: null }) })
  }
  if (inZone.value) {
    list.push({ id: 'zone', label: t('catalogPages.suppliers.filters.zone'), remove: () => updateFilters({ zone: false }) })
  }
  if (segment.value === 'mine') {
    list.push({ id: 'mine', label: t('catalogPages.suppliers.segment.mine'), remove: () => updateFilters({ mine: false }) })
  }
  return list
})

const retry = () => navigateTo({ path: route.path, query: {} })
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('catalogPages.suppliers.title')"
      :description="$t('catalogPages.suppliers.lead')"
    />

    <!-- error -->
    <OAlert
      v-if="viewState === 'error'"
      tone="error"
      :title="$t('catalogPages.suppliers.error.title')"
    >
      {{ $t('catalogPages.suppliers.error.description') }}
      <template #actions>
        <OButton
          size="sm"
          variant="secondary"
          icon-left="refresh"
          @click="retry"
        >
          {{ $t('catalogPages.catalog.error.retry') }}
        </OButton>
      </template>
    </OAlert>

    <div
      v-else
      class="flex flex-col gap-5"
    >
      <!-- zone of the current branch: coverage below is counted for it -->
      <OAlert
        v-if="currentBranch && !zoneKnown"
        tone="warn"
        :title="$t('catalogPages.suppliers.zoneUnknown.title')"
      >
        {{ $t('catalogPages.suppliers.zoneUnknown.description', { branch: currentBranch.name }) }}
        <template
          v-if="can('BRANCHES_MANAGE')"
          #actions
        >
          <OButton
            to="/org/branches"
            size="sm"
            variant="secondary"
            icon-right="arrow"
          >
            {{ $t('catalogPages.suppliers.zoneUnknown.cta') }}
          </OButton>
        </template>
      </OAlert>
      <p
        v-else-if="currentBranch"
        class="flex items-center gap-2 text-sm text-muted"
      >
        <OIcon
          name="pin"
          :size="16"
          class="text-action"
        />
        {{ $t('catalogPages.suppliers.branchLine', { branch: currentBranch.name, zone: branchZone }) }}
      </p>

      <OCard
        as="section"
        padding="sm"
        :aria-label="$t('catalogPages.suppliers.filters.label')"
      >
        <div class="flex flex-col gap-3 @3xl:flex-row @3xl:items-center">
          <form
            role="search"
            class="min-w-0 flex-1"
            @submit.prevent="updateFilters({ q: searchText })"
          >
            <OInput
              :model-value="searchText"
              type="search"
              icon-left="search"
              :label="$t('catalogPages.suppliers.search.label')"
              :placeholder="$t('catalogPages.suppliers.search.placeholder')"
              class="[&_label]:sr-only"
              @update:model-value="onSearchInput"
            />
          </form>
          <OSelect
            :model-value="categoryId"
            :options="categoryOptions"
            :label="$t('catalogPages.suppliers.filters.category')"
            :placeholder="$t('catalogPages.suppliers.filters.categoryAll')"
            class="w-full @3xl:w-60 @3xl:shrink-0 [&_label]:sr-only"
            @update:model-value="updateFilters({ category: $event })"
          />
        </div>
        <div class="flex flex-wrap items-start justify-between gap-x-6 gap-y-3">
          <OSegmented
            :model-value="segment"
            :options="segmentOptions"
            :label="$t('catalogPages.suppliers.segment.label')"
            @update:model-value="onSegmentChange"
          />
          <OSwitch
            :model-value="inZone"
            :label="$t('catalogPages.suppliers.filters.zone')"
            :description="zoneKnown ? $t('catalogPages.suppliers.filters.zoneHint', { zone: branchZone }) : $t('catalogPages.catalog.filters.zoneUnknown')"
            :disabled="!zoneKnown"
            class="max-w-md gap-3"
            @update:model-value="updateFilters({ zone: $event })"
          />
        </div>
      </OCard>

      <div class="flex flex-wrap items-center gap-2">
        <p
          class="text-sm text-muted"
          aria-live="polite"
        >
          <span class="font-semibold text-ink">{{ viewState === 'loading' ? '…' : $t(`catalogPages.suppliers.count.${pluralForm(results.length)}`, { count: results.length }) }}</span>
        </p>
        <OChip
          v-for="filter in activeFilters"
          :key="filter.id"
          removable
          :remove-label="$t('catalogPages.catalog.chips.remove', { filter: filter.label })"
          @remove="filter.remove()"
        >
          {{ filter.label }}
        </OChip>
        <OButton
          v-if="activeFilters.length"
          variant="ghost"
          size="sm"
          icon-left="refresh"
          @click="resetFilters"
        >
          {{ $t('catalogPages.catalog.reset') }}
        </OButton>
      </div>

      <!-- loading -->
      <div
        v-if="viewState === 'loading'"
        aria-busy="true"
      >
        <p
          class="sr-only"
          role="status"
        >
          {{ $t('common.loading') }}
        </p>
        <div class="grid grid-cols-1 gap-4 @3xl:grid-cols-2 @6xl:grid-cols-3">
          <OSkeleton
            v-for="n in 3"
            :key="n"
            shape="block"
            height="22rem"
          />
        </div>
      </div>

      <!-- no suppliers at all -->
      <OCard
        v-else-if="viewState === 'empty'"
        padding="lg"
      >
        <OEmptyState
          kind="no-data"
          icon="store"
          :title="$t('catalogPages.suppliers.empty.title')"
          :description="$t('catalogPages.suppliers.empty.description')"
        >
          <template
            v-if="can('SUPPLIERS_MANAGE')"
            #actions
          >
            <OButton
              to="/my-suppliers"
              icon-right="arrow"
            >
              {{ $t('catalogPages.suppliers.empty.cta') }}
            </OButton>
          </template>
        </OEmptyState>
      </OCard>

      <!-- filters found nothing -->
      <OCard
        v-else-if="results.length === 0"
        padding="lg"
      >
        <OEmptyState
          kind="nothing-found"
          icon="store"
          :title="$t('catalogPages.suppliers.notFound.title')"
          :description="$t('catalogPages.suppliers.notFound.description')"
        >
          <template #actions>
            <OButton
              icon-left="refresh"
              @click="resetFilters"
            >
              {{ $t('catalogPages.catalog.reset') }}
            </OButton>
          </template>
        </OEmptyState>
      </OCard>

      <section
        v-else
        aria-labelledby="suppliers-results-title"
      >
        <h2
          id="suppliers-results-title"
          class="sr-only"
        >
          {{ $t('catalogPages.suppliers.resultsTitle') }}
        </h2>
        <ul class="grid grid-cols-1 gap-4 @3xl:grid-cols-2 @6xl:grid-cols-3">
          <li
            v-for="card in cards"
            :key="card.supplier.id"
            class="flex min-w-0 flex-col gap-2"
          >
            <p>
              <OBadge
                :tone="card.coverage.tone"
                :icon="card.coverage.icon"
              >
                {{ $t(`catalogPages.coverage.${card.coverage.key}`) }}
              </OBadge>
            </p>
            <OSupplierCard
              :supplier="card.supplier"
              :mine="isMine(card.supplier.id)"
              heading-tag="h3"
              class="flex-1"
              @open="navigateTo(`/suppliers/${card.supplier.id}`)"
            />
          </li>
        </ul>
      </section>

      <p class="flex items-start gap-2 rounded-component bg-mint p-3.5 text-sm leading-relaxed text-ink">
        <OIcon
          name="info"
          :size="18"
          class="mt-0.5 text-action"
        />
        <span>{{ $t('catalogPages.suppliers.note') }}</span>
      </p>
    </div>
  </div>
</template>
