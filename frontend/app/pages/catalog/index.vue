<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { useDebounceFn } from '@vueuse/core'
import { z } from 'zod'
import { DEMO_CART_ID, useDemoCart } from '~/mocks/cart'
import { demoCategories, demoProducts, offersForProduct, type DemoOffer, type DemoProduct } from '~/mocks/catalog'
import { deliveryForBranch, quantityStep, scopedOfferSummary, useDemoMySuppliers } from '~/mocks/discovery'
import { useDemoSession } from '~/mocks/session'
import { useDemoViewState } from '~/mocks/state'
import { pluralForm, type ProductView } from '~/utils/catalog-view'
import { formatQuantity, type QuantityUnit } from '~/utils/format'
import type { SelectOption } from '~/utils/forms'

/**
 * Catalog (F-CAT-01, F-PRC-02, F-PRC-03; C-02, C-03). One job: say WHAT and HOW MUCH is needed.
 * Adding saves the need — it is not an order and does not pick a supplier. Re-adding a product
 * changes its quantity (never a second row). Filters live in the URL (`?q`, `?category`, `?brand`,
 * `?mine=1`, `?zone=1`) so the header search and shared links work. A product the catalog does not
 * have is saved as a custom position and stays «незакрытая» until an offer appears.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const { toast } = useToast()
const { can, currentBranch } = useDemoSession()
const { cart, itemForProduct, setProductQuantity, addCustom } = useDemoCart()
const { isMine } = useDemoMySuppliers()
const viewState = useDemoViewState()

useHead({ title: () => t('catalogPages.catalog.meta.title') })

const canEdit = computed(() => can('PURCHASES_EDIT'))
const cartPath = `/carts/${DEMO_CART_ID}`

/* ------------------------------------------------------------ filters (URL is the source of truth) */

const brands = [...new Set(demoProducts.flatMap(product => (product.brand ? [product.brand] : [])))].sort()
const brandOptions: SelectOption[] = brands.map(brand => ({ value: brand, label: brand }))

const queryString = (key: string): string => {
  const value = route.query[key]
  return typeof value === 'string' ? value : ''
}

const searchQuery = computed(() => queryString('q').trim())
const categoryId = computed(() => {
  const id = queryString('category')
  return demoCategories.some(category => category.id === id) ? id : null
})
const brandFilter = computed(() => {
  const brand = queryString('brand')
  return brands.includes(brand) ? brand : null
})
const onlyMine = computed(() => queryString('mine') === '1')
const inZone = computed(() => queryString('zone') === '1')

const branchZone = computed(() => currentBranch.value?.zone ?? null)
const zoneKnown = computed(() => branchZone.value !== null)

type FilterPatch = Partial<{
  q: string
  category: string | null
  brand: string | null
  mine: boolean
  zone: boolean
}>

const updateFilters = (patch: FilterPatch) => {
  const changes: Record<string, string | null | undefined> = {}
  if ('q' in patch) {
    changes.q = patch.q?.trim()
  }
  if ('category' in patch) {
    changes.category = patch.category
  }
  if ('brand' in patch) {
    changes.brand = patch.brand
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

// The search box follows the URL (header search, chips, reset) and writes back with a debounce.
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
  return updateFilters({ q: '', category: null, brand: null, mine: false, zone: false })
}

/* ------------------------------------------------------------ results */

// Case-insensitive, «ё» = «е», every word of the query must be found (no internet search, C-02).
const normalize = (value: string): string => value.toLocaleLowerCase('ru').replaceAll('ё', 'е')
const searchIndex = new Map(demoProducts.map(product => [
  product.id,
  normalize([product.name, product.brand, product.category, product.subtitle, ...(product.characteristics ?? [])].filter(Boolean).join(' ')),
]))

const offerFilterActive = computed(() => onlyMine.value || inZone.value)
const keepOffer = (offer: DemoOffer): boolean =>
  (!onlyMine.value || isMine(offer.supplierId))
  && (!inZone.value || deliveryForBranch(offer.supplierId, branchZone.value).coverage === 'YES')

const results = computed<DemoProduct[]>(() => {
  if (viewState.value === 'empty') {
    return []
  }
  const tokens = normalize(searchQuery.value).split(/\s+/).filter(Boolean)
  return demoProducts.filter((product) => {
    if (categoryId.value && product.categoryId !== categoryId.value) {
      return false
    }
    if (brandFilter.value && product.brand !== brandFilter.value) {
      return false
    }
    if (tokens.length && !tokens.every(token => searchIndex.get(product.id)?.includes(token))) {
      return false
    }
    return !offerFilterActive.value || offersForProduct(product.id).some(keepOffer)
  })
})

// With «Только мои поставщики» the card must not show a price from a supplier the filter hides.
const summaryFor = (product: DemoProduct) => scopedOfferSummary(product.id, offerFilterActive.value ? keepOffer : () => true)

const activeFilters = computed(() => {
  const list: { id: string, label: string, remove: () => unknown }[] = []
  if (searchQuery.value) {
    list.push({ id: 'q', label: t('catalogPages.catalog.chips.query', { query: searchQuery.value }), remove: () => resetSearch() })
  }
  const category = demoCategories.find(item => item.id === categoryId.value)
  if (category) {
    list.push({ id: 'category', label: category.name, remove: () => updateFilters({ category: null }) })
  }
  if (brandFilter.value) {
    list.push({ id: 'brand', label: t('catalogPages.catalog.chips.brand', { brand: brandFilter.value }), remove: () => updateFilters({ brand: null }) })
  }
  if (onlyMine.value) {
    list.push({ id: 'mine', label: t('catalogPages.catalog.filters.mine'), remove: () => updateFilters({ mine: false }) })
  }
  if (inZone.value) {
    list.push({ id: 'zone', label: t('catalogPages.catalog.filters.zone'), remove: () => updateFilters({ zone: false }) })
  }
  return list
})

const sheetFilterCount = computed(() => Number(brandFilter.value !== null) + Number(onlyMine.value) + Number(inZone.value))

const view = ref<'grid' | 'list'>('grid')
const viewOptions = computed(() => [
  { value: 'grid', label: t('catalogPages.catalog.view.grid'), icon: 'grid' as const },
  { value: 'list', label: t('catalogPages.catalog.view.list'), icon: 'list' as const },
])
const onViewChange = (value: string) => {
  view.value = value === 'list' ? 'list' : 'grid'
}

const cardLayout = computed(() => (view.value === 'list' ? 'row' : 'grid'))

const filtersOpen = ref(false)

/* ------------------------------------------------------------ quick quantity (C-02) */

const editingId = ref<string | null>(null)
const editQuantity = ref<number | null>(null)
const editError = ref('')

const openEditor = async (product: DemoProduct) => {
  editingId.value = product.id
  editQuantity.value = itemForProduct(product.id)?.quantity ?? product.defaultQuantity
  editError.value = ''
  await nextTick()
  document.querySelector<HTMLInputElement>(`#catalog-editor-${product.id} input`)?.focus()
}

const closeEditor = async (product: DemoProduct) => {
  editingId.value = null
  editError.value = ''
  await nextTick()
  document.getElementById(`catalog-add-${product.id}`)?.focus()
}

const saveEditor = async (product: DemoProduct) => {
  const quantity = editQuantity.value
  if (quantity === null || !(quantity > 0)) {
    editError.value = t('catalogPages.catalog.quantityInvalid')
    return
  }
  const existed = Boolean(itemForProduct(product.id))
  setProductQuantity(product.id, quantity)
  toast({
    title: existed ? t('catalogPages.catalog.toast.updated') : t('catalogPages.catalog.toast.added'),
    description: t('catalogPages.catalog.toast.line', { name: product.name, quantity: formatQuantity(quantity, product.unit) }),
    tone: 'success',
    action: { label: t('catalogPages.catalog.toast.open'), onClick: () => navigateTo(cartPath) },
  })
  await closeEditor(product)
}

const draftQuantity = (product: DemoProduct): string | null => {
  const item = itemForProduct(product.id)
  return item ? formatQuantity(item.quantity, item.unit) : null
}

/* ------------------------------------------------------------ custom position (C-03) */

const customOpen = ref(false)

const unitOptions = computed<SelectOption[]>(() => [
  { value: 'l', label: t('catalogPages.catalog.custom.units.l') },
  { value: 'kg', label: t('catalogPages.catalog.custom.units.kg') },
  { value: 'pcs', label: t('catalogPages.catalog.custom.units.pcs') },
  { value: 'pack', label: t('catalogPages.catalog.custom.units.pack') },
])

const customSchema = z.object({
  name: z.string().trim().min(2, t('catalogPages.catalog.custom.errors.name')).max(120, t('catalogPages.catalog.custom.errors.nameLong')),
  quantity: z.number().nullable().refine(value => value !== null && value > 0, t('catalogPages.catalog.quantityInvalid')),
  unit: z.enum(['l', 'kg', 'pcs', 'pack']),
  note: z.string().max(300, t('catalogPages.catalog.custom.errors.note')),
})

const customDefaults = { name: '', quantity: null as number | null, unit: 'pcs' as string, note: '' }

const customForm = useForm({
  defaultValues: customDefaults,
  validators: { onBlur: customSchema, onSubmit: customSchema },
  // Keeps the button active so a half-filled form shows every error at once.
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    const name = value.name.trim()
    addCustom(name, Number(value.quantity), value.unit as QuantityUnit, value.note.trim() || null)
    customOpen.value = false
    customForm.reset(customDefaults)
    toast({
      title: t('catalogPages.catalog.custom.toast.title', { name }),
      description: t('catalogPages.catalog.custom.toast.description'),
      tone: 'success',
      action: { label: t('catalogPages.catalog.toast.open'), onClick: () => navigateTo(cartPath) },
    })
  },
})
const customUnit = useSelector(customForm.store, state => state.values.unit)

const openCustom = (prefill = '') => {
  customForm.reset({ ...customDefaults, name: prefill })
  customOpen.value = true
}

// Positions typed by hand live in the draft without a catalog product: shown as «незакрытая».
const customItems = computed(() => cart.value.items.filter(item => item.productId === null))
const customProducts = computed<ProductView[]>(() => customItems.value.map(item => ({
  id: item.id,
  name: item.name,
  category: t('catalogPages.catalog.custom.category'),
  characteristics: [formatQuantity(item.quantity, item.unit), ...(item.note ? [item.note] : [])],
  custom: true,
})))

const retry = () => navigateTo({ path: route.path, query: { ...route.query, state: undefined } })
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('catalogPages.catalog.title')"
      :description="$t('catalogPages.catalog.lead')"
    >
      <template
        v-if="canEdit"
        #actions
      >
        <OButton
          variant="secondary"
          icon-left="plus"
          @click="openCustom()"
        >
          {{ $t('catalogPages.catalog.custom.open') }}
        </OButton>
      </template>
    </OPageHeader>

    <!-- error -->
    <OAlert
      v-if="viewState === 'error'"
      tone="error"
      :title="$t('catalogPages.catalog.error.title')"
    >
      {{ $t('catalogPages.catalog.error.description') }}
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
      <!-- search and filters -->
      <OCard
        as="section"
        padding="sm"
        :aria-label="$t('catalogPages.catalog.filters.label')"
      >
        <div class="flex items-center gap-3">
          <form
            role="search"
            class="min-w-0 flex-1"
            @submit.prevent="updateFilters({ q: searchText })"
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
            :model-value="brandFilter"
            :options="brandOptions"
            :label="$t('catalogPages.catalog.filters.brand')"
            :placeholder="$t('catalogPages.catalog.filters.brandAll')"
            class="hidden w-60 shrink-0 @3xl:block [&_label]:sr-only"
            @update:model-value="updateFilters({ brand: $event })"
          />
          <OButton
            variant="secondary"
            icon-left="sliders"
            class="shrink-0 @3xl:hidden"
            @click="filtersOpen = true"
          >
            {{ $t('catalogPages.catalog.filters.open') }}
            <span
              v-if="sheetFilterCount > 0"
              class="min-w-5 rounded-control bg-pear px-1.5 text-center text-xs text-pear-ink tabular-nums"
            >{{ sheetFilterCount }}</span>
          </OButton>
        </div>
        <div class="hidden flex-wrap items-start gap-x-8 gap-y-3 @3xl:flex">
          <OSwitch
            :model-value="onlyMine"
            :label="$t('catalogPages.catalog.filters.mine')"
            class="gap-3"
            @update:model-value="updateFilters({ mine: $event })"
          />
          <OSwitch
            :model-value="inZone && zoneKnown"
            :label="$t('catalogPages.catalog.filters.zone')"
            :description="zoneKnown ? $t('catalogPages.catalog.filters.zoneHint', { zone: branchZone }) : $t('catalogPages.catalog.filters.zoneUnknown')"
            :disabled="!zoneKnown"
            class="max-w-md gap-3"
            @update:model-value="updateFilters({ zone: $event })"
          />
        </div>
      </OCard>

      <!-- categories: a scroller on phones (the right edge fades out), wrapping on desktop -->
      <nav
        :aria-label="$t('catalogPages.catalog.categories')"
        class="-mx-4 @3xl:mx-0"
      >
        <ul class="flex gap-2 overflow-x-auto px-4 pe-12 pb-1 [mask-image:linear-gradient(to_right,black_calc(100%-3rem),transparent)] @3xl:flex-wrap @3xl:overflow-visible @3xl:px-0 @3xl:pe-0 @3xl:[mask-image:none]">
          <li class="shrink-0">
            <OChip
              icon="grid"
              :pressed="categoryId === null"
              @update:pressed="updateFilters({ category: null })"
            >
              {{ $t('catalogPages.catalog.categoryAll') }}
            </OChip>
          </li>
          <li
            v-for="category in demoCategories"
            :key="category.id"
            class="shrink-0"
          >
            <OChip
              :icon="category.icon"
              :pressed="categoryId === category.id"
              @update:pressed="updateFilters({ category: $event ? category.id : null })"
            >
              {{ category.name }}
            </OChip>
          </li>
        </ul>
      </nav>

      <!-- count, active filters, view -->
      <div class="flex flex-wrap items-center justify-between gap-x-4 gap-y-3">
        <div class="flex min-w-0 flex-1 flex-wrap items-center gap-2">
          <p
            class="text-sm text-muted"
            aria-live="polite"
          >
            <span class="font-semibold text-ink">{{ viewState === 'loading' ? '…' : $t(`catalogPages.catalog.count.${pluralForm(results.length)}`, { count: results.length }) }}</span>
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
        <OSegmented
          :model-value="view"
          :options="viewOptions"
          :label="$t('catalogPages.catalog.view.label')"
          @update:model-value="onViewChange"
        />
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
            v-for="n in 6"
            :key="n"
            shape="block"
            height="17rem"
          />
        </div>
      </div>

      <!-- nothing in the catalog at all -->
      <OCard
        v-else-if="viewState === 'empty'"
        padding="lg"
      >
        <OEmptyState
          kind="no-data"
          :title="$t('catalogPages.catalog.empty.title')"
          :description="$t('catalogPages.catalog.empty.description')"
        >
          <template
            v-if="canEdit"
            #actions
          >
            <OButton
              icon-left="plus"
              @click="openCustom()"
            >
              {{ $t('catalogPages.catalog.custom.open') }}
            </OButton>
          </template>
        </OEmptyState>
      </OCard>

      <!-- the search found nothing -->
      <OCard
        v-else-if="results.length === 0"
        padding="lg"
      >
        <OEmptyState
          kind="nothing-found"
          :title="$t('catalogPages.catalog.notFound.title')"
          :description="canEdit ? $t('catalogPages.catalog.notFound.descriptionEdit') : $t('catalogPages.catalog.notFound.description')"
        >
          <template #actions>
            <OButton
              v-if="canEdit"
              icon-left="plus"
              @click="openCustom(searchQuery)"
            >
              {{ $t('catalogPages.catalog.custom.open') }}
            </OButton>
            <OButton
              variant="secondary"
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
        aria-labelledby="catalog-results-title"
      >
        <h2
          id="catalog-results-title"
          class="sr-only"
        >
          {{ $t('catalogPages.catalog.resultsTitle') }}
        </h2>
        <ul
          :class="view === 'grid' ? 'grid grid-cols-1 gap-4 @3xl:grid-cols-2 @6xl:grid-cols-3' : 'flex flex-col gap-3'"
        >
          <li
            v-for="product in results"
            :key="product.id"
            class="min-w-0"
          >
            <OProductCard
              :product="product"
              :offer="summaryFor(product)"
              :layout="cardLayout"
              summary
              heading-tag="h3"
            >
              <template #actions>
                <form
                  v-if="editingId === product.id"
                  :id="`catalog-editor-${product.id}`"
                  class="flex w-full flex-wrap items-start gap-x-3 gap-y-2"
                  @submit.prevent="saveEditor(product)"
                  @keydown.esc.stop="closeEditor(product)"
                >
                  <OQuantityInput
                    v-model="editQuantity"
                    :unit="product.unit"
                    :step="quantityStep(product)"
                    :label="$t('catalogPages.catalog.quantityFor', { name: product.name })"
                    :error="editError || undefined"
                    class="min-w-0 flex-1 basis-52 [&_label]:sr-only"
                  />
                  <div class="flex items-center gap-2">
                    <OButton
                      type="submit"
                      size="sm"
                      icon-left="check"
                    >
                      {{ itemForProduct(product.id) ? $t('catalogPages.catalog.save') : $t('catalogPages.catalog.addConfirm') }}
                    </OButton>
                    <OButton
                      variant="ghost"
                      size="sm"
                      @click="closeEditor(product)"
                    >
                      {{ $t('catalogPages.catalog.cancel') }}
                    </OButton>
                  </div>
                </form>
                <template v-else>
                  <div class="flex min-w-0 flex-wrap items-center gap-2">
                    <OBadge
                      v-if="draftQuantity(product)"
                      tone="info"
                      icon="check"
                    >
                      {{ $t('catalogPages.catalog.inDraft', { quantity: draftQuantity(product) }) }}
                    </OBadge>
                    <OButton
                      v-if="canEdit"
                      :id="`catalog-add-${product.id}`"
                      :variant="draftQuantity(product) ? 'secondary' : 'primary'"
                      size="sm"
                      :icon-left="draftQuantity(product) ? undefined : 'plus'"
                      :aria-label="draftQuantity(product) ? $t('catalogPages.catalog.changeFor', { name: product.name }) : $t('catalog.product.addFor', { name: product.name })"
                      @click="openEditor(product)"
                    >
                      {{ draftQuantity(product) ? $t('catalogPages.catalog.change') : $t('catalogPages.catalog.add') }}
                    </OButton>
                  </div>
                  <OButton
                    :to="`/catalog/${product.id}`"
                    variant="ghost"
                    size="sm"
                    icon-right="arrow"
                    class="ms-auto"
                    :aria-label="$t('catalogPages.catalog.detailsFor', { name: product.name })"
                  >
                    {{ $t('catalogPages.catalog.details') }}
                  </OButton>
                </template>
              </template>
            </OProductCard>
          </li>
        </ul>
      </section>

      <!-- custom positions that are already in the draft (C-03) -->
      <section
        v-if="customProducts.length && viewState === 'ready'"
        aria-labelledby="catalog-custom-title"
        class="flex flex-col gap-3"
      >
        <div class="flex flex-wrap items-end justify-between gap-x-6 gap-y-2">
          <div>
            <h2
              id="catalog-custom-title"
              class="text-lg font-semibold text-ink"
            >
              {{ $t('catalogPages.catalog.custom.sectionTitle') }}
            </h2>
            <p class="mt-1 text-sm text-muted">
              {{ $t('catalogPages.catalog.custom.sectionLead') }}
            </p>
          </div>
          <OButton
            v-if="can('PURCHASES_READ')"
            :to="cartPath"
            variant="ghost"
            size="sm"
            icon-right="arrow"
          >
            {{ $t('catalogPages.catalog.toast.open') }}
          </OButton>
        </div>
        <ul class="grid grid-cols-1 gap-4 @3xl:grid-cols-2 @6xl:grid-cols-3">
          <li
            v-for="product in customProducts"
            :key="product.id"
            class="min-w-0"
          >
            <OProductCard
              :product="product"
              heading-tag="h3"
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
        <span>{{ $t('catalogPages.catalog.note') }}</span>
      </p>
    </div>

    <!-- filters on phones -->
    <OSheet
      v-model:open="filtersOpen"
      :title="$t('catalogPages.catalog.filters.title')"
      :description="$t('catalogPages.catalog.filters.description')"
    >
      <div class="flex flex-col gap-5 pb-2">
        <OSelect
          :model-value="brandFilter"
          :options="brandOptions"
          :label="$t('catalogPages.catalog.filters.brand')"
          :placeholder="$t('catalogPages.catalog.filters.brandAll')"
          @update:model-value="updateFilters({ brand: $event })"
        />
        <OSwitch
          :model-value="onlyMine"
          :label="$t('catalogPages.catalog.filters.mine')"
          :description="$t('catalogPages.catalog.filters.mineHint')"
          @update:model-value="updateFilters({ mine: $event })"
        />
        <OSwitch
          :model-value="inZone && zoneKnown"
          :label="$t('catalogPages.catalog.filters.zone')"
          :description="zoneKnown ? $t('catalogPages.catalog.filters.zoneHint', { zone: branchZone }) : $t('catalogPages.catalog.filters.zoneUnknown')"
          :disabled="!zoneKnown"
          @update:model-value="updateFilters({ zone: $event })"
        />
      </div>
      <template #footer>
        <OButton
          variant="ghost"
          icon-left="refresh"
          @click="resetFilters"
        >
          {{ $t('catalogPages.catalog.reset') }}
        </OButton>
        <OButton @click="filtersOpen = false">
          {{ $t('catalogPages.catalog.filters.show', { count: results.length }) }}
        </OButton>
      </template>
    </OSheet>

    <!-- custom position (C-03) -->
    <ODialog
      v-model:open="customOpen"
      :title="$t('catalogPages.catalog.custom.title')"
      :description="$t('catalogPages.catalog.custom.description')"
    >
      <OForm :form="customForm">
        <OFormInput
          name="name"
          :label="$t('catalogPages.catalog.custom.name')"
          :placeholder="$t('catalogPages.catalog.custom.namePlaceholder')"
          required
          autocomplete="off"
        />
        <div class="grid grid-cols-1 gap-4 sm:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]">
          <OFormQuantity
            name="quantity"
            :label="$t('catalogPages.catalog.custom.quantity')"
            :unit="(customUnit as QuantityUnit)"
            :step="customUnit === 'pcs' || customUnit === 'pack' ? 1 : 0.5"
            :max-fraction-digits="1"
            required
          />
          <OFormSelect
            name="unit"
            :label="$t('catalogPages.catalog.custom.unit')"
            :options="unitOptions"
            required
          />
        </div>
        <OFormTextarea
          name="note"
          :label="$t('catalogPages.catalog.custom.note')"
          :hint="$t('catalogPages.catalog.custom.noteHint')"
          :rows="3"
          :maxlength="300"
          counter
        />
        <p class="flex items-start gap-2 text-xs leading-relaxed text-muted">
          <OIcon
            name="circlealert"
            :size="16"
            class="mt-px text-warn"
          />
          {{ $t('catalogPages.catalog.custom.unclosedNote') }}
        </p>
        <div class="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <OButton
            variant="ghost"
            @click="customOpen = false"
          >
            {{ $t('catalogPages.catalog.cancel') }}
          </OButton>
          <OFormSubmit>{{ $t('catalogPages.catalog.custom.submit') }}</OFormSubmit>
        </div>
      </OForm>
    </ODialog>

    <OMobileAction v-if="cart.items.length > 0 && can('PURCHASES_READ') && viewState !== 'error'">
      <OButton
        block
        :to="cartPath"
        icon-left="basket"
      >
        {{ $t('catalogPages.catalog.mobileOpen', { count: cart.items.length }) }}
      </OButton>
    </OMobileAction>
  </div>
</template>
