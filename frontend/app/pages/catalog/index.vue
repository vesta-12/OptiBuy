<script setup lang="ts">
import { useDebounceFn } from '@vueuse/core'
import type { ProductSummary } from '~/utils/api-types-catalog'
import { mergeQuery, priceBasis, toOfferSummary, toProductView, unitText, type ProductFilters } from '~/utils/catalog-api'
import { pluralForm } from '~/utils/catalog-view'
import type { SelectOption } from '~/utils/forms'

/**
 * Catalog (F-CAT-01; C-02, C-03) on the real API. One job: find a concrete branded product; the sellers and the cart are on its page (D-33).
 * Filters live in the URL (`?q`, `?category`, `?brand`, `?attr.<key>`, `?offers=1`, `?sort`, `?page`) so shared
 * links and the header search work. The branch the user works with gives the zone coverage on cards.
 * Price is shown only as «от …» from KNOWN prices; an unreviewed product says so on its card.
 */
definePageMeta({ layout: 'cafe' })

const PAGE_SIZE = 12

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const scope = useCatalogScope()
const categories = useCategories()
const marks = useSupplierMarks()

useHead({ title: () => t('catalogPages.catalog.meta.title') })

/* ------------------------------------------------------------ filters (the URL is the source of truth) */

const text = (value: unknown): string | null => (typeof value === 'string' && value !== '' ? value : null)

const q = computed(() => text(route.query.q) ?? '')
const categoryId = computed(() => text(route.query.category))
const brand = computed(() => text(route.query.brand))
const onlyWithOffers = computed(() => route.query.offers === '1')
// D-35: only the products that the cafe's own suppliers (the «Мои поставщики» marks) offer.
const onlyMine = computed(() => route.query.mine === '1')
const sort = computed<ProductFilters['sort']>(() => (route.query.sort === 'name' ? 'name,asc' : 'relevance'))
const page = computed(() => Math.max(0, Number.parseInt(text(route.query.page) ?? '0', 10) || 0))
const attrs = computed<Record<string, string>>(() => {
  const result: Record<string, string> = {}
  for (const [key, value] of Object.entries(route.query)) {
    const v = text(value)
    if (key.startsWith('attr.') && v) {
      result[key.slice('attr.'.length)] = v
    }
  }
  return result
})

const filters = (): ProductFilters => ({
  q: q.value,
  categoryId: categoryId.value,
  brands: brand.value ? [brand.value] : [],
  attrs: attrs.value,
  onlyWithOffers: onlyWithOffers.value,
  onlyMySuppliers: onlyMine.value,
  sort: sort.value,
  page: page.value,
  size: PAGE_SIZE,
})

const products = useCatalogProducts(filters)

type QueryPatch = Record<string, string | null>

const update = (patch: QueryPatch, mode: 'push' | 'replace' = 'push'): void => {
  const next = mergeQuery(route.query, patch)
  void (mode === 'push' ? router.push({ query: next }) : router.replace({ query: next }))
}

/* search: typed text is debounced into the URL */
const searchText = ref(q.value)
watch(q, (value) => {
  searchText.value = value
})
/** Applies the typed text; a new non-empty query is a funnel step «поиск» (D-40: only the step, never the text). */
const applySearch = (value: string): void => {
  const text = value.trim()
  if (text !== '' && text !== q.value) {
    trackFunnel('CATALOG_SEARCH')
  }
  update({ q: text || null }, 'replace')
}
const pushSearch = useDebounceFn(applySearch, 350)
const onSearchInput = (value: string | number | null): void => {
  searchText.value = value === null ? '' : String(value)
  void pushSearch(searchText.value)
}

/* category and its attribute filters */
const category = computed(() => categories.byId(categoryId.value))
const rootCategories = computed(() => categories.tree.value)
const subCategories = computed(() => {
  const selected = categoryId.value
  if (!selected) {
    return []
  }
  const node = categories.categories.value.find(item => item.id === selected)
  const rootId = node?.parentId ?? node?.id
  return categories.categories.value
    .filter(item => item.parentId === rootId)
    .sort((a, b) => a.sortOrder - b.sortOrder)
})

const filterDefs = computed(() => (category.value?.attributeDefs ?? []).filter(def => def.filterable))
const brandDef = computed(() => filterDefs.value.find(def => def.key === 'brand') ?? null)
const otherDefs = computed(() => filterDefs.value.filter(def => def.key !== 'brand'))

const brandOptions = computed<SelectOption[]>(() => {
  const fromDef = brandDef.value?.options
  const found = fromDef
    ? fromDef.map(option => ({ value: option.value, label: option.label }))
    : [...new Set((products.data.value?.items ?? []).flatMap(item => (item.brand ? [item.brand] : [])))]
        .map(name => ({ value: name, label: name }))
  if (brand.value && !found.some(option => option.value === brand.value)) {
    found.push({ value: brand.value, label: brand.value })
  }
  return found.sort((a, b) => a.label.localeCompare(b.label))
})

const defOptions = (def: { type: string, options: { value: string, label: string }[] | null }): SelectOption[] =>
  def.type === 'BOOLEAN'
    ? [{ value: 'true', label: t('catalogPages.catalog.filters.yes') }, { value: 'false', label: t('catalogPages.catalog.filters.no') }]
    : (def.options ?? []).map(option => ({ value: option.value, label: option.label }))

const selectCategory = (id: string | null): void => {
  const clear: QueryPatch = { category: id, brand: null }
  for (const key of Object.keys(attrs.value)) {
    clear[`attr.${key}`] = null
  }
  update(clear)
}

const sortOptions = computed<SelectOption[]>(() => [
  { value: 'relevance', label: t('catalogPages.catalog.sort.relevance') },
  { value: 'name', label: t('catalogPages.catalog.sort.name') },
])

const hasFilters = computed(() =>
  Boolean(q.value || categoryId.value || brand.value || onlyWithOffers.value || onlyMine.value || Object.keys(attrs.value).length > 0))

/** «Только мои поставщики» is on and the cafe has none yet: say how to add one instead of «ничего не найдено». */
const noMineYet = computed(() => onlyMine.value && marks.hasNoMine.value)

const reset = (): void => {
  searchText.value = ''
  router.push({ query: {} })
}

/* ------------------------------------------------------------ results */

const items = computed(() => products.data.value?.items ?? [])
const total = computed(() => products.data.value?.totalElements ?? 0)
const state = computed<'loading' | 'error' | 'empty' | 'ready'>(() => {
  if (products.pending.value) {
    return 'loading'
  }
  if (products.error.value) {
    return 'error'
  }
  return items.value.length === 0 ? 'empty' : 'ready'
})

useTour('catalog', { ready: () => state.value === 'ready' })

const priceFromOf = (product: ProductSummary) => {
  const from = product.offers.priceFrom
  return from ? { money: from.amount, basis: priceBasis(from.per), unit: unitText(from.per) } : null
}
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('catalogPages.catalog.title')"
      :description="$t('catalogPages.catalog.lead')"
    >
      <template #actions>
        <OButton
          to="/catalog/find-supplier"
          variant="secondary"
          icon-left="store"
        >
          {{ $t('findSupplier.entry') }}
        </OButton>
      </template>
    </OPageHeader>

    <div class="flex flex-col gap-5">
      <OCard
        as="section"
        padding="sm"
        data-tour="catalog-search"
        :aria-label="$t('catalogPages.catalog.filters.label')"
      >
        <div class="flex flex-col gap-3 @3xl:flex-row @3xl:items-center">
          <form
            role="search"
            class="min-w-0 flex-1"
            @submit.prevent="applySearch(searchText)"
          >
            <OInput
              :model-value="searchText"
              type="search"
              icon-left="search"
              :label="$t('catalogPages.catalog.search.label')"
              :placeholder="$t('catalogPages.catalog.search.placeholder')"
              class="[&_label]:sr-only"
              @update:model-value="onSearchInput"
            />
          </form>
          <OSelect
            :model-value="sort === 'name,asc' ? 'name' : 'relevance'"
            :options="sortOptions"
            :label="$t('catalogPages.catalog.sort.label')"
            class="@3xl:w-56 @3xl:shrink-0 [&_label]:sr-only"
            @update:model-value="update({ sort: $event === 'name' ? 'name' : null })"
          />
        </div>
        <div class="flex flex-wrap items-start gap-x-6 gap-y-3">
          <OSwitch
            :model-value="onlyWithOffers"
            :label="$t('catalogPages.catalog.filters.onlyWithOffers')"
            class="gap-3"
            @update:model-value="update({ offers: $event ? '1' : null })"
          />
          <OSwitch
            v-if="marks.canRead.value"
            :model-value="onlyMine"
            :label="$t('supplierMarks.onlyMine')"
            :description="$t('supplierMarks.onlyMineHint')"
            class="max-w-md gap-3"
            @update:model-value="update({ mine: $event ? '1' : null })"
          />
          <OSelect
            v-if="brandDef || (!categoryId && brandOptions.length > 0)"
            :model-value="brand"
            :options="brandOptions"
            :label="brandDef?.name ?? $t('catalogPages.catalog.filters.brand')"
            :placeholder="$t('catalogPages.catalog.filters.any')"
            class="w-full @3xl:w-56 @3xl:max-w-full"
            @update:model-value="update({ brand: $event })"
          />
          <template
            v-for="def in otherDefs"
            :key="def.key"
          >
            <OSelect
              v-if="def.type === 'ENUM' || def.type === 'BOOLEAN'"
              :model-value="attrs[def.key] ?? null"
              :options="defOptions(def)"
              :label="def.unit ? `${def.name}, ${def.unit}` : def.name"
              :placeholder="$t('catalogPages.catalog.filters.any')"
              class="w-full @3xl:w-56"
              @update:model-value="update({ [`attr.${def.key}`]: $event })"
            />
            <OInput
              v-else
              :model-value="attrs[def.key] ?? ''"
              :label="def.unit ? `${def.name}, ${def.unit}` : def.name"
              class="w-full @3xl:w-44"
              @update:model-value="update({ [`attr.${def.key}`]: $event === null ? null : String($event).trim() || null }, 'replace')"
            />
          </template>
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
              @update:pressed="selectCategory(null)"
            >
              {{ $t('catalogPages.catalog.categoryAll') }}
            </OChip>
          </li>
          <li
            v-for="item in rootCategories"
            :key="item.id"
            class="shrink-0"
          >
            <OChip
              :icon="categoryIcon(item.slug)"
              :pressed="categoryId === item.id"
              @update:pressed="selectCategory($event ? item.id : null)"
            >
              {{ item.name }}
            </OChip>
          </li>
        </ul>
        <ul
          v-if="subCategories.length > 0"
          class="mt-2 flex gap-2 overflow-x-auto px-4 pe-12 pb-1 @3xl:flex-wrap @3xl:overflow-visible @3xl:px-0"
        >
          <li
            v-for="item in subCategories"
            :key="item.id"
            class="shrink-0"
          >
            <OChip
              :pressed="categoryId === item.id"
              @update:pressed="selectCategory($event ? item.id : null)"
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
          <span class="font-semibold text-ink">{{ state === 'loading' ? '…' : $t(`catalogPages.catalog.count.${pluralForm(total)}`, { count: total }) }}</span>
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

      <div
        v-if="scope.ready.value && !scope.branchId.value"
        class="flex items-start gap-2 text-sm text-muted"
      >
        <OIcon
          name="pin"
          :size="16"
          class="mt-0.5 shrink-0"
        />
        <span>{{ $t('catalogPages.catalog.noBranch') }}</span>
      </div>

      <OAlert
        v-if="state === 'error'"
        tone="error"
        :title="$t('catalogPages.catalog.error.title')"
      >
        {{ $t('catalogPages.catalog.error.description') }}
        <template #actions>
          <OButton
            size="sm"
            variant="secondary"
            icon-left="refresh"
            @click="products.refresh()"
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
            height="17rem"
          />
        </div>
      </div>

      <OCard
        v-else-if="state === 'empty'"
        padding="lg"
      >
        <OEmptyState
          :kind="hasFilters ? 'nothing-found' : 'no-data'"
          :title="noMineYet ? $t('supplierMarks.empty.title') : hasFilters ? $t('catalogPages.catalog.notFound.title') : $t('catalogPages.catalog.empty.title')"
          :description="noMineYet ? $t('supplierMarks.empty.description') : hasFilters ? $t('catalogPages.catalog.notFound.description') : $t('catalogPages.catalog.empty.description')"
        >
          <template
            v-if="hasFilters"
            #actions
          >
            <OButton
              v-if="noMineYet"
              to="/suppliers"
              icon-left="store"
            >
              {{ $t('supplierMarks.empty.cta') }}
            </OButton>
            <OButton
              v-if="q && !noMineYet"
              :to="`/catalog/find-supplier?q=${encodeURIComponent(q)}`"
              icon-left="store"
            >
              {{ $t('findSupplier.emptyCta') }}
            </OButton>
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
        aria-labelledby="catalog-results-title"
        class="flex flex-col gap-6"
      >
        <h2
          id="catalog-results-title"
          class="sr-only"
        >
          {{ $t('catalogPages.catalog.resultsTitle') }}
        </h2>
        <ul class="grid grid-cols-1 gap-4 @3xl:grid-cols-2 @6xl:grid-cols-3">
          <li
            v-for="(product, index) in items"
            :key="product.id"
            :data-tour="index === 0 ? 'catalog-card' : undefined"
            class="min-w-0"
          >
            <OProductCard
              :product="toProductView(product)"
              :offer="toOfferSummary(product)"
              summary
              heading-tag="h3"
              :to="`/catalog/${product.id}`"
            >
              <template #actions>
                <div class="flex w-full flex-col gap-3">
                  <div
                    v-if="product.reviewStatus === 'UNREVIEWED' || product.offers.hasPrivate"
                    class="flex flex-wrap gap-1.5"
                  >
                    <OBadge
                      v-if="product.reviewStatus === 'UNREVIEWED'"
                      tone="warn"
                      icon="question"
                    >
                      {{ $t('catalogPages.common.unreviewed') }}
                    </OBadge>
                    <OBadge
                      v-if="product.offers.hasPrivate"
                      tone="info"
                      icon="lock"
                    >
                      {{ $t('catalogPages.common.hasPrivate') }}
                    </OBadge>
                  </div>

                  <div
                    v-if="product.offers.count > 0"
                    class="flex flex-col gap-1"
                  >
                    <p
                      v-if="priceFromOf(product)"
                      class="flex flex-wrap items-baseline gap-x-1.5"
                    >
                      <span class="text-xs text-muted">{{ $t('catalogPages.common.priceFrom') }}</span>
                      <OPrice
                        :value="priceFromOf(product)!.money"
                        :basis="priceFromOf(product)!.basis ?? 'total'"
                        size="md"
                      />
                      <span
                        v-if="priceFromOf(product)!.basis === null"
                        class="text-xs text-muted"
                      >{{ $t('money.perUnit', { unit: priceFromOf(product)!.unit }) }}</span>
                    </p>
                    <OPrice
                      v-else
                      :value="null"
                      size="sm"
                      :unknown-label="$t('catalogPages.common.priceUnknown')"
                    />
                    <p
                      v-if="product.offers.inZoneCount !== null"
                      class="flex items-center gap-1.5 text-xs text-muted"
                    >
                      <OIcon
                        name="truck"
                        :size="14"
                      />
                      {{ $t('catalogPages.catalog.inZone', { zone: product.offers.inZoneCount, total: product.offers.count }) }}
                    </p>
                  </div>

                  <div class="flex flex-wrap items-center justify-between gap-2">
                    <OButton
                      :to="`/catalog/${product.id}`"
                      size="sm"
                      icon-right="arrow"
                      :aria-label="$t('catalogPages.catalog.chooseFor', { name: product.name })"
                    >
                      {{ $t('catalogPages.catalog.choose') }}
                    </OButton>
                  </div>
                </div>
              </template>
            </OProductCard>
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
        <span>{{ $t('catalogPages.catalog.note') }}</span>
      </p>
    </div>
  </div>
</template>
