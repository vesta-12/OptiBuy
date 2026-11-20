<script setup lang="ts">
import { useDebounceFn } from '@vueuse/core'
import { mergeQuery } from '~/utils/catalog-api'
import { pluralForm } from '~/utils/catalog-view'
import type { SupplierMark } from '~/utils/api-types-relationships'
import { formatDate } from '~/utils/format'

/**
 * Supplier catalog (F-CAT-05; C-09, C-05) on the real API. One job: pick whom to look at.
 * Shows only facts the API gives: categories, number of offers, delivery-zone coverage of the current
 * branch, date of the data. «Подтверждён» means the supplier's right to manage the profile is
 * confirmed — not quality. No stars, reviews or «Надёжный». Filters live in the URL.
 */
definePageMeta({ layout: 'cafe' })

const PAGE_SIZE = 12

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const scope = useCatalogScope()
const categories = useCategories()
const marks = useSupplierMarks()

useHead({ title: () => t('catalogPages.suppliers.meta.title') })

const text = (value: unknown): string | null => (typeof value === 'string' && value !== '' ? value : null)
const q = computed(() => text(route.query.q) ?? '')
const categoryId = computed(() => text(route.query.category))
const onlyMine = computed(() => route.query.mine === '1')
const verifiedOnly = computed(() => route.query.verified === '1')
const page = computed(() => Math.max(0, Number.parseInt(text(route.query.page) ?? '0', 10) || 0))

const suppliers = useCatalogSuppliers(() => ({
  q: q.value,
  categoryId: categoryId.value,
  onlyMySuppliers: onlyMine.value,
  verifiedOnly: verifiedOnly.value,
  sort: 'name',
  page: page.value,
  size: PAGE_SIZE,
}))

const update = (patch: Record<string, string | null>, mode: 'push' | 'replace' = 'push'): void => {
  const next = mergeQuery(route.query, patch)
  void (mode === 'push' ? router.push({ query: next }) : router.replace({ query: next }))
}

const searchText = ref(q.value)
watch(q, (value) => {
  searchText.value = value
})
const pushSearch = useDebounceFn((value: string) => update({ q: value.trim() || null }, 'replace'), 350)
const onSearchInput = (value: string | number | null): void => {
  searchText.value = value === null ? '' : String(value)
  void pushSearch(searchText.value)
}

const hasFilters = computed(() => Boolean(q.value || categoryId.value || onlyMine.value || verifiedOnly.value))
const reset = (): void => {
  searchText.value = ''
  void router.push({ query: {} })
}

/** A change of a mark: «только мои» must drop a supplier that is no longer mine, and a hidden one leaves the list. */
const setMark = async (supplierId: string, mark: SupplierMark | null): Promise<void> => {
  const done = mark ? await marks.mark(supplierId, mark) : await marks.clear(supplierId)
  if (done && (onlyMine.value || mark === 'BLOCKED')) {
    void suppliers.refresh()
  }
}

/** «Только мои поставщики» is on and the cafe has none yet: the empty list is explained, not shown as «ничего не найдено». */
const noMineYet = computed(() => onlyMine.value && marks.hasNoMine.value)

const items = computed(() => suppliers.data.value?.items ?? [])
const total = computed(() => suppliers.data.value?.totalElements ?? 0)
const state = computed<'loading' | 'error' | 'empty' | 'ready'>(() => {
  if (suppliers.pending.value) {
    return 'loading'
  }
  if (suppliers.error.value) {
    return 'error'
  }
  return items.value.length === 0 ? 'empty' : 'ready'
})
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('catalogPages.suppliers.title')"
      :description="$t('catalogPages.suppliers.lead')"
    />

    <div class="flex flex-col gap-5">
      <OCard
        as="section"
        padding="sm"
        :aria-label="$t('catalogPages.suppliers.filters.label')"
      >
        <form
          role="search"
          @submit.prevent="update({ q: searchText.trim() || null }, 'replace')"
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
        <div class="flex flex-wrap items-start gap-x-6 gap-y-3">
          <OSwitch
            :model-value="onlyMine"
            :label="$t('catalogPages.suppliers.filters.mine')"
            class="gap-3"
            @update:model-value="update({ mine: $event ? '1' : null })"
          />
          <OSwitch
            :model-value="verifiedOnly"
            :label="$t('catalogPages.suppliers.filters.verified')"
            :description="$t('catalogPages.suppliers.filters.verifiedHint')"
            class="max-w-md gap-3"
            @update:model-value="update({ verified: $event ? '1' : null })"
          />
        </div>
      </OCard>

      <nav
        :aria-label="$t('catalogPages.catalog.categories')"
        class="-mx-4 @3xl:mx-0"
      >
        <ul class="flex gap-2 overflow-x-auto px-4 pe-12 pb-1 [mask-image:linear-gradient(to_right,black_calc(100%-3rem),transparent)] @3xl:flex-wrap @3xl:overflow-visible @3xl:px-0 @3xl:pe-0 @3xl:[mask-image:none]">
          <li class="shrink-0">
            <OChip
              icon="grid"
              :pressed="categoryId === null"
              @update:pressed="update({ category: null })"
            >
              {{ $t('catalogPages.catalog.categoryAll') }}
            </OChip>
          </li>
          <li
            v-for="item in categories.tree.value"
            :key="item.id"
            class="shrink-0"
          >
            <OChip
              :icon="categoryIcon(item.slug)"
              :pressed="categoryId === item.id"
              @update:pressed="update({ category: $event ? item.id : null })"
            >
              {{ item.name }}
            </OChip>
          </li>
        </ul>
      </nav>

      <div class="flex flex-wrap items-center gap-x-4 gap-y-2">
        <p
          class="text-sm text-muted"
          aria-live="polite"
        >
          <span class="font-semibold text-ink">{{ state === 'loading' ? '…' : $t(`catalogPages.suppliers.count.${pluralForm(total)}`, { count: total }) }}</span>
        </p>
        <OButton
          v-if="hasFilters"
          variant="ghost"
          size="sm"
          icon-left="refresh"
          @click="reset"
        >
          {{ $t('catalogPages.catalog.reset') }}
        </OButton>
      </div>

      <p
        v-if="scope.ready.value && !scope.branchId.value"
        class="flex items-start gap-2 text-sm text-muted"
      >
        <OIcon
          name="pin"
          :size="16"
          class="mt-0.5 shrink-0"
        />
        {{ $t('catalogPages.suppliers.noBranch') }}
      </p>

      <OAlert
        v-if="state === 'error'"
        tone="error"
        :title="$t('catalogPages.suppliers.error.title')"
      >
        {{ $t('catalogPages.suppliers.error.description') }}
        <template #actions>
          <OButton
            size="sm"
            variant="secondary"
            icon-left="refresh"
            @click="suppliers.refresh()"
          >
            {{ $t('catalogPages.catalog.error.retry') }}
          </OButton>
        </template>
      </OAlert>

      <div
        v-else-if="state === 'loading'"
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
            v-for="n in 6"
            :key="n"
            shape="block"
            height="12rem"
          />
        </div>
      </div>

      <OCard
        v-else-if="state === 'empty'"
        padding="lg"
      >
        <OEmptyState
          :kind="hasFilters ? 'nothing-found' : 'no-data'"
          :title="noMineYet ? $t('supplierMarks.empty.title') : hasFilters ? $t('catalogPages.suppliers.notFound.title') : $t('catalogPages.suppliers.empty.title')"
          :description="noMineYet ? $t('supplierMarks.empty.description') : hasFilters ? $t('catalogPages.suppliers.notFound.description') : $t('catalogPages.suppliers.empty.description')"
        >
          <template
            v-if="hasFilters"
            #actions
          >
            <OButton
              variant="secondary"
              icon-left="refresh"
              @click="reset"
            >
              {{ $t('catalogPages.catalog.reset') }}
            </OButton>
          </template>
        </OEmptyState>
      </OCard>

      <section
        v-else
        aria-labelledby="suppliers-results-title"
        class="flex flex-col gap-6"
      >
        <h2
          id="suppliers-results-title"
          class="sr-only"
        >
          {{ $t('catalogPages.suppliers.resultsTitle') }}
        </h2>
        <ul class="grid grid-cols-1 gap-4 @3xl:grid-cols-2 @6xl:grid-cols-3">
          <li
            v-for="item in items"
            :key="item.supplier.id"
            class="min-w-0"
          >
            <OCard
              as="article"
              class="h-full"
              :aria-labelledby="`supplier-${item.supplier.id}`"
            >
              <template #header>
                <div class="flex min-w-0 items-start gap-3">
                  <OIcon
                    name="store"
                    :size="20"
                    tone="mint"
                  />
                  <div class="min-w-0">
                    <h3
                      :id="`supplier-${item.supplier.id}`"
                      class="text-base leading-snug font-semibold text-ink"
                    >
                      {{ item.supplier.name }}
                    </h3>
                    <p class="mt-0.5 text-xs text-muted">
                      {{ item.categories.length > 0 ? item.categories.map(c => c.name).join(' · ') : $t('catalogPages.suppliers.categoriesNone') }}
                    </p>
                  </div>
                </div>
              </template>

              <div class="flex flex-wrap gap-1.5">
                <OBadge
                  v-if="marks.markFor(item.supplier.id, item.mine) === 'MINE'"
                  tone="info"
                  icon="bookmark"
                >
                  {{ $t('catalog.supplier.mine') }}
                </OBadge>
                <OBadge
                  v-if="item.supplier.isPrivateRecord"
                  tone="info"
                  icon="lock"
                >
                  {{ $t('catalogPages.suppliers.privateRecord') }}
                </OBadge>
                <OBadge
                  :tone="item.supplier.verificationStatus === 'VERIFIED' ? 'success' : 'neutral'"
                  :icon="item.supplier.verificationStatus === 'VERIFIED' ? 'shield' : 'question'"
                >
                  {{ $t(`catalogPages.suppliers.verification.${item.supplier.verificationStatus}`) }}
                </OBadge>
              </div>

              <dl class="grid gap-2 text-sm">
                <div class="flex items-baseline justify-between gap-4">
                  <dt class="text-muted">
                    {{ $t('catalogPages.suppliers.offers') }}
                  </dt>
                  <dd class="font-medium text-ink tabular-nums">
                    {{ item.offersCount }}
                  </dd>
                </div>
                <div class="flex items-center justify-between gap-4">
                  <dt class="text-muted">
                    {{ $t('catalogPages.offer.zone') }}
                  </dt>
                  <dd>
                    <OZoneCoverage
                      :value="item.zoneCoverage"
                      size="sm"
                    />
                  </dd>
                </div>
                <div
                  v-if="item.updatedAt"
                  class="flex items-baseline justify-between gap-4"
                >
                  <dt class="text-muted">
                    {{ $t('catalogPages.suppliers.updated') }}
                  </dt>
                  <dd class="text-ink">
                    {{ formatDate(item.updatedAt) }}
                  </dd>
                </div>
              </dl>

              <template #footer>
                <div class="flex flex-wrap items-center gap-2">
                  <OButton
                    :to="`/suppliers/${item.supplier.id}`"
                    variant="secondary"
                    size="sm"
                    icon-right="arrow"
                    :aria-label="$t('catalog.supplier.detailsFor', { name: item.supplier.name })"
                  >
                    {{ $t('catalog.supplier.details') }}
                  </OButton>
                  <OSupplierMarkActions
                    v-if="marks.canEdit.value && marks.marks.value"
                    :name="item.supplier.name"
                    :mark="marks.markFor(item.supplier.id, item.mine)"
                    :busy="marks.isBusy(item.supplier.id)"
                    @mark="setMark(item.supplier.id, $event)"
                    @clear="setMark(item.supplier.id, null)"
                  />
                </div>
              </template>
            </OCard>
          </li>
        </ul>

        <OPagination
          v-if="total > PAGE_SIZE"
          :page="page"
          :size="PAGE_SIZE"
          :total-elements="total"
          @update:page="update({ page: $event > 0 ? String($event) : null })"
        />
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
