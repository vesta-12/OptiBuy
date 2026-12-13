<script setup lang="ts">
import { useDebounceFn } from '@vueuse/core'
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'
import { toApiError } from '~/utils/api-client'
import type { AdminProduct } from '~/utils/api-types-admin'
import type { AdminOffer, AdminOfferStatus, OfferProblem } from '~/utils/api-types-admin-platform'
import { ALL, filterValue, withAll } from '~/utils/admin-view'
import { applyServerErrors } from '~/utils/forms'
import { formatDateTime, formatMoney } from '~/utils/format'
import { adminProductName } from '~/utils/product-name'

/**
 * /admin/offers (D-42): public supplier offers. Filters: search, supplier (from a link), status and the problem filter
 * (no price, no availability, no product). The operator edits the title, price, availability and linked product, and
 * archives or publishes. Private price lists are not here: the server answers 404 for them. An unknown price is shown
 * as unknown, never as 0.
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
const route = useRoute()
const { toast } = useToast()
const { report } = useAdminErrors()
useHead({ title: () => t('admin.offers.title') })
useOperatorGuard()
const api = useAdminApi()

const supplierId = routeParam(route.query.supplierId)
const productId = routeParam(route.query.productId)
const list = useAdminList(
  query => api.offers.list({
    q: query.q,
    supplierId,
    productId,
    status: filterValue<AdminOfferStatus>(query.status),
    problem: filterValue<OfferProblem>(query.problem),
    sort: 'updatedAt',
    page: query.page,
    size: query.size,
  }),
  { q: '', status: ALL, problem: routeParam(route.query.problem) ?? ALL },
)
const statusOptions = computed(() => withAll(t('admin.offers.allStatuses'), (['DRAFT', 'PUBLISHED', 'ARCHIVED'] as const).map(value => ({ value, label: t(`admin.offers.status.${value}`) }))))
const problemOptions = computed(() => withAll(t('admin.offers.allProblems'), (['PRICE_UNKNOWN', 'AVAILABILITY_UNKNOWN', 'UNMATCHED'] as const).map(value => ({ value, label: t(`admin.offers.problem.${value}`) }))))
const columns = computed(() => [
  { key: 'title', label: t('admin.offers.columns.title') },
  { key: 'supplierName', label: t('admin.offers.columns.supplier') },
  { key: 'productName', label: t('admin.offers.columns.product') },
  { key: 'price', label: t('admin.offers.columns.price') },
  { key: 'availability', label: t('admin.offers.columns.availability') },
  { key: 'status', label: t('admin.offers.columns.status') },
])
const priceText = (offer: AdminOffer): string | null => formatMoney(offer.price.amount)
const problems = (offer: AdminOffer): OfferProblem[] => [
  ...(offer.price.amount === null ? ['PRICE_UNKNOWN' as const] : []),
  ...(offer.availability === 'UNKNOWN' ? ['AVAILABILITY_UNKNOWN' as const] : []),
  ...(offer.productId === null ? ['UNMATCHED' as const] : []),
]
const statusTone = (status: AdminOfferStatus) => (status === 'PUBLISHED' ? 'success' : status === 'ARCHIVED' ? 'neutral' : 'warn')

/* ------------------------------------------------------------------ archive / publish */

const busyId = ref<string | null>(null)
const setStatus = async (offer: AdminOffer, publish: boolean) => {
  if (busyId.value) {
    return
  }
  busyId.value = offer.id
  try {
    await (publish ? api.offers.publish(offer.id) : api.offers.archive(offer.id))
    toast({ title: publish ? t('admin.offers.publishedToast') : t('admin.offers.archivedToast'), tone: 'success' })
    await list.refresh()
  }
  catch (raised) {
    await report(raised, { reload: list.refresh })
  }
  finally {
    busyId.value = null
  }
}

/* ------------------------------------------------------------------ edit */

const editing = ref<AdminOffer | null>(null)
const editOpen = ref(false)
const schema = z.object({
  title: z.string().trim().min(1, t('admin.offers.errors.title')).max(300, t('admin.accountForm.errors.max')),
  amount: z.string().trim().refine(value => value === '' || (/^\d{1,9}([.,]\d{1,2})?$/.test(value) && Number(value.replace(',', '.')) > 0), t('admin.offers.errors.price')),
  availability: z.string(),
})
const values = (offer: AdminOffer | null) => ({
  title: offer?.title ?? '',
  amount: offer?.price.amount?.amount ?? '',
  availability: offer?.availability ?? 'UNKNOWN',
})
const linked = ref<{ id: string | null, name: string | null }>({ id: null, name: null })

const form = useForm({
  defaultValues: values(null),
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    const offer = editing.value
    if (!offer) {
      return
    }
    const amount = value.amount.trim().replace(',', '.')
    try {
      await api.offers.update(offer.id, {
        title: value.title.trim(),
        ...(amount !== '' && amount !== offer.price.amount?.amount ? { price: { amount, currency: 'KZT' as const } } : {}),
        ...(value.availability !== offer.availability ? { availability: value.availability } : {}),
        ...(linked.value.id !== offer.productId ? { productId: linked.value.id } : {}),
        version: offer.version,
      })
      editOpen.value = false
      toast({ title: t('admin.offers.savedToast'), tone: 'success' })
      await list.refresh()
    }
    catch (raised) {
      const error = toApiError(raised)
      if (error.problem?.errors?.length) {
        applyServerErrors(form, error.problem)
      }
      else if (await report(error, { reload: list.refresh })) {
        editOpen.value = false
      }
    }
  },
})
const openEdit = (offer: AdminOffer) => {
  editing.value = offer
  form.reset(values(offer))
  linked.value = { id: offer.productId, name: offer.productName }
  productQuery.value = ''
  productResults.value = null
  editOpen.value = true
}
const availabilityOptions = computed(() => (['CONFIRMED', 'UNKNOWN', 'ABSENT'] as const).map(value => ({ value, label: t(`admin.offers.availability.${value}`) })))

const productQuery = ref('')
const productResults = shallowRef<AdminProduct[] | null>(null)
const productSearching = ref(false)
let ticket = 0
const searchProducts = useDebounceFn(async (text: string) => {
  ticket += 1
  const mine = ticket
  if (text.trim().length < 2) {
    productResults.value = null
    return
  }
  productSearching.value = true
  try {
    const page = await api.products.list({ q: text, size: 6, sort: 'name' })
    if (mine === ticket) {
      productResults.value = page.items.filter(item => item.mergedIntoProductId === null)
    }
  }
  catch {
    if (mine === ticket) {
      productResults.value = []
    }
  }
  finally {
    productSearching.value = false
  }
}, 300)
watch(productQuery, text => void searchProducts(text))
const pickProduct = (product: AdminProduct) => {
  linked.value = { id: product.id, name: adminProductName(product) }
  productResults.value = null
  productQuery.value = ''
}
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="$t('admin.overview.eyebrow')"
      :title="$t('admin.offers.title')"
      :description="$t('admin.offers.description')"
    />
    <div class="flex min-w-0 flex-col gap-5">
      <OAlert
        v-if="supplierId || productId"
        tone="info"
      >
        {{ $t('admin.offers.supplierFilter') }}
        <template #actions>
          <OButton
            variant="secondary"
            size="sm"
            to="/admin/offers"
          >
            {{ $t('admin.common.resetFilters') }}
          </OButton>
        </template>
      </OAlert>
      <div class="grid min-w-0 grid-cols-1 gap-3 sm:grid-cols-3">
        <OInput
          v-model="list.filters.q"
          type="search"
          icon-left="search"
          clearable
          :label="$t('admin.common.search')"
          :placeholder="$t('admin.offers.searchPlaceholder')"
        />
        <OSelect
          v-model="list.filters.status"
          :label="$t('admin.offers.statusLabel')"
          :options="statusOptions"
        />
        <OSelect
          v-model="list.filters.problem"
          :label="$t('admin.offers.problemLabel')"
          :options="problemOptions"
        />
      </div>
      <OAdminList
        :columns="columns"
        :rows="list.items.value"
        :row-key="row => row.id"
        :caption="$t('admin.offers.title')"
        :loading="list.pending.value"
        :error="list.error.value"
        :page="list.page.value"
        :size="list.size"
        :total="list.total.value"
        @retry="list.refresh()"
        @update:page="list.page.value = $event"
      >
        <template #cell-title="{ row }">
          <div class="flex min-w-0 flex-col items-start gap-1">
            <span class="font-semibold wrap-break-word">{{ row.title }}</span>
            <span
              v-if="row.brand"
              class="text-xs text-muted"
            >{{ row.brand }}</span>
            <span class="flex flex-wrap gap-1">
              <OBadge
                v-if="row.isDemo"
                size="sm"
                icon="spark"
              >{{ $t('admin.common.demo') }}</OBadge>
              <OBadge
                v-for="problem in problems(row)"
                :key="problem"
                tone="warn"
                size="sm"
              >{{ $t(`admin.offers.problem.${problem}`) }}</OBadge>
            </span>
          </div>
        </template>
        <template #cell-supplierName="{ row }">
          <NuxtLink
            :to="`/admin/suppliers/${row.supplierId}`"
            class="wrap-break-word text-action underline-offset-2 hover:underline"
          >
            {{ row.supplierName }}
          </NuxtLink>
        </template>
        <template #cell-productName="{ row }">
          <span
            v-if="row.productName"
            class="wrap-break-word"
          >{{ row.productName }}</span>
          <span
            v-else
            class="text-muted italic"
          >{{ $t('admin.offers.noProduct') }}</span>
        </template>
        <template #cell-price="{ row }">
          <span
            v-if="priceText(row)"
            class="whitespace-nowrap"
          >{{ priceText(row) }}</span>
          <span
            v-else
            class="text-muted italic"
          >{{ $t('admin.offers.priceUnknown') }}</span>
        </template>
        <template #cell-availability="{ row }">
          {{ $te(`admin.offers.availability.${row.availability}`) ? $t(`admin.offers.availability.${row.availability}`) : row.availability }}
        </template>
        <template #cell-status="{ row }">
          <OBadge
            :tone="statusTone(row.status)"
            size="sm"
          >
            {{ $t(`admin.offers.status.${row.status}`) }}
          </OBadge>
          <span class="mt-1 block text-xs text-muted">{{ formatDateTime(row.updatedAt) }}</span>
        </template>
        <template #actions="{ row }">
          <OButton
            size="sm"
            variant="secondary"
            :aria-label="$t('admin.offers.editFor', { name: row.title })"
            @click="openEdit(row)"
          >
            {{ $t('admin.common.edit') }}
          </OButton>
          <OButton
            v-if="row.status === 'PUBLISHED'"
            size="sm"
            variant="secondary"
            :loading="busyId === row.id"
            :aria-label="$t('admin.offers.archiveFor', { name: row.title })"
            @click="setStatus(row, false)"
          >
            {{ $t('admin.offers.archive') }}
          </OButton>
          <OButton
            v-else
            size="sm"
            :loading="busyId === row.id"
            :aria-label="$t('admin.offers.publishFor', { name: row.title })"
            @click="setStatus(row, true)"
          >
            {{ $t('admin.offers.publish') }}
          </OButton>
        </template>
      </OAdminList>
    </div>

    <ODialog
      v-model:open="editOpen"
      size="lg"
      :title="$t('admin.offers.editTitle')"
      :description="$t('admin.offers.editDescription')"
    >
      <OForm
        id="offer-edit-form"
        :form="form"
        class="gap-4"
      >
        <OFormInput
          name="title"
          :label="$t('admin.offers.columns.title')"
          required
        />
        <OFormInput
          name="amount"
          inputmode="decimal"
          suffix="₸"
          :label="$t('admin.offers.columns.price')"
          :hint="$t('admin.offers.priceHint')"
        />
        <OFormSelect
          name="availability"
          :label="$t('admin.offers.columns.availability')"
          :options="availabilityOptions"
        />
        <div class="flex min-w-0 flex-col gap-2">
          <span class="text-sm font-semibold text-ink">{{ $t('admin.offers.columns.product') }}</span>
          <p class="text-sm wrap-break-word">
            <template v-if="linked.id">
              {{ linked.name ?? linked.id }}
            </template>
            <span
              v-else
              class="text-muted italic"
            >{{ $t('admin.offers.noProduct') }}</span>
          </p>
          <div v-if="linked.id">
            <OButton
              variant="ghost"
              size="sm"
              @click="linked = { id: null, name: null }"
            >
              {{ $t('admin.offers.unlink') }}
            </OButton>
          </div>
          <OInput
            v-model="productQuery"
            type="search"
            icon-left="search"
            :label="$t('admin.offers.findProduct')"
            :hint="$t('admin.offers.findProductHint')"
          />
          <p
            v-if="productSearching"
            class="text-sm text-muted"
            role="status"
          >
            {{ $t('common.loading') }}
          </p>
          <p
            v-else-if="productResults && productResults.length === 0"
            class="text-sm text-muted"
          >
            {{ $t('admin.offers.nothingFound') }}
          </p>
          <ul
            v-else-if="productResults"
            class="flex flex-col gap-2"
            :aria-label="$t('admin.offers.findProduct')"
          >
            <li
              v-for="product in productResults"
              :key="product.id"
            >
              <button
                type="button"
                class="w-full rounded-field border border-line bg-surface p-2.5 text-left text-sm hover:bg-tint focus-visible:outline-2 focus-visible:outline-focus"
                @click="pickProduct(product)"
              >
                {{ adminProductName(product) }}
              </button>
            </li>
          </ul>
        </div>
      </OForm>
      <template #footer>
        <OButton
          variant="secondary"
          @click="editOpen = false"
        >
          {{ $t('admin.common.cancel') }}
        </OButton>
        <OButton
          type="submit"
          form="offer-edit-form"
        >
          {{ $t('admin.common.save') }}
        </OButton>
      </template>
    </ODialog>
  </div>
</template>
