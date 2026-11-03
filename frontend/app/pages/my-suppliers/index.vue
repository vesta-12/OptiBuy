<script setup lang="ts">
import { demoCategories, demoSuppliers } from '~/mocks/catalog'
import {
  categoryName,
  contactIcon,
  lastPurchaseDate,
  personalContactHref,
  useDemoSupplierBook,
  type MySupplierRecord,
} from '~/mocks/relationships'
import { useDemoSession } from '~/mocks/session'
import { useDemoViewState } from '~/mocks/state'
import { pluralForm } from '~/utils/catalog-view'
import { formatDate } from '~/utils/format'

/**
 * «Мои поставщики» (C-05, T-05; F-REL-01, F-REL-02). One task: see the suppliers the cafe chose
 * and add one more. The list is private to the cafe — the supplier never learns it was added.
 * MOCKUP: data comes from `~/mocks/relationships`; adding only changes the in-memory demo state.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
useHead({ title: () => t('mySuppliers.title') })

const route = useRoute()
const router = useRouter()
const { toast } = useToast()
const { can } = useDemoSession()
const viewState = useDemoViewState()
const { records, isAdded, addPlatform } = useDemoSupplierBook()

const canManage = computed(() => can('SUPPLIERS_MANAGE'))

/* ---------------------------------------------------------------- filters */

type KindFilter = 'all' | MySupplierRecord['kind']
type SortKey = 'name' | 'lastPurchaseAt' | 'addedAt'

const query = ref('')
const debouncedQuery = refDebounced(query, 250)
const kind = ref<KindFilter>('all')
const categoryId = ref<string | null>('all')
const sort = ref<string | null>('name')

const normalize = (value: string): string => value.trim().toLowerCase().replaceAll('ё', 'е')

const kindOptions = computed(() => [
  { value: 'all', label: t('mySuppliers.filters.kind.all') },
  { value: 'PLATFORM', label: t('mySuppliers.kind.PLATFORM') },
  { value: 'PRIVATE', label: t('mySuppliers.kind.PRIVATE') },
])
const categoryOptions = computed(() => [
  { value: 'all', label: t('mySuppliers.filters.category.all') },
  ...demoCategories.map(category => ({ value: category.id, label: category.name })),
])
const sortOptions = computed(() => [
  { value: 'name', label: t('mySuppliers.filters.sort.name') },
  { value: 'lastPurchaseAt', label: t('mySuppliers.filters.sort.lastPurchaseAt') },
  { value: 'addedAt', label: t('mySuppliers.filters.sort.addedAt') },
])

type Entry = { record: MySupplierRecord, categories: string[], lastPurchase: string | null }

const entries = computed<Entry[]>(() => records.value.map(record => ({
  record,
  categories: record.categoryIds.map(categoryName),
  lastPurchase: lastPurchaseDate(record.supplierId),
})))

const visible = computed<Entry[]>(() => {
  const text = normalize(debouncedQuery.value)
  const filtered = entries.value.filter(({ record, categories }) => {
    if (kind.value !== 'all' && record.kind !== kind.value) {
      return false
    }
    if (categoryId.value && categoryId.value !== 'all' && !record.categoryIds.includes(categoryId.value)) {
      return false
    }
    return !text || normalize(`${record.name} ${categories.join(' ')}`).includes(text)
  })
  const key = (sort.value ?? 'name') as SortKey
  return filtered.toSorted((a, b) => {
    if (key === 'lastPurchaseAt') {
      // No purchase yet goes last: unknown is not «oldest».
      return (b.lastPurchase ?? '').localeCompare(a.lastPurchase ?? '') || a.record.name.localeCompare(b.record.name, 'ru')
    }
    if (key === 'addedAt') {
      return b.record.addedAt.localeCompare(a.record.addedAt)
    }
    return a.record.name.localeCompare(b.record.name, 'ru')
  })
})

const activeFilters = computed(() => {
  const chips: { id: string, label: string, remove: () => void }[] = []
  if (debouncedQuery.value.trim()) {
    const label = t('mySuppliers.filters.chipQuery', { query: debouncedQuery.value.trim() })
    chips.push({ id: 'q', label, remove: () => query.value = '' })
  }
  if (kind.value !== 'all') {
    chips.push({ id: 'kind', label: t(`mySuppliers.kind.${kind.value}`), remove: () => kind.value = 'all' })
  }
  if (categoryId.value && categoryId.value !== 'all') {
    chips.push({ id: 'category', label: categoryName(categoryId.value), remove: () => categoryId.value = 'all' })
  }
  return chips
})

const resetFilters = () => {
  query.value = ''
  kind.value = 'all'
  categoryId.value = 'all'
}

/* ---------------------------------------------------------------- add dialog */

const addOpen = ref(false)
const addQuery = ref('')

const platformChoices = computed(() => {
  const text = normalize(addQuery.value)
  return demoSuppliers
    .filter(supplier => !text || normalize(`${supplier.name} ${(supplier.categories ?? []).join(' ')}`).includes(text))
    .map(supplier => ({
      id: supplier.id,
      name: supplier.name,
      categories: (supplier.categories ?? []).join(' · '),
      added: isAdded(supplier.id),
    }))
})

const addSupplier = (supplierId: string, name: string) => {
  const record = addPlatform(supplierId)
  if (!record) {
    return
  }
  addOpen.value = false
  addQuery.value = ''
  toast({
    title: t('mySuppliers.mockToast'),
    description: t('mySuppliers.add.addedDemo', { name }),
    tone: 'info',
  })
}

/* ---------------------------------------------------------------- view helpers */

const offersText = (count: number): string =>
  count === 0 ? t('mySuppliers.card.offersNone') : t(`mySuppliers.card.offers.${pluralForm(count)}`, { count })

const contactName = (contact: { kind: string, label: string | null }): string =>
  contact.label ?? t(`mySuppliers.contactKind.${contact.kind}`)

const retry = () => router.replace({ query: { ...route.query, state: undefined } })
</script>

<template>
  <div>
    <OPageHeader
      :title="t('mySuppliers.title')"
      :description="t('mySuppliers.list.description')"
    >
      <template
        v-if="canManage"
        #actions
      >
        <OButton
          icon-left="plus"
          class="max-md:hidden"
          @click="addOpen = true"
        >
          {{ t('mySuppliers.add.button') }}
        </OButton>
      </template>
    </OPageHeader>

    <div class="flex flex-col gap-6">
      <OPrivacyNote variant="private-price">
        {{ t('mySuppliers.list.privacyDetail') }}
      </OPrivacyNote>

      <OAlert
        v-if="!canManage"
        tone="info"
      >
        {{ t('mySuppliers.readOnly') }}
      </OAlert>

      <!-- error -->
      <OAlert
        v-if="viewState === 'error'"
        tone="error"
        :title="t('mySuppliers.list.errorTitle')"
      >
        {{ t('mySuppliers.list.errorText') }}
        <template #actions>
          <OButton
            variant="secondary"
            size="sm"
            icon-left="refresh"
            @click="retry"
          >
            {{ t('mySuppliers.retry') }}
          </OButton>
        </template>
      </OAlert>

      <!-- loading -->
      <div
        v-else-if="viewState === 'loading'"
        class="grid grid-cols-[minmax(0,1fr)] gap-4 @3xl:grid-cols-2"
        aria-busy="true"
      >
        <p
          class="sr-only"
          role="status"
        >
          {{ t('common.loading') }}
        </p>
        <OCard
          v-for="index in 4"
          :key="index"
          aria-hidden="true"
        >
          <div class="flex items-center gap-3">
            <OSkeleton shape="circle" />
            <div class="flex flex-1 flex-col gap-2">
              <OSkeleton width="60%" />
              <OSkeleton width="40%" />
            </div>
          </div>
          <OSkeleton
            width="30%"
            height="1.5rem"
          />
          <OSkeleton width="80%" />
          <OSkeleton
            width="50%"
            height="2.25rem"
          />
        </OCard>
      </div>

      <!-- empty: nobody added yet -->
      <OEmptyState
        v-else-if="viewState === 'empty' || records.length === 0"
        icon="bookmark"
        :title="t('mySuppliers.list.emptyTitle')"
        :description="canManage ? t('mySuppliers.list.emptyText') : t('mySuppliers.list.emptyTextReadOnly')"
      >
        <template
          v-if="canManage"
          #actions
        >
          <OButton
            icon-left="plus"
            @click="addOpen = true"
          >
            {{ t('mySuppliers.add.button') }}
          </OButton>
          <OButton
            variant="secondary"
            to="/my-suppliers/new"
          >
            {{ t('mySuppliers.add.createPrivate') }}
          </OButton>
        </template>
      </OEmptyState>

      <template v-else>
        <!-- filters -->
        <section
          class="flex flex-col gap-4"
          :aria-label="t('mySuppliers.filters.title')"
        >
          <div class="grid grid-cols-[minmax(0,1fr)] gap-3 @3xl:grid-cols-[minmax(0,2fr)_minmax(0,1fr)_minmax(0,1fr)]">
            <OInput
              v-model="query"
              type="search"
              icon-left="search"
              clearable
              :label="t('mySuppliers.filters.search')"
              :placeholder="t('mySuppliers.filters.searchPlaceholder')"
            />
            <OSelect
              v-model="categoryId"
              :options="categoryOptions"
              :label="t('mySuppliers.filters.categoryLabel')"
            />
            <OSelect
              v-model="sort"
              :options="sortOptions"
              :label="t('mySuppliers.filters.sortLabel')"
            />
          </div>
          <OSegmented
            v-model="kind"
            :options="kindOptions"
            :label="t('mySuppliers.filters.kindLabel')"
            class="self-start max-w-full overflow-x-auto"
          />
          <div
            v-if="activeFilters.length"
            class="flex flex-wrap items-center gap-2"
          >
            <OChip
              v-for="chip in activeFilters"
              :key="chip.id"
              removable
              :remove-label="`${t('overlays.removeFilter')}: ${chip.label}`"
              @remove="chip.remove"
            >
              {{ chip.label }}
            </OChip>
            <OButton
              variant="ghost"
              size="sm"
              @click="resetFilters"
            >
              {{ t('mySuppliers.filters.reset') }}
            </OButton>
          </div>
        </section>

        <h2 class="sr-only">
          {{ t('mySuppliers.list.heading') }}
        </h2>
        <p
          class="text-sm text-muted"
          role="status"
        >
          {{ t('mySuppliers.list.count', { count: visible.length }) }}
        </p>

        <!-- nothing found -->
        <OEmptyState
          v-if="visible.length === 0"
          kind="nothing-found"
          :description="t('mySuppliers.list.nothingFound')"
        >
          <template #actions>
            <OButton
              variant="secondary"
              @click="resetFilters"
            >
              {{ t('mySuppliers.filters.reset') }}
            </OButton>
            <OButton
              v-if="canManage"
              variant="ghost"
              icon-left="plus"
              @click="addOpen = true"
            >
              {{ t('mySuppliers.add.button') }}
            </OButton>
          </template>
        </OEmptyState>

        <ul
          v-else
          class="grid grid-cols-[minmax(0,1fr)] gap-4 @3xl:grid-cols-2"
        >
          <li
            v-for="entry in visible"
            :key="entry.record.id"
            class="min-w-0"
          >
            <OCard
              as="article"
              interactive
              class="h-full"
              :aria-labelledby="`my-supplier-${entry.record.id}`"
            >
              <div class="flex min-w-0 items-start gap-3">
                <OAvatar
                  :name="entry.record.name"
                  size="lg"
                />
                <div class="min-w-0 flex-1">
                  <h3
                    :id="`my-supplier-${entry.record.id}`"
                    class="text-base leading-snug font-semibold wrap-break-word text-ink"
                  >
                    <NuxtLink
                      :to="`/my-suppliers/${entry.record.id}`"
                      class="rounded-field no-underline outline-none after:absolute after:inset-0 after:content-[''] after:rounded-component hover:underline focus-visible:after:ring-2 focus-visible:after:ring-focus"
                    >
                      {{ entry.record.name }}
                    </NuxtLink>
                  </h3>
                  <p class="mt-0.5 text-xs wrap-break-word text-muted">
                    {{ entry.categories.join(' · ') || t('mySuppliers.card.categoriesNone') }}
                  </p>
                </div>
              </div>

              <div class="flex flex-wrap gap-2">
                <OBadge
                  :tone="entry.record.kind === 'PLATFORM' ? 'info' : 'neutral'"
                  :icon="entry.record.kind === 'PLATFORM' ? 'store' : 'bookmark'"
                >
                  {{ t(`mySuppliers.kind.${entry.record.kind}`) }}
                </OBadge>
                <OBadge
                  v-if="entry.record.privateTerms"
                  tone="info"
                  icon="lock"
                >
                  {{ t('mySuppliers.card.privateTerms') }}
                </OBadge>
              </div>

              <dl class="grid gap-1.5 text-sm">
                <div class="flex items-baseline justify-between gap-4">
                  <dt class="text-muted">
                    {{ t('mySuppliers.card.privateOffers') }}
                  </dt>
                  <dd class="text-right text-ink">
                    {{ offersText(entry.record.offers.length) }}
                  </dd>
                </div>
                <div class="flex items-baseline justify-between gap-4">
                  <dt class="text-muted">
                    {{ t('mySuppliers.card.lastPurchase') }}
                  </dt>
                  <dd class="text-right text-ink">
                    {{ entry.lastPurchase ? formatDate(entry.lastPurchase) : t('mySuppliers.card.noPurchases') }}
                  </dd>
                </div>
              </dl>

              <div class="flex flex-col gap-1.5">
                <p class="text-xs font-semibold text-muted">
                  {{ t('mySuppliers.card.contacts') }}
                </p>
                <ul
                  v-if="entry.record.personalContacts.length"
                  class="relative z-10 flex flex-wrap gap-2"
                >
                  <li
                    v-for="contact in entry.record.personalContacts"
                    :key="contact.id"
                  >
                    <OButton
                      v-if="personalContactHref(contact)"
                      variant="tonal"
                      size="sm"
                      :icon-left="contactIcon[contact.kind]"
                      :href="personalContactHref(contact) ?? undefined"
                      :target="contact.kind === 'whatsapp' || contact.kind === 'telegram' ? '_blank' : undefined"
                      :rel="contact.kind === 'whatsapp' || contact.kind === 'telegram' ? 'noopener noreferrer' : undefined"
                      :aria-label="t('mySuppliers.card.contactFor', { kind: t(`mySuppliers.contactKind.${contact.kind}`), name: contactName(contact), supplier: entry.record.name })"
                    >
                      {{ t(`mySuppliers.contactKind.${contact.kind}`) }}
                    </OButton>
                  </li>
                </ul>
                <p
                  v-else
                  class="text-sm text-muted"
                >
                  {{ t('mySuppliers.card.contactsNone') }}
                </p>
              </div>
            </OCard>
          </li>
        </ul>
      </template>
    </div>

    <OMobileAction v-if="canManage && viewState !== 'error' && viewState !== 'loading'">
      <OButton
        block
        icon-left="plus"
        @click="addOpen = true"
      >
        {{ t('mySuppliers.add.button') }}
      </OButton>
    </OMobileAction>

    <ODialog
      v-model:open="addOpen"
      :title="t('mySuppliers.add.title')"
      :description="t('mySuppliers.add.description')"
    >
      <div class="flex flex-col gap-5">
        <section class="flex flex-col gap-3">
          <h3 class="text-sm font-semibold text-ink">
            {{ t('mySuppliers.add.platformHeading') }}
          </h3>
          <OInput
            v-model="addQuery"
            type="search"
            icon-left="search"
            clearable
            :label="t('mySuppliers.add.search')"
            :placeholder="t('mySuppliers.add.searchPlaceholder')"
          />
          <ul
            v-if="platformChoices.length"
            class="flex flex-col divide-y divide-line rounded-component border border-line"
          >
            <li
              v-for="choice in platformChoices"
              :key="choice.id"
              class="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 px-4 py-3"
            >
              <div class="min-w-0">
                <p class="font-semibold wrap-break-word text-ink">
                  {{ choice.name }}
                </p>
                <p class="text-xs wrap-break-word text-muted">
                  {{ choice.categories }}
                </p>
              </div>
              <OButton
                v-if="choice.added"
                variant="secondary"
                size="sm"
                icon-left="check"
                disabled
              >
                {{ t('mySuppliers.add.alreadyAdded') }}
              </OButton>
              <OButton
                v-else
                variant="tonal"
                size="sm"
                icon-left="plus"
                :aria-label="t('mySuppliers.add.addFor', { name: choice.name })"
                @click="addSupplier(choice.id, choice.name)"
              >
                {{ t('mySuppliers.add.addAction') }}
              </OButton>
            </li>
          </ul>
          <p
            v-else
            class="rounded-component bg-canvas p-3 text-sm text-muted"
          >
            {{ t('mySuppliers.add.nothingFound') }}
          </p>
        </section>

        <section class="flex flex-col gap-2 rounded-component bg-mint p-4">
          <h3 class="text-sm font-semibold text-ink">
            {{ t('mySuppliers.add.privateHeading') }}
          </h3>
          <p class="text-sm text-muted">
            {{ t('mySuppliers.add.privateText') }}
          </p>
          <OButton
            variant="secondary"
            size="sm"
            icon-right="arrow"
            to="/my-suppliers/new"
            class="self-start"
          >
            {{ t('mySuppliers.add.createPrivate') }}
          </OButton>
        </section>
      </div>
    </ODialog>
  </div>
</template>
