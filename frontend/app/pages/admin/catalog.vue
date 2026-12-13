<script setup lang="ts">
import type { AdminProduct } from '~/utils/api-types-admin'
import type { ProductReviewStatus } from '~/utils/api-types-catalog'
import { ALL, filterValue, triState, withAll } from '~/utils/admin-view'
import { adminProductName } from '~/utils/product-name'

/**
 * /admin/catalog (D-42, F-OPS-01, F-OPS-04): the product catalog. Search, category, review status and archived filters;
 * create and edit a card (names ru/kk, brand, category, attributes, synonyms, description, photo); archive and restore;
 * select several products and merge them into one chosen card. The queue of products created by suppliers stays in
 * «Модерация».
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
const { toast } = useToast()
const { report } = useAdminErrors()
const categories = useCategories()
useHead({ title: () => t('admin.catalog.title') })
useOperatorGuard()
const api = useAdminApi()

const list = useAdminList(
  query => api.products.list({
    q: query.q,
    categoryId: filterValue(query.categoryId),
    reviewStatus: filterValue<ProductReviewStatus>(query.reviewStatus),
    archived: triState(query.archived),
    sort: 'name',
    page: query.page,
    size: query.size,
  }),
  { q: '', categoryId: ALL, reviewStatus: ALL, archived: 'NO' },
)

const categoryOptions = computed(() => withAll(t('admin.catalog.allCategories'), categories.categories.value.map(item => ({ value: item.id, label: item.name }))))
const reviewOptions = computed(() => withAll(t('admin.catalog.allReview'), (['VERIFIED', 'UNREVIEWED'] as const).map(value => ({ value, label: t(`admin.catalog.review.${value}`) }))))
const archivedOptions = computed(() => [
  { value: 'NO', label: t('admin.catalog.activeOnly') },
  { value: 'YES', label: t('admin.catalog.archivedOnly') },
])
const columns = computed(() => [
  { key: 'name', label: t('admin.catalog.columns.name') },
  { key: 'categoryId', label: t('admin.catalog.columns.category') },
  { key: 'baseUnit', label: t('admin.catalog.columns.unit') },
  { key: 'reviewStatus', label: t('admin.catalog.columns.review') },
  { key: 'offersCount', label: t('admin.catalog.columns.offers') },
])
const categoryName = (id: string): string => categories.byId(id)?.name ?? '—'

/* ------------------------------------------------------------------ selection */

const selected = ref<string[]>([])
watch(() => list.items.value, (items) => {
  const ids = new Set(items.map(item => item.id))
  selected.value = selected.value.filter(id => ids.has(id))
})
const toggle = (product: AdminProduct, on: boolean | 'indeterminate') => {
  selected.value = on === true ? [...new Set([...selected.value, product.id])] : selected.value.filter(id => id !== product.id)
}
const selectedProducts = computed(() => list.items.value.filter(item => selected.value.includes(item.id)))

/* ------------------------------------------------------------------ dialogs and actions */

const formOpen = ref(false)
const editing = ref<AdminProduct | null>(null)
const openForm = (product: AdminProduct | null) => {
  editing.value = product
  formOpen.value = true
}
const mergeOpen = ref(false)

const busyId = ref<string | null>(null)
const setArchived = async (product: AdminProduct, archive: boolean) => {
  if (busyId.value) {
    return
  }
  busyId.value = product.id
  try {
    await (archive ? api.products.archive(product.id) : api.products.restore(product.id))
    toast({ title: archive ? t('admin.catalog.archivedToast') : t('admin.catalog.restoredToast'), tone: 'success' })
    await list.refresh()
  }
  catch (raised) {
    await report(raised, { reload: list.refresh, messages: { ARCHIVED_REFERENCE: t('admin.catalog.errors.mergedCannotRestore') } })
  }
  finally {
    busyId.value = null
  }
}
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="$t('admin.overview.eyebrow')"
      :title="$t('admin.catalog.title')"
      :description="$t('admin.catalog.description')"
    >
      <template #actions>
        <OButton
          variant="secondary"
          icon-left="shield"
          to="/admin/moderation"
        >
          {{ $t('admin.moderation.nav') }}
        </OButton>
        <OButton
          icon-left="plus"
          @click="openForm(null)"
        >
          {{ $t('admin.catalog.create') }}
        </OButton>
      </template>
    </OPageHeader>
    <div class="flex min-w-0 flex-col gap-5">
      <div class="grid min-w-0 grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <OInput
          v-model="list.filters.q"
          type="search"
          icon-left="search"
          clearable
          :label="$t('admin.common.search')"
          :placeholder="$t('admin.catalog.searchPlaceholder')"
        />
        <OSelect
          v-model="list.filters.categoryId"
          :label="$t('admin.catalog.columns.category')"
          :options="categoryOptions"
        />
        <OSelect
          v-model="list.filters.reviewStatus"
          :label="$t('admin.catalog.columns.review')"
          :options="reviewOptions"
        />
        <OSelect
          v-model="list.filters.archived"
          :label="$t('admin.catalog.archivedLabel')"
          :options="archivedOptions"
        />
      </div>

      <div
        v-if="selected.length > 0"
        class="flex min-w-0 flex-wrap items-center gap-3 rounded-component border border-line bg-mint p-3"
        role="region"
        :aria-label="$t('admin.catalog.selection')"
      >
        <span
          class="text-sm font-semibold text-ink"
          role="status"
        >{{ $t('admin.catalog.selected', { count: selected.length }) }}</span>
        <OButton
          size="sm"
          icon-left="compare"
          :disabled="selected.length < 2"
          @click="mergeOpen = true"
        >
          {{ $t('admin.catalog.mergeSelected') }}
        </OButton>
        <OButton
          size="sm"
          variant="ghost"
          @click="selected = []"
        >
          {{ $t('admin.catalog.clearSelection') }}
        </OButton>
        <span
          v-if="selected.length < 2"
          class="text-xs text-muted"
        >{{ $t('admin.catalog.mergeNeedsTwo') }}</span>
      </div>

      <OAdminList
        :columns="columns"
        :rows="list.items.value"
        :row-key="row => row.id"
        :caption="$t('admin.catalog.title')"
        :loading="list.pending.value"
        :error="list.error.value"
        :page="list.page.value"
        :size="list.size"
        :total="list.total.value"
        @retry="list.refresh()"
        @update:page="list.page.value = $event"
      >
        <template #cell-name="{ row }">
          <div class="flex min-w-0 items-start gap-3">
            <OCheckbox
              v-if="row.mergedIntoProductId === null"
              :label="$t('admin.catalog.selectFor', { name: adminProductName(row) })"
              :model-value="selected.includes(row.id)"
              class="shrink-0 [&_label]:sr-only"
              @update:model-value="toggle(row, $event)"
            />
            <span class="flex size-12 shrink-0 items-center justify-center overflow-hidden rounded-field border border-line bg-canvas text-muted">
              <img
                v-if="row.imageUrl"
                :src="row.imageUrl"
                alt=""
                loading="lazy"
                class="size-full object-cover"
              >
              <OIcon
                v-else
                name="package"
                :size="20"
              />
            </span>
            <span class="flex min-w-0 flex-col items-start gap-1">
              <span class="font-semibold wrap-break-word">{{ adminProductName(row) }}</span>
              <span class="flex flex-wrap gap-1">
                <OBadge
                  v-if="row.isDemo"
                  size="sm"
                  icon="spark"
                >{{ $t('admin.common.demo') }}</OBadge>
                <OBadge
                  v-if="row.mergedIntoProductId"
                  size="sm"
                >{{ $t('admin.catalog.merged') }}</OBadge>
              </span>
            </span>
          </div>
        </template>
        <template #cell-categoryId="{ row }">
          {{ categoryName(row.categoryId) }}
        </template>
        <template #cell-baseUnit="{ row }">
          {{ $t(`admin.catalog.units.${row.baseUnit}`) }}
        </template>
        <template #cell-reviewStatus="{ row }">
          <OBadge
            size="sm"
            :tone="row.reviewStatus === 'VERIFIED' ? 'success' : 'warn'"
          >
            {{ $t(`admin.catalog.review.${row.reviewStatus}`) }}
          </OBadge>
        </template>
        <template #cell-offersCount="{ row }">
          <NuxtLink
            :to="`/admin/offers?productId=${row.id}`"
            class="text-action underline-offset-2 hover:underline"
          >
            {{ row.offersCount }}
          </NuxtLink>
        </template>
        <template #actions="{ row }">
          <OButton
            size="sm"
            variant="secondary"
            :aria-label="$t('admin.catalog.editFor', { name: adminProductName(row) })"
            @click="openForm(row)"
          >
            {{ $t('admin.common.edit') }}
          </OButton>
          <OButton
            v-if="row.mergedIntoProductId === null && list.filters.archived === 'NO'"
            size="sm"
            variant="secondary"
            :loading="busyId === row.id"
            :aria-label="$t('admin.catalog.archiveFor', { name: adminProductName(row) })"
            @click="setArchived(row, true)"
          >
            {{ $t('admin.catalog.archive') }}
          </OButton>
          <OButton
            v-else-if="row.mergedIntoProductId === null"
            size="sm"
            :loading="busyId === row.id"
            :aria-label="$t('admin.catalog.restoreFor', { name: adminProductName(row) })"
            @click="setArchived(row, false)"
          >
            {{ $t('admin.catalog.restore') }}
          </OButton>
        </template>
      </OAdminList>
    </div>

    <OAdminProductDialog
      v-model:open="formOpen"
      :api="api"
      :product="editing"
      @saved="list.refresh()"
      @stale="list.refresh()"
    />
    <OAdminProductsMergeDialog
      v-model:open="mergeOpen"
      :api="api"
      :products="selectedProducts"
      @done="selected = []; list.refresh()"
    />
  </div>
</template>
