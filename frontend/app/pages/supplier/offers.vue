<script setup lang="ts">
import { useDebounceFn } from '@vueuse/core'
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import type { OfferStatus, SupplierProductPick, PublishResult, SupplierOffer } from '~/utils/api-types-supplier'
import { toApiError } from '~/utils/api-client'
import { formatConstraintDate } from '~/utils/catalog-view'
import { formatDate, formatMoney } from '~/utils/format'
import { formatQuantityNumber, parseDecimalField } from '~/utils/quantity'
import type { IconName } from '~/utils/icons'
import type { StatusTone } from '~/utils/status'
import {
  MEASURE_UNITS,
  NONE,
  PACK_KINDS,
  PRICE_BASES,
  WEIGHT_BASES,
  blankOfferForm,
  contentNumber,
  hasValidDecimals,
  isOfferExpired,
  isOfferOnModeration,
  isPackValid,
  newOfferInput,
  offerFormToInput,
  offerPublishIssues,
  offerToFormValues,
  priceBasisProp,
  publishCodeKey,
  supplierPackTotal,
  type OfferFormValues,
} from '~/utils/supplier-view'
import { productDisplayName } from '~/utils/product-name'

/**
 * Предложения поставщика (S-03, D-08, D-09, F-SUP-04, F-SUP-05) на настоящем API. Список с поиском,
 * фильтрами и групповыми действиями: опубликовать, подтвердить актуальность, в архив. Цена всегда с
 * основанием («за упаковку» или за единицу), выбранным явно; пустая цена — «цена по запросу», а не 0.
 * Редактируют CATALOG_MANAGE. Публикацию решает сервер: причины отказа приходят кодами.
 */
definePageMeta({ layout: 'supplier' })

const PAGE_SIZE = 20
const STATUS_FILTERS = ['all', 'DRAFT', 'PUBLISHED', 'ARCHIVED'] as const

const { t, te } = useI18n()
useHead({ title: () => t('supplierCabinet.offers.title') })

const route = useRoute()
const { can } = useSession()
const { toast } = useToast()
const { handle } = useErrorHandling()
const format = useSupplierFormat()
const categories = useCategories()
const supplierProfile = useOwnSupplierProfile()
const productApi = useSupplierProducts()

const canEdit = computed(() => can('CATALOG_MANAGE'))
const verified = computed(() => supplierProfile.verified.value)
const profileKnown = computed(() => supplierProfile.profile.value !== null)

const todayIso = new Date().toISOString().slice(0, 10)

/* ------------------------------------------------------------------ filters (server-side) */

const queryFlag = (key: string) => route.query[key] === '1'

const search = ref(typeof route.query.q === 'string' ? route.query.q : '')
const searchApplied = ref(search.value)
const statusFilter = ref<string>(
  typeof route.query.status === 'string' && (STATUS_FILTERS as readonly string[]).includes(route.query.status) ? route.query.status : 'all',
)
const categoryFilter = ref<string>(typeof route.query.categoryId === 'string' ? route.query.categoryId : 'all')
const needsUpdateOnly = ref(queryFlag('needsUpdate'))
const unmatchedOnly = ref(queryFlag('unmatched'))
const pageIndex = ref(0)

const applySearch = useDebounceFn((value: string) => {
  searchApplied.value = value
}, 350)
watch(search, value => applySearch(value))
watch([searchApplied, statusFilter, categoryFilter, needsUpdateOnly, unmatchedOnly], () => {
  pageIndex.value = 0
})

const offersState = useSupplierOffers(() => ({
  q: searchApplied.value,
  status: statusFilter.value === 'all' ? undefined : statusFilter.value as OfferStatus,
  categoryId: categoryFilter.value === 'all' ? undefined : categoryFilter.value,
  needsUpdate: needsUpdateOnly.value,
  unmatched: unmatchedOnly.value,
  page: pageIndex.value,
  size: PAGE_SIZE,
  sort: 'title',
}))

const offers = computed<SupplierOffer[]>(() => offersState.page.value?.items ?? [])
const totalElements = computed(() => offersState.page.value?.totalElements ?? 0)
const loading = computed(() => offersState.pending.value && offersState.page.value === null)
const failed = computed(() => offersState.error.value !== null)

useTour('supplier-offers', { ready: () => !loading.value && !failed.value && offers.value.length > 0 })

const statusOptions = computed(() => STATUS_FILTERS.map(value => ({ value, label: t(`supplierCabinet.offers.statusFilter.${value}`) })))
const categoryOptions = computed(() => [
  { value: 'all', label: t('supplierCabinet.offers.allCategories') },
  ...categories.categories.value.map(category => ({ value: category.id, label: category.name })),
])
const categoryName = (id: string | null): string | null => categories.byId(id)?.name ?? null

const hasActiveFilters = computed(() => search.value.trim() !== '' || statusFilter.value !== 'all' || categoryFilter.value !== 'all'
  || needsUpdateOnly.value || unmatchedOnly.value)
const resetFilters = () => {
  search.value = ''
  searchApplied.value = ''
  statusFilter.value = 'all'
  categoryFilter.value = 'all'
  needsUpdateOnly.value = false
  unmatchedOnly.value = false
}

/* ------------------------------------------------------------------ view-models */

type OfferView = {
  id: string
  offer: SupplierOffer
  pack: string
  /** «6 л» for a multi-item pack, so the cafe's volume is clear at a glance; `null` for a single item. */
  total: string | null
  expired: boolean
  issues: string[]
  missingDocs: string[]
  match: 'matched' | 'pending' | 'unmatched'
  /** D-32: the product waits for the operator, cafes do not see the offer yet. */
  onModeration: boolean
}

const toView = (offer: SupplierOffer): OfferView => ({
  id: offer.id,
  offer,
  pack: format.packLabel(offer.pack),
  total: isPackValid(offer.pack) && offer.pack.innerCount > 1
    ? `${format.number(supplierPackTotal(offer.pack).value)} ${format.unitLabel(supplierPackTotal(offer.pack).unit)}`
    : null,
  expired: isOfferExpired(offer),
  // Reasons publication would be rejected are shown for every offer that is not published yet; the server decides.
  issues: offer.status === 'PUBLISHED' || offer.status === 'ARCHIVED' || !profileKnown.value ? [] : offerPublishIssues(offer, verified.value),
  missingDocs: offer.missingDocuments.map(type => (te(`supplierCabinet.docTypes.${type}`) ? t(`supplierCabinet.docTypes.${type}`) : type)),
  match: offer.productId === null ? 'unmatched' : offer.matchReview === 'PENDING_REVIEW' ? 'pending' : 'matched',
  onModeration: isOfferOnModeration(offer),
})

const views = computed(() => offers.value.map(toView))

const statusMeta: Record<OfferStatus, { tone: StatusTone, icon: IconName }> = {
  DRAFT: { tone: 'neutral', icon: 'clipboard' },
  PUBLISHED: { tone: 'success', icon: 'eye' },
  ARCHIVED: { tone: 'neutral', icon: 'folder' },
}
const matchMeta = {
  matched: { tone: 'neutral', icon: 'check' },
  pending: { tone: 'info', icon: 'clock' },
  unmatched: { tone: 'warn', icon: 'question' },
} as const satisfies Record<OfferView['match'], { tone: StatusTone, icon: IconName }>

const columns = computed(() => [
  { key: 'title', label: t('supplierCabinet.offers.columns.title') },
  { key: 'price', label: t('supplierCabinet.offers.columns.packPrice') },
  { key: 'status', label: t('supplierCabinet.offers.columns.status') },
  { key: 'actuality', label: t('supplierCabinet.offers.columns.actuality') },
  { key: 'actions', label: t('supplierCabinet.offers.columns.actions'), align: 'end' as const },
])

/* ------------------------------------------------------------------ selection and bulk actions */

const selected = ref<string[]>([])
watch(offers, (next) => {
  const visible = new Set(next.map(offer => offer.id))
  selected.value = selected.value.filter(id => visible.has(id))
})
const allChecked = computed<boolean | 'indeterminate'>(() => {
  const count = offers.value.filter(offer => selected.value.includes(offer.id)).length
  return count === 0 ? false : count === offers.value.length ? true : 'indeterminate'
})
const toggleAll = (value: boolean | 'indeterminate') => {
  selected.value = value === true ? offers.value.map(offer => offer.id) : []
}
const toggleOne = (id: string, value: boolean | 'indeterminate') => {
  selected.value = value === true ? [...new Set([...selected.value, id])] : selected.value.filter(item => item !== id)
}

const busy = ref(false)
const publishResult = ref<PublishResult | null>(null)
const titleOf = (offerId: string): string => offers.value.find(offer => offer.id === offerId)?.title ?? offerId

const publishSelected = async () => {
  const ids = selected.value.filter(id => offers.value.find(offer => offer.id === id)?.status !== 'PUBLISHED')
  if (ids.length === 0 || busy.value) {
    return
  }
  busy.value = true
  try {
    const result = await offersState.publish(ids)
    publishResult.value = result
    selected.value = []
    toast({
      title: t('supplierCabinet.offers.publish.toast', { count: result.published.length }),
      tone: result.rejected.length > 0 ? 'warn' : 'success',
    })
  }
  catch (error) {
    handle(error)
  }
  finally {
    busy.value = false
  }
}

/* confirm actuality (F-SUP-05) */

const confirmOpen = ref(false)
const KEEP = 'keep'
const confirmSchema = z.object({
  availability: z.string(),
  validUntil: z.string().refine(value => value === '' || value >= todayIso, t('supplierCabinet.offers.confirm.errors.past')),
})
const confirmForm = useForm({
  defaultValues: { availability: KEEP, validUntil: '' },
  validators: { onBlur: confirmSchema, onSubmit: confirmSchema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    const ids = selected.value
    try {
      await offersState.confirm(ids, {
        ...(value.availability === KEEP ? {} : { availability: value.availability as 'CONFIRMED' | 'UNKNOWN' | 'ABSENT' }),
        ...(value.validUntil === '' ? {} : { priceValidUntil: value.validUntil }),
      })
      confirmOpen.value = false
      selected.value = []
      toast({ title: t('supplierCabinet.offers.confirm.toast', { count: ids.length }), tone: 'success' })
    }
    catch (error) {
      handle(error, { form: confirmForm })
    }
  },
})
const confirmSubmitting = useSelector(confirmForm.store, state => state.isSubmitting)
const availabilityChoices = computed(() => [
  { value: KEEP, label: t('supplierCabinet.offers.confirm.keep') },
  ...(['CONFIRMED', 'UNKNOWN', 'ABSENT'] as const).map(value => ({ value, label: t(`supplierCabinet.availability.${value}`) })),
])

/* archive */

const archiveOpen = ref(false)
const archiving = ref(false)
const archiveSelected = async () => {
  const ids = selected.value
  archiving.value = true
  try {
    await offersState.archive(ids)
    archiveOpen.value = false
    selected.value = []
    toast({ title: t('supplierCabinet.offers.archive.toast', { count: ids.length }), tone: 'success' })
  }
  catch (error) {
    archiveOpen.value = false
    handle(error)
  }
  finally {
    archiving.value = false
  }
}

/* ------------------------------------------------------------------ create / edit */

const sheetOpen = ref(false)
const editingId = ref<string | null>(null)
const editingOffer = computed(() => offers.value.find(offer => offer.id === editingId.value) ?? null)
/** D-32: a new offer is made in two steps — the product, then the offer itself. */
const sheetStep = ref<'product' | 'offer'>('product')
const chosenProduct = ref<SupplierProductPick | null>(null)

const schema = z.object({
  title: z.string().trim().min(1, t('supplierCabinet.offers.errors.title')).max(120, t('supplierCabinet.offers.errors.titleMax')),
  brand: z.string().max(60),
  categoryId: z.string(),
  packKind: z.string(),
  innerCount: z.number().int(t('supplierCabinet.offers.errors.innerCount')).min(1, t('supplierCabinet.offers.errors.innerCount')).nullable()
    .refine(value => value !== null, t('supplierCabinet.offers.errors.innerCount')),
  contentValue: z.string().refine(value => Number(value.replace(',', '.')) > 0, t('supplierCabinet.offers.errors.contentValue')),
  contentUnit: z.string(),
  amount: z.number().positive(t('supplierCabinet.offers.errors.amount')).refine(hasValidDecimals, t('supplierCabinet.offers.errors.amount')).nullable(),
  basis: z.string(),
  availability: z.string(),
  validUntil: z.string().refine(value => value === '' || value >= todayIso, t('supplierCabinet.offers.errors.validUntil')),
  soldByWeight: z.boolean(),
  weightStep: z.string(),
  weightMin: z.string(),
}).superRefine((value, ctx) => {
  if (value.soldByWeight) {
    // D-33: a weighed offer is priced per kg or per litre; step > 0 and minimum >= step.
    if (!WEIGHT_BASES.includes(value.basis as never)) {
      ctx.addIssue({ code: 'custom', path: ['basis'], message: t('supplierCabinet.offers.errors.weightBasis') })
    }
    const step = parseDecimalField(value.weightStep)
    if (step === null) {
      ctx.addIssue({ code: 'custom', path: ['weightStep'], message: t('supplierCabinet.offers.errors.weightStep') })
    }
    const min = value.weightMin.trim() === '' ? step : parseDecimalField(value.weightMin)
    if (min === null || (step !== null && min < step)) {
      ctx.addIssue({ code: 'custom', path: ['weightMin'], message: t('supplierCabinet.offers.errors.weightMin') })
    }
  }
  // The basis is never inferred: with a price the supplier says what it is for.
  if (value.amount !== null && value.basis === NONE) {
    ctx.addIssue({ code: 'custom', path: ['basis'], message: t('supplierCabinet.offers.errors.basis') })
  }
})

const form = useForm({
  defaultValues: blankOfferForm() as OfferFormValues,
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    const existing = editingOffer.value
    const input = offerFormToInput(value, Boolean(existing?.productId))
    if (!existing && !chosenProduct.value) {
      return
    }
    try {
      if (existing) {
        await offersState.update(existing, input)
      }
      else if (chosenProduct.value) {
        await offersState.create(newOfferInput(value, chosenProduct.value.id))
      }
      sheetOpen.value = false
      toast({ title: t(existing ? 'supplierCabinet.offers.saved.updated' : 'supplierCabinet.offers.saved.created'), tone: 'success' })
    }
    catch (error) {
      const apiError = toApiError(error)
      handle(apiError, { form, messages: { PRODUCT_NOT_REVIEWED: t('supplierCabinet.offers.errors.productNotReviewed') } })
      if (apiError.code === 'CONCURRENT_MODIFICATION') {
        sheetOpen.value = false
        await offersState.refresh()
      }
    }
  },
})

const formSubmitting = useSelector(form.store, state => state.isSubmitting)
const packSignature = useSelector(form.store, state => `${state.values.packKind}|${state.values.innerCount}|${state.values.contentValue}|${state.values.contentUnit}`)
const amountValue = useSelector(form.store, state => state.values.amount)
const soldByWeight = useSelector(form.store, state => state.values.soldByWeight)
const weightSignature = useSelector(form.store, state => `${state.values.weightStep}|${state.values.weightMin}|${state.values.basis}`)

// Switching «на развес» on moves the basis to kg when it was not a weight basis (litres stay selectable).
watch(soldByWeight, (on) => {
  if (on && !WEIGHT_BASES.includes(form.getFieldValue('basis') as never)) {
    form.setFieldValue('basis', 'KG')
  }
})
const packPreview = computed(() => {
  const [kind, count, value, unit] = packSignature.value.split('|')
  const pack = { kind: kind as never, innerCount: Number(count), content: { value: value ?? '', unit: unit as never }, label: null }
  return isPackValid(pack) && Number.isFinite(contentNumber(pack)) ? format.packEquation(pack) : t('supplierCabinet.offers.form.packIncomplete')
})

/** «Кафе будут заказывать …»: how the sale unit looks to a cafe, from the current form values. */
const saleUnitPreview = computed(() => {
  if (soldByWeight.value) {
    const [stepText = '', minText = '', basis = 'KG'] = weightSignature.value.split('|')
    const step = parseDecimalField(stepText)
    const min = minText.trim() === '' ? step : parseDecimalField(minText)
    return step === null || min === null
      ? t('supplierCabinet.offers.form.weight.previewIncomplete')
      : t('supplierCabinet.offers.form.weight.previewWeight', {
          unit: basis === 'L' ? t('supplierCabinet.offers.form.weight.unitL') : t('supplierCabinet.offers.form.weight.unitKg'),
          step: formatQuantityNumber(step),
          min: formatQuantityNumber(min),
        })
  }
  const amount = amountValue.value
  return amount === null
    ? t('supplierCabinet.offers.form.weight.previewPackNoPrice', { pack: packPreview.value })
    : t('supplierCabinet.offers.form.weight.previewPack', { pack: packPreview.value, price: formatMoney({ amount: String(amount), currency: 'KZT' }) ?? '' })
})

const openEditor = (offer: SupplierOffer | null) => {
  editingId.value = offer?.id ?? null
  chosenProduct.value = null
  sheetStep.value = offer ? 'offer' : 'product'
  form.reset(offer ? offerToFormValues(offer) : blankOfferForm())
  sheetOpen.value = true
}

/** Step 1 → step 2: the product gives the offer its name, category and brand; the pack unit starts at the product's own. */
const chooseProduct = (product: SupplierProductPick) => {
  chosenProduct.value = product
  const blank = blankOfferForm()
  form.reset({
    ...blank,
    title: product.name,
    brand: '',
    categoryId: product.categoryId,
    contentUnit: (MEASURE_UNITS as string[]).includes(product.baseUnit) ? product.baseUnit : blank.contentUnit,
  })
  sheetStep.value = 'offer'
}
const changeProduct = () => {
  chosenProduct.value = null
  sheetStep.value = 'product'
}
const sheetTitle = computed(() => {
  if (editingOffer.value) {
    return t('supplierCabinet.offers.form.titleEdit')
  }
  return sheetStep.value === 'product' ? t('supplierCabinet.offers.form.titleProduct') : t('supplierCabinet.offers.form.titleNew')
})
const sheetDescription = computed(() => (sheetStep.value === 'product' && !editingOffer.value
  ? t('supplierCabinet.offers.form.descriptionProduct')
  : t('supplierCabinet.offers.form.description')))
/** With a product from the catalog the name, category and brand of the offer are the product's. */
const productFixed = computed(() => chosenProduct.value !== null && editingOffer.value === null)

onMounted(() => {
  if (route.query.new === '1' && canEdit.value) {
    openEditor(null)
  }
})

const kindOptions = computed(() => PACK_KINDS.map(kind => ({ value: kind, label: format.kindLabel(kind) })))
const unitOptions = computed(() => MEASURE_UNITS.map(unit => ({ value: unit, label: format.unitLabel(unit) })))
const basisOptions = computed(() => [
  ...(soldByWeight.value ? [] : [{ value: NONE, label: t('supplierCabinet.offers.form.basisNone') }]),
  ...(soldByWeight.value ? WEIGHT_BASES : PRICE_BASES).map(basis => ({ value: basis, label: format.perLabel(basis) })),
])
const formCategoryOptions = computed(() => [
  { value: NONE, label: t('supplierCabinet.offers.form.categoryNone') },
  ...categories.categories.value.map(category => ({ value: category.id, label: category.name })),
])
const availabilityOptions = computed(() => (['CONFIRMED', 'UNKNOWN', 'ABSENT'] as const).map(value => ({ value, label: t(`supplierCabinet.availability.${value}`) })))

const priceDate = (offer: SupplierOffer) => (offer.priceUpdatedAt ? t('supplierCabinet.offers.priceUpdated', { date: formatDate(offer.priceUpdatedAt) }) : t('supplierCabinet.offers.priceUpdatedUnknown'))
const validDate = (offer: SupplierOffer) => (offer.priceValidUntil ? t('supplierCabinet.offers.validUntil', { date: formatConstraintDate(offer.priceValidUntil) }) : t('supplierCabinet.offers.validUntilUnknown'))
const offerName = (offer: Pick<SupplierOffer, 'title' | 'brand'>) => productDisplayName(offer.title, offer.brand)
const subtitle = (offer: SupplierOffer) => [offer.sku ? t('supplierCabinet.offers.sku', { sku: offer.sku }) : null, categoryName(offer.categoryId)].filter(Boolean).join(' · ')
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('supplierCabinet.offers.title')"
      :description="$t('supplierCabinet.offers.description')"
      :back="{ to: '/supplier', label: $t('supplierCabinet.common.backToOverview') }"
    >
      <template
        v-if="canEdit"
        #actions
      >
        <OButton
          to="/supplier/imports"
          variant="secondary"
          icon-left="upload"
        >
          {{ $t('supplierCabinet.offers.upload') }}
        </OButton>
        <OButton
          icon-left="plus"
          class="max-md:hidden"
          @click="openEditor(null)"
        >
          {{ $t('supplierCabinet.offers.add') }}
        </OButton>
      </template>
    </OPageHeader>

    <div class="flex min-w-0 flex-col gap-5">
      <OAlert
        v-if="profileKnown && !verified"
        tone="warn"
        :title="$t('supplierCabinet.offers.notVerified.title')"
      >
        {{ $t('supplierCabinet.offers.notVerified.body') }}
        <template
          v-if="can('PROFILE_MANAGE')"
          #actions
        >
          <OButton
            to="/supplier/verification"
            size="sm"
            icon-right="arrow"
          >
            {{ $t('supplierCabinet.offers.notVerified.action') }}
          </OButton>
        </template>
      </OAlert>

      <OAlert
        v-if="publishResult"
        :tone="publishResult.rejected.length > 0 ? 'warn' : 'success'"
        :title="$t('supplierCabinet.offers.publish.resultTitle', { published: publishResult.published.length, rejected: publishResult.rejected.length })"
        dismissible
        @close="publishResult = null"
      >
        <ul
          v-if="publishResult.rejected.length > 0"
          class="flex flex-col gap-1"
        >
          <li
            v-for="item in publishResult.rejected"
            :key="item.offerId"
          >
            <span class="font-semibold">{{ titleOf(item.offerId) }}:</span>
            {{ $t(`supplierCabinet.offers.issue.${publishCodeKey(item.code)}`) }}
          </li>
        </ul>
        <p v-else>
          {{ $t('supplierCabinet.offers.publish.allOk') }}
        </p>
      </OAlert>

      <div
        v-if="loading"
        class="flex flex-col gap-3"
        aria-busy="true"
      >
        <OSkeleton
          shape="block"
          height="3rem"
        />
        <OSkeleton
          v-for="index in 4"
          :key="index"
          shape="block"
          height="4.5rem"
        />
        <p
          class="sr-only"
          role="status"
        >
          {{ $t('common.loading') }}
        </p>
      </div>

      <OAlert
        v-else-if="failed"
        tone="error"
        :title="$t('supplierCabinet.common.errorTitle')"
      >
        {{ $t('supplierCabinet.common.errorBody') }}
        <template #actions>
          <OButton
            variant="secondary"
            size="sm"
            icon-left="refresh"
            @click="offersState.refresh()"
          >
            {{ $t('supplierCabinet.common.retry') }}
          </OButton>
        </template>
      </OAlert>

      <OEmptyState
        v-else-if="totalElements === 0 && !hasActiveFilters"
        kind="no-data"
        icon="package"
        :title="$t('supplierCabinet.offers.empty.title')"
        :description="$t('supplierCabinet.offers.empty.description')"
      >
        <template
          v-if="canEdit"
          #actions
        >
          <OButton
            to="/supplier/imports"
            icon-left="upload"
          >
            {{ $t('supplierCabinet.offers.upload') }}
          </OButton>
          <OButton
            variant="secondary"
            icon-left="plus"
            @click="openEditor(null)"
          >
            {{ $t('supplierCabinet.offers.add') }}
          </OButton>
        </template>
      </OEmptyState>

      <template v-else>
        <!-- поиск и фильтры -->
        <section
          :aria-label="$t('supplierCabinet.offers.filters.label')"
          data-tour="offers-filters"
          class="flex min-w-0 flex-col gap-3"
        >
          <div class="grid grid-cols-1 gap-3 @3xl:grid-cols-[minmax(0,2fr)_minmax(0,1fr)_minmax(0,1fr)]">
            <OInput
              v-model="search"
              type="search"
              icon-left="search"
              clearable
              :label="$t('supplierCabinet.offers.filters.search')"
              :placeholder="$t('supplierCabinet.offers.filters.searchPlaceholder')"
              class="[&_label]:sr-only"
            />
            <OSelect
              v-model="statusFilter"
              :options="statusOptions"
              :label="$t('supplierCabinet.offers.filters.status')"
              class="[&_label]:sr-only"
            />
            <OSelect
              v-model="categoryFilter"
              :options="categoryOptions"
              :label="$t('supplierCabinet.offers.filters.category')"
              class="[&_label]:sr-only"
            />
          </div>
          <div class="flex flex-wrap items-center gap-2">
            <OChip
              v-model:pressed="needsUpdateOnly"
              icon="refresh"
            >
              {{ $t('supplierCabinet.offers.filters.needsUpdate') }}
            </OChip>
            <OChip
              v-model:pressed="unmatchedOnly"
              icon="compare"
            >
              {{ $t('supplierCabinet.offers.filters.unmatched') }}
            </OChip>
          </div>
          <div
            v-if="hasActiveFilters"
            class="flex flex-wrap items-center gap-2"
          >
            <span class="text-xs text-muted">{{ $t('supplierCabinet.offers.filters.active') }}</span>
            <OChip
              v-if="search.trim() !== ''"
              removable
              :remove-label="$t('supplierCabinet.offers.filters.removeQuery')"
              @remove="search = ''"
            >
              «{{ search.trim() }}»
            </OChip>
            <OChip
              v-if="statusFilter !== 'all'"
              removable
              :remove-label="$t('supplierCabinet.offers.filters.removeStatus')"
              @remove="statusFilter = 'all'"
            >
              {{ $t(`supplierCabinet.offers.statusFilter.${statusFilter}`) }}
            </OChip>
            <OChip
              v-if="categoryFilter !== 'all'"
              removable
              :remove-label="$t('supplierCabinet.offers.filters.removeCategory')"
              @remove="categoryFilter = 'all'"
            >
              {{ categoryName(categoryFilter) }}
            </OChip>
            <OButton
              variant="ghost"
              size="sm"
              @click="resetFilters"
            >
              {{ $t('supplierCabinet.offers.filters.reset') }}
            </OButton>
          </div>
        </section>

        <!-- выбор и групповые действия -->
        <div
          v-if="canEdit && offers.length > 0"
          data-tour="offers-actions"
          class="flex flex-wrap items-center gap-x-4 gap-y-2"
        >
          <OCheckbox
            :model-value="allChecked"
            :label="$t('supplierCabinet.offers.selectAll', { count: offers.length })"
            @update:model-value="toggleAll"
          />
          <template v-if="selected.length > 0">
            <span
              class="text-sm text-muted"
              role="status"
            >{{ $t('supplierCabinet.offers.selected', { count: selected.length }) }}</span>
            <OButton
              size="sm"
              icon-left="eye"
              :loading="busy"
              @click="publishSelected"
            >
              {{ $t('supplierCabinet.offers.bulk.publish') }}
            </OButton>
            <OButton
              size="sm"
              variant="secondary"
              icon-left="refresh"
              @click="confirmOpen = true"
            >
              {{ $t('supplierCabinet.offers.bulk.confirm') }}
            </OButton>
            <OButton
              size="sm"
              variant="secondary"
              icon-left="folder"
              @click="archiveOpen = true"
            >
              {{ $t('supplierCabinet.offers.bulk.archive') }}
            </OButton>
          </template>
        </div>

        <OEmptyState
          v-if="offers.length === 0"
          kind="nothing-found"
          :description="$t('supplierCabinet.offers.nothingFound')"
        >
          <template #actions>
            <OButton
              variant="secondary"
              @click="resetFilters"
            >
              {{ $t('supplierCabinet.offers.filters.reset') }}
            </OButton>
          </template>
        </OEmptyState>

        <template v-else>
          <!-- таблица (широкий экран) -->
          <div
            class="hidden @3xl:block"
            data-tour="offers-list"
          >
            <OTable
              :columns="columns"
              :rows="views"
              :row-key="view => view.id"
              :caption="$t('supplierCabinet.offers.caption')"
            >
              <template #cell-title="{ row }">
                <OCheckbox
                  v-if="canEdit"
                  :model-value="selected.includes(row.id)"
                  :label="offerName(row.offer)"
                  :description="subtitle(row.offer)"
                  @update:model-value="toggleOne(row.id, $event)"
                />
                <div
                  v-else
                  class="min-w-48"
                >
                  <p class="font-medium">
                    {{ offerName(row.offer) }}
                  </p>
                  <p class="text-xs text-muted">
                    {{ subtitle(row.offer) }}
                  </p>
                </div>
              </template>
              <template #cell-price="{ row }">
                <div class="flex flex-col items-start gap-1 whitespace-normal">
                  <OPrice
                    :value="row.offer.price.amount"
                    :basis="priceBasisProp(row.offer.price.per)"
                    size="sm"
                    :unknown-label="$t('supplierCabinet.offers.priceOnRequest')"
                  />
                  <span class="text-xs text-muted">{{ row.pack }}<template v-if="row.total"> · {{ $t('supplierCabinet.offers.packTotal', { total: row.total }) }}</template></span>
                </div>
              </template>
              <template #cell-status="{ row }">
                <div class="flex flex-col items-start gap-1.5">
                  <OBadge
                    :tone="statusMeta[row.offer.status].tone"
                    :icon="statusMeta[row.offer.status].icon"
                    size="sm"
                  >
                    {{ $t(`supplierCabinet.offers.status.${row.offer.status}`) }}
                  </OBadge>
                  <ODataStatus
                    kind="availability"
                    :value="row.offer.availability.toLowerCase()"
                    size="sm"
                  />
                  <template v-if="row.onModeration">
                    <OBadge
                      tone="info"
                      icon="clock"
                      size="sm"
                    >
                      {{ $t('supplierCabinet.offers.onModeration') }}
                    </OBadge>
                    <p class="max-w-56 text-xs whitespace-normal text-muted">
                      {{ $t('supplierCabinet.offers.onModerationHint') }}
                    </p>
                  </template>
                </div>
              </template>
              <template #cell-actuality="{ row }">
                <div class="flex max-w-56 flex-col items-start gap-1.5 text-xs whitespace-normal">
                  <span class="text-muted">{{ priceDate(row.offer) }}</span>
                  <span class="text-muted">{{ validDate(row.offer) }}</span>
                  <OBadge
                    v-if="row.expired"
                    tone="warn"
                    icon="refresh"
                    size="sm"
                  >
                    {{ $t('supplierCabinet.offers.needsUpdate') }}
                  </OBadge>
                  <OBadge
                    :tone="matchMeta[row.match].tone"
                    :icon="matchMeta[row.match].icon"
                    size="sm"
                  >
                    {{ $t(`supplierCabinet.offers.match.${row.match}`) }}
                  </OBadge>
                  <p
                    v-if="row.missingDocs.length > 0"
                    class="text-warn"
                  >
                    {{ $t('supplierCabinet.offers.missingDocs', { types: row.missingDocs.join(', ') }) }}
                  </p>
                  <ul
                    v-if="row.issues.length > 0"
                    class="flex flex-col gap-0.5 text-error"
                  >
                    <li
                      v-for="code in row.issues"
                      :key="code"
                    >
                      {{ $t(`supplierCabinet.offers.issue.${code}`) }}
                    </li>
                  </ul>
                </div>
              </template>
              <template #cell-actions="{ row }">
                <OButton
                  v-if="canEdit"
                  variant="ghost"
                  size="sm"
                  icon="settings"
                  :label="$t('supplierCabinet.offers.editFor', { title: offerName(row.offer) })"
                  @click="openEditor(row.offer)"
                />
              </template>
            </OTable>
          </div>

          <!-- карточки (телефон) -->
          <ul
            class="flex flex-col gap-3 @3xl:hidden"
            data-tour="offers-list"
          >
            <li
              v-for="row in views"
              :key="row.id"
            >
              <OCard as="article">
                <div class="flex min-w-0 items-start justify-between gap-3">
                  <OCheckbox
                    v-if="canEdit"
                    :model-value="selected.includes(row.id)"
                    :label="offerName(row.offer)"
                    :description="subtitle(row.offer)"
                    @update:model-value="toggleOne(row.id, $event)"
                  />
                  <div
                    v-else
                    class="min-w-0"
                  >
                    <h3 class="text-sm font-semibold wrap-break-word text-ink">
                      {{ offerName(row.offer) }}
                    </h3>
                    <p class="text-xs text-muted">
                      {{ subtitle(row.offer) }}
                    </p>
                  </div>
                  <OBadge
                    :tone="statusMeta[row.offer.status].tone"
                    :icon="statusMeta[row.offer.status].icon"
                    size="sm"
                    class="shrink-0"
                  >
                    {{ $t(`supplierCabinet.offers.status.${row.offer.status}`) }}
                  </OBadge>
                </div>
                <dl class="grid grid-cols-[auto_minmax(0,1fr)] gap-x-4 gap-y-1.5 text-sm">
                  <dt class="text-muted">
                    {{ $t('supplierCabinet.offers.columns.pack') }}
                  </dt>
                  <dd class="text-right text-ink">
                    {{ format.packEquation(row.offer.pack) }}
                  </dd>
                  <dt class="text-muted">
                    {{ $t('supplierCabinet.offers.columns.price') }}
                  </dt>
                  <dd class="flex flex-col items-end gap-1">
                    <OPrice
                      :value="row.offer.price.amount"
                      :basis="priceBasisProp(row.offer.price.per)"
                      size="sm"
                      :unknown-label="$t('supplierCabinet.offers.priceOnRequest')"
                    />
                  </dd>
                  <dt class="text-muted">
                    {{ $t('supplierCabinet.offers.columns.availability') }}
                  </dt>
                  <dd class="flex justify-end">
                    <ODataStatus
                      kind="availability"
                      :value="row.offer.availability.toLowerCase()"
                      size="sm"
                    />
                  </dd>
                </dl>
                <div class="flex flex-col gap-1 text-xs text-muted">
                  <span>{{ priceDate(row.offer) }}</span>
                  <span>{{ validDate(row.offer) }}</span>
                </div>
                <div class="flex flex-wrap items-center gap-1.5">
                  <OBadge
                    v-if="row.expired"
                    tone="warn"
                    icon="refresh"
                    size="sm"
                  >
                    {{ $t('supplierCabinet.offers.needsUpdate') }}
                  </OBadge>
                  <OBadge
                    :tone="matchMeta[row.match].tone"
                    :icon="matchMeta[row.match].icon"
                    size="sm"
                  >
                    {{ $t(`supplierCabinet.offers.match.${row.match}`) }}
                  </OBadge>
                  <OBadge
                    v-if="row.onModeration"
                    tone="info"
                    icon="clock"
                    size="sm"
                  >
                    {{ $t('supplierCabinet.offers.onModeration') }}
                  </OBadge>
                </div>
                <p
                  v-if="row.onModeration"
                  class="text-xs text-muted"
                >
                  {{ $t('supplierCabinet.offers.onModerationHint') }}
                </p>
                <p
                  v-if="row.missingDocs.length > 0"
                  class="text-xs text-warn"
                >
                  {{ $t('supplierCabinet.offers.missingDocs', { types: row.missingDocs.join(', ') }) }}
                </p>
                <ul
                  v-if="row.issues.length > 0"
                  class="flex flex-col gap-0.5 text-xs text-error"
                >
                  <li
                    v-for="code in row.issues"
                    :key="code"
                  >
                    {{ $t(`supplierCabinet.offers.issue.${code}`) }}
                  </li>
                </ul>
                <template
                  v-if="canEdit"
                  #footer
                >
                  <OButton
                    variant="secondary"
                    size="sm"
                    icon-left="settings"
                    :aria-label="$t('supplierCabinet.offers.editFor', { title: offerName(row.offer) })"
                    @click="openEditor(row.offer)"
                  >
                    {{ $t('supplierCabinet.offers.edit') }}
                  </OButton>
                </template>
              </OCard>
            </li>
          </ul>
          <OPagination
            v-if="totalElements > PAGE_SIZE"
            :page="pageIndex"
            :size="PAGE_SIZE"
            :total-elements="totalElements"
            @update:page="pageIndex = $event"
          />
        </template>
      </template>
    </div>

    <!-- создание и правка: сначала товар (D-32), потом само предложение -->
    <OSheet
      v-model:open="sheetOpen"
      :title="sheetTitle"
      :description="sheetDescription"
    >
      <OProductPicker
        v-if="sheetStep === 'product' && !editingOffer"
        :api="productApi"
        :categories="categories.categories.value"
        @select="chooseProduct"
        @cancel="sheetOpen = false"
      />
      <OForm
        v-else
        id="offer-form"
        :form="form"
      >
        <section
          v-if="chosenProduct"
          :aria-label="$t('supplierCabinet.offers.form.productLegend')"
          class="flex min-w-0 flex-col gap-3 rounded-field border border-line bg-canvas p-3"
        >
          <OProductPickRow
            :product="chosenProduct"
            :category-name="categoryName(chosenProduct.categoryId)"
          />
          <p
            v-if="chosenProduct.reviewStatus === 'UNREVIEWED'"
            class="text-xs text-muted"
          >
            {{ $t('supplierCabinet.offers.form.moderationNote') }}
          </p>
          <div>
            <OButton
              variant="ghost"
              size="sm"
              icon-left="back"
              @click="changeProduct"
            >
              {{ $t('supplierCabinet.offers.form.changeProduct') }}
            </OButton>
          </div>
        </section>
        <OFormInput
          name="title"
          required
          :readonly="productFixed"
          :label="$t('supplierCabinet.offers.form.title')"
          :placeholder="$t('supplierCabinet.offers.form.titlePlaceholder')"
        />
        <OInput
          v-if="editingOffer"
          :model-value="editingOffer.sku ?? ''"
          readonly
          :label="$t('supplierCabinet.offers.form.sku')"
          :hint="$t('supplierCabinet.offers.form.skuHint')"
          :placeholder="$t('supplierCabinet.offers.form.skuNone')"
        />
        <!-- D-34: with a catalog product the brand is the product's (shown above); the field is only for an offer without one -->
        <OFormInput
          v-if="!chosenProduct && !editingOffer?.productId"
          name="brand"
          :label="$t('supplierCabinet.offers.form.brand')"
          :hint="$t('supplierCabinet.offers.form.brandHint')"
        />
        <OFormSelect
          name="categoryId"
          :disabled="productFixed"
          :label="$t('supplierCabinet.offers.form.category')"
          :hint="$t('supplierCabinet.offers.form.categoryHint')"
          :options="formCategoryOptions"
        />

        <fieldset class="flex min-w-0 flex-col gap-3 rounded-field border border-line p-3">
          <legend class="px-1 text-xs font-semibold text-ink">
            {{ $t('supplierCabinet.offers.form.packLegend') }}
          </legend>
          <OFormSelect
            name="packKind"
            required
            :label="$t('supplierCabinet.offers.form.packKind')"
            :options="kindOptions"
          />
          <div class="grid grid-cols-2 gap-3">
            <OFormInput
              name="innerCount"
              type="number"
              inputmode="numeric"
              required
              :min="1"
              :label="$t('supplierCabinet.offers.form.innerCount')"
              :hint="$t('supplierCabinet.offers.form.innerCountHint')"
            />
            <OFormInput
              name="contentValue"
              inputmode="decimal"
              required
              :label="$t('supplierCabinet.offers.form.contentValue')"
              :hint="$t('supplierCabinet.offers.form.contentValueHint')"
            />
          </div>
          <OFormSelect
            name="contentUnit"
            required
            :label="$t('supplierCabinet.offers.form.contentUnit')"
            :options="unitOptions"
          />
          <p
            class="rounded-field bg-mint px-3 py-2 text-sm font-semibold text-action"
            aria-live="polite"
          >
            {{ packPreview }}
          </p>
        </fieldset>

        <fieldset class="flex min-w-0 flex-col gap-3 rounded-field border border-line p-3">
          <legend class="px-1 text-xs font-semibold text-ink">
            {{ $t('supplierCabinet.offers.form.priceLegend') }}
          </legend>
          <OFormInput
            name="amount"
            type="number"
            inputmode="decimal"
            suffix="₸"
            :min="0"
            :label="$t('supplierCabinet.offers.form.amount')"
            :hint="$t('supplierCabinet.offers.form.amountHint')"
          />
          <OFormSelect
            name="basis"
            :label="$t('supplierCabinet.offers.form.basis')"
            :hint="$t('supplierCabinet.offers.form.basisHint')"
            :options="basisOptions"
          />
          <OBadge
            v-if="amountValue === null"
            tone="warn"
            icon="question"
          >
            {{ $t('supplierCabinet.offers.priceOnRequest') }}
          </OBadge>
          <p class="text-xs text-muted">
            {{ $t('supplierCabinet.offers.form.datesNote') }}
          </p>
        </fieldset>

        <fieldset class="flex min-w-0 flex-col gap-3 rounded-field border border-line p-3">
          <legend class="px-1 text-xs font-semibold text-ink">
            {{ $t('supplierCabinet.offers.form.weight.legend') }}
          </legend>
          <OFormSwitch
            name="soldByWeight"
            :label="$t('supplierCabinet.offers.form.weight.switch')"
            :description="$t('supplierCabinet.offers.form.weight.hint')"
          />
          <div
            v-if="soldByWeight"
            class="grid grid-cols-2 gap-3"
          >
            <OFormInput
              name="weightStep"
              inputmode="decimal"
              required
              :label="$t('supplierCabinet.offers.form.weight.step')"
              :hint="$t('supplierCabinet.offers.form.weight.stepHint')"
            />
            <OFormInput
              name="weightMin"
              inputmode="decimal"
              :label="$t('supplierCabinet.offers.form.weight.min')"
              :hint="$t('supplierCabinet.offers.form.weight.minHint')"
            />
          </div>
          <p
            class="rounded-field bg-mint px-3 py-2 text-sm font-semibold text-action"
            aria-live="polite"
          >
            {{ saleUnitPreview }}
          </p>
        </fieldset>

        <OFormSelect
          name="availability"
          :label="$t('supplierCabinet.offers.form.availability')"
          :hint="$t('supplierCabinet.offers.form.availabilityHint')"
          :options="availabilityOptions"
        />
        <OFormInput
          name="validUntil"
          type="date"
          :min="todayIso"
          :label="$t('supplierCabinet.offers.form.validUntil')"
          :hint="$t('supplierCabinet.offers.form.validUntilHint')"
        />
      </OForm>
      <template
        v-if="sheetStep === 'offer' || editingOffer"
        #footer
      >
        <OButton
          variant="secondary"
          @click="sheetOpen = false"
        >
          {{ $t('supplierCabinet.common.cancel') }}
        </OButton>
        <OButton
          type="submit"
          form="offer-form"
          :loading="formSubmitting"
        >
          {{ $t('supplierCabinet.offers.form.save') }}
        </OButton>
      </template>
    </OSheet>

    <!-- подтвердить актуальность -->
    <ODialog
      v-model:open="confirmOpen"
      :title="$t('supplierCabinet.offers.confirm.title', { count: selected.length })"
      :description="$t('supplierCabinet.offers.confirm.description')"
    >
      <OForm
        id="confirm-form"
        :form="confirmForm"
      >
        <OFormSelect
          name="availability"
          :label="$t('supplierCabinet.offers.confirm.availability')"
          :hint="$t('supplierCabinet.offers.confirm.availabilityHint')"
          :options="availabilityChoices"
        />
        <OFormInput
          name="validUntil"
          type="date"
          :min="todayIso"
          :label="$t('supplierCabinet.offers.confirm.validUntil')"
          :hint="$t('supplierCabinet.offers.confirm.validUntilHint')"
        />
      </OForm>
      <template #footer>
        <OButton
          variant="secondary"
          @click="confirmOpen = false"
        >
          {{ $t('supplierCabinet.common.cancel') }}
        </OButton>
        <OButton
          type="submit"
          form="confirm-form"
          icon-left="check"
          :loading="confirmSubmitting"
        >
          {{ $t('supplierCabinet.offers.confirm.submit') }}
        </OButton>
      </template>
    </ODialog>

    <!-- в архив -->
    <ODialog
      v-model:open="archiveOpen"
      :title="$t('supplierCabinet.offers.archive.title', { count: selected.length })"
      :description="$t('supplierCabinet.offers.archive.description')"
    >
      <template #footer>
        <OButton
          variant="secondary"
          @click="archiveOpen = false"
        >
          {{ $t('supplierCabinet.common.cancel') }}
        </OButton>
        <OButton
          variant="danger"
          :loading="archiving"
          @click="archiveSelected"
        >
          {{ $t('supplierCabinet.offers.archive.confirm') }}
        </OButton>
      </template>
    </ODialog>

    <OMobileAction v-if="canEdit && !loading && !failed">
      <OButton
        block
        icon-left="plus"
        @click="openEditor(null)"
      >
        {{ $t('supplierCabinet.offers.add') }}
      </OButton>
    </OMobileAction>
  </div>
</template>
