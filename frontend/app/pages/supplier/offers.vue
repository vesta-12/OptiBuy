<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import { demoCategories } from '~/mocks/catalog'
import { useDemoSession } from '~/mocks/session'
import {
  MEASURE_UNITS,
  PACK_KINDS,
  PRICE_BASES,
  SUPPLIER_DEMO_TODAY,
  categoryName,
  demoDocuments,
  demoOffers,
  isOfferExpired,
  isOfferUnmatched,
  isPackValid,
  kzt,
  missingDocumentTypes,
  offerPublishIssues,
  packTotal,
  priceBasisProp,
  useDemoRetry,
  useDemoVerification,
  useSupplierFormat,
  type Availability,
  type MeasureUnit,
  type OfferPack,
  type OfferStatus,
  type PackKind,
  type PriceBasis,
  type PublishIssueCode,
  type SupplierOffer,
} from '~/mocks/supplier'
import { useDemoViewState } from '~/mocks/state'
import { formatConstraintDate } from '~/utils/catalog-view'
import { formatDate } from '~/utils/format'
import type { IconName } from '~/utils/icons'
import type { StatusTone } from '~/utils/status'

/**
 * Предложения поставщика (S-03, D-08, D-09, F-SUP-04, F-SUP-05). Список с поиском, фильтрами и
 * групповыми действиями: опубликовать, подтвердить актуальность, в архив. Цена всегда с основанием
 * («за упаковку» или за единицу); пустая цена — «цена по запросу», а не 0. Редактируют CATALOG_MANAGE.
 * Макет: изменения живут только на странице.
 */
definePageMeta({ layout: 'supplier' })

const { t } = useI18n()
useHead({ title: () => t('supplierCabinet.offers.title') })

const route = useRoute()
const { can } = useDemoSession()
const { toast } = useToast()
const viewState = useDemoViewState()
const retry = useDemoRetry()
const verification = useDemoVerification()
const format = useSupplierFormat()

const canEdit = computed(() => can('CATALOG_MANAGE'))
const verified = computed(() => verification.value === 'VERIFIED')
const documents = demoDocuments()

const offers = ref<SupplierOffer[]>(viewState.value === 'empty' ? [] : demoOffers())

/* ------------------------------------------------------------------ filters */

const queryFlag = (key: string) => route.query[key] === '1'
const STATUS_FILTERS = ['active', 'DRAFT', 'PUBLISHED', 'ARCHIVED', 'all'] as const

const search = ref(typeof route.query.q === 'string' ? route.query.q : '')
const statusFilter = ref<string>(
  typeof route.query.status === 'string' && (STATUS_FILTERS as readonly string[]).includes(route.query.status) ? route.query.status : 'active',
)
const categoryFilter = ref<string>(typeof route.query.categoryId === 'string' ? route.query.categoryId : 'all')
const needsUpdateOnly = ref(queryFlag('needsUpdate'))
const unmatchedOnly = ref(queryFlag('unmatched'))
const priceUnknownOnly = ref(queryFlag('priceUnknown'))

const statusOptions = computed(() => STATUS_FILTERS.map(value => ({ value, label: t(`supplierCabinet.offers.statusFilter.${value}`) })))
const categoryOptions = computed(() => [
  { value: 'all', label: t('supplierCabinet.offers.allCategories') },
  ...demoCategories.map(category => ({ value: category.id, label: category.name })),
])

const filtered = computed(() => {
  const text = search.value.trim().toLowerCase().replaceAll('ё', 'е')
  return offers.value.filter((offer) => {
    if (statusFilter.value === 'active' ? offer.status === 'ARCHIVED' : statusFilter.value !== 'all' && offer.status !== statusFilter.value) {
      return false
    }
    if (categoryFilter.value !== 'all' && offer.categoryId !== categoryFilter.value) {
      return false
    }
    if (needsUpdateOnly.value && !isOfferExpired(offer)) {
      return false
    }
    if (unmatchedOnly.value && !isOfferUnmatched(offer)) {
      return false
    }
    if (priceUnknownOnly.value && offer.price.amount !== null) {
      return false
    }
    if (text) {
      const haystack = [offer.title, offer.brand, offer.sku].filter(Boolean).join(' ').toLowerCase().replaceAll('ё', 'е')
      return haystack.includes(text)
    }
    return true
  })
})

const hasActiveFilters = computed(() => search.value.trim() !== '' || statusFilter.value !== 'active' || categoryFilter.value !== 'all'
  || needsUpdateOnly.value || unmatchedOnly.value || priceUnknownOnly.value)
const resetFilters = () => {
  search.value = ''
  statusFilter.value = 'active'
  categoryFilter.value = 'all'
  needsUpdateOnly.value = false
  unmatchedOnly.value = false
  priceUnknownOnly.value = false
}

/* ------------------------------------------------------------------ view-models */

type OfferView = {
  id: string
  offer: SupplierOffer
  pack: string
  /** «6 л» for a multi-item pack, so the cafe's volume is clear at a glance; `null` for a single item. */
  total: string | null
  expired: boolean
  issues: PublishIssueCode[]
  missingDocs: string[]
  match: 'matched' | 'pending' | 'unmatched'
}

const toView = (offer: SupplierOffer): OfferView => ({
  id: offer.id,
  offer,
  pack: format.packLabel(offer.pack),
  total: isPackValid(offer.pack) && offer.pack.innerCount > 1
    ? `${format.number(packTotal(offer.pack).value)} ${format.unitLabel(packTotal(offer.pack).unit)}`
    : null,
  expired: isOfferExpired(offer),
  // Reasons publication would be rejected are shown for every offer that is not published yet.
  issues: offer.status === 'PUBLISHED' ? [] : offerPublishIssues(offer, verified.value),
  missingDocs: missingDocumentTypes(documents, offer.categoryId).map(type => t(`supplierCabinet.docTypes.${type}`)),
  match: offer.productId === null ? 'unmatched' : offer.matchReview === 'PENDING_REVIEW' ? 'pending' : 'matched',
})

const views = computed(() => filtered.value.map(toView))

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
watch(filtered, (next) => {
  const visible = new Set(next.map(offer => offer.id))
  selected.value = selected.value.filter(id => visible.has(id))
})
const allChecked = computed<boolean | 'indeterminate'>(() => {
  const count = filtered.value.filter(offer => selected.value.includes(offer.id)).length
  return count === 0 ? false : count === filtered.value.length ? true : 'indeterminate'
})
const toggleAll = (value: boolean | 'indeterminate') => {
  selected.value = value === true ? filtered.value.map(offer => offer.id) : []
}
const toggleOne = (id: string, value: boolean | 'indeterminate') => {
  selected.value = value === true ? [...new Set([...selected.value, id])] : selected.value.filter(item => item !== id)
}
const selectedOffers = computed(() => offers.value.filter(offer => selected.value.includes(offer.id)))

const NOW = `${SUPPLIER_DEMO_TODAY}T09:00:00Z`
const patchOffers = (ids: string[], patch: (offer: SupplierOffer) => SupplierOffer) => {
  offers.value = offers.value.map(offer => (ids.includes(offer.id) ? patch({ ...offer, version: offer.version + 1 }) : offer))
}

type PublishResult = { published: number, rejected: { offer: SupplierOffer, codes: PublishIssueCode[] }[] }
const publishResult = ref<PublishResult | null>(null)

const publishSelected = () => {
  const accepted: string[] = []
  const rejected: PublishResult['rejected'] = []
  for (const offer of selectedOffers.value.filter(item => item.status !== 'PUBLISHED')) {
    const codes = offerPublishIssues(offer, verified.value)
    if (codes.length === 0) {
      accepted.push(offer.id)
    }
    else {
      rejected.push({ offer, codes })
    }
  }
  patchOffers(accepted, offer => ({ ...offer, status: 'PUBLISHED' }))
  publishResult.value = { published: accepted.length, rejected }
  selected.value = []
  toast({
    title: t('supplierCabinet.offers.publish.toast', { count: accepted.length }),
    description: t('supplierCabinet.common.mockNote'),
    tone: rejected.length > 0 ? 'warn' : 'success',
  })
}

/* confirm actuality (F-SUP-05) */

const confirmOpen = ref(false)
const KEEP = 'keep'
const confirmSchema = z.object({
  availability: z.string(),
  validUntil: z.string().refine(value => value === '' || value >= SUPPLIER_DEMO_TODAY, t('supplierCabinet.offers.confirm.errors.past')),
})
const confirmForm = useForm({
  defaultValues: { availability: KEEP, validUntil: '2026-11-10' },
  validators: { onBlur: confirmSchema, onSubmit: confirmSchema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    const ids = selected.value
    patchOffers(ids, offer => ({
      ...offer,
      priceUpdatedAt: NOW,
      availabilityUpdatedAt: NOW,
      availability: value.availability === KEEP ? offer.availability : (value.availability as Availability),
      priceValidUntil: value.validUntil === '' ? offer.priceValidUntil : value.validUntil,
    }))
    confirmOpen.value = false
    selected.value = []
    toast({ title: t('supplierCabinet.offers.confirm.toast', { count: ids.length }), description: t('supplierCabinet.common.mockNote'), tone: 'success' })
  },
})
const availabilityChoices = computed(() => [
  { value: KEEP, label: t('supplierCabinet.offers.confirm.keep') },
  ...(['CONFIRMED', 'UNKNOWN', 'ABSENT'] as const).map(value => ({ value, label: t(`supplierCabinet.availability.${value}`) })),
])

/* archive */

const archiveOpen = ref(false)
const archiveSelected = () => {
  const ids = selected.value
  patchOffers(ids, offer => ({ ...offer, status: 'ARCHIVED' }))
  archiveOpen.value = false
  selected.value = []
  toast({ title: t('supplierCabinet.offers.archive.toast', { count: ids.length }), description: t('supplierCabinet.common.mockNote'), tone: 'success' })
}

/* ------------------------------------------------------------------ create / edit */

const NONE = 'none'
const sheetOpen = ref(false)
const editingId = ref<string | null>(null)
const editingOffer = computed(() => offers.value.find(offer => offer.id === editingId.value) ?? null)

const schema = z.object({
  title: z.string().trim().min(1, t('supplierCabinet.offers.errors.title')).max(120, t('supplierCabinet.offers.errors.titleMax')),
  sku: z.string().max(40, t('supplierCabinet.offers.errors.skuMax')),
  brand: z.string().max(60),
  categoryId: z.string(),
  packKind: z.string(),
  innerCount: z.number().int(t('supplierCabinet.offers.errors.innerCount')).min(1, t('supplierCabinet.offers.errors.innerCount')).nullable()
    .refine(value => value !== null, t('supplierCabinet.offers.errors.innerCount')),
  contentValue: z.string().refine(value => Number(value.replace(',', '.')) > 0, t('supplierCabinet.offers.errors.contentValue')),
  contentUnit: z.string(),
  amount: z.number().positive(t('supplierCabinet.offers.errors.amount')).nullable(),
  basis: z.string(),
  availability: z.string(),
  validUntil: z.string().refine(value => value === '' || value >= SUPPLIER_DEMO_TODAY, t('supplierCabinet.offers.errors.validUntil')),
}).superRefine((value, ctx) => {
  if (value.amount !== null && value.basis === NONE) {
    ctx.addIssue({ code: 'custom', path: ['basis'], message: t('supplierCabinet.offers.errors.basis') })
  }
})
type OfferFormValues = z.input<typeof schema>

const blank: OfferFormValues = {
  title: '',
  sku: '',
  brand: '',
  categoryId: NONE,
  packKind: 'CRATE',
  innerCount: 1,
  contentValue: '',
  contentUnit: 'L',
  amount: null,
  basis: NONE,
  availability: 'UNKNOWN',
  validUntil: '',
}

const valuesOf = (offer: SupplierOffer): OfferFormValues => ({
  title: offer.title,
  sku: offer.sku ?? '',
  brand: offer.brand ?? '',
  categoryId: offer.categoryId ?? NONE,
  packKind: offer.pack.kind,
  innerCount: offer.pack.innerCount,
  contentValue: offer.pack.content.value,
  contentUnit: offer.pack.content.unit,
  amount: offer.price.amount ? Number(offer.price.amount.amount) : null,
  basis: offer.price.per ?? NONE,
  availability: offer.availability,
  validUntil: offer.priceValidUntil ?? '',
})

let createdCount = 0
const form = useForm({
  defaultValues: blank,
  validators: { onBlur: schema, onSubmit: schema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    const pack: OfferPack = {
      kind: value.packKind as PackKind,
      innerCount: value.innerCount ?? 1,
      content: { value: value.contentValue.replace(',', '.'), unit: value.contentUnit as MeasureUnit },
    }
    const price = { amount: value.amount === null ? null : kzt(value.amount), per: value.basis === NONE ? null : (value.basis as PriceBasis) }
    const base = {
      title: value.title.trim(),
      sku: value.sku.trim() || null,
      brand: value.brand.trim() || null,
      categoryId: value.categoryId === NONE ? null : value.categoryId,
      pack,
      price,
      availability: value.availability as Availability,
      priceValidUntil: value.validUntil || null,
    }
    const existing = editingOffer.value
    if (existing) {
      // Price, pack or availability changes move the confirmation dates; title and SKU edits do not (S-03).
      const priceChanged = JSON.stringify([existing.price, existing.pack]) !== JSON.stringify([price, pack])
      const availabilityChanged = existing.availability !== base.availability
      patchOffers([existing.id], offer => ({
        ...offer,
        ...base,
        priceUpdatedAt: priceChanged ? NOW : offer.priceUpdatedAt,
        availabilityUpdatedAt: availabilityChanged ? NOW : offer.availabilityUpdatedAt,
      }))
    }
    else {
      createdCount += 1
      offers.value = [{
        id: `off-new-${createdCount}`,
        ...base,
        productId: null,
        priceUpdatedAt: NOW,
        availabilityUpdatedAt: NOW,
        status: 'DRAFT',
        matchReview: 'PENDING_REVIEW',
        version: 1,
      }, ...offers.value]
    }
    sheetOpen.value = false
    toast({ title: t(existing ? 'supplierCabinet.offers.saved.updated' : 'supplierCabinet.offers.saved.created'), description: t('supplierCabinet.common.mockNote'), tone: 'success' })
  },
})

const packSignature = useSelector(form.store, state => `${state.values.packKind}|${state.values.innerCount}|${state.values.contentValue}|${state.values.contentUnit}`)
const amountValue = useSelector(form.store, state => state.values.amount)
const packPreview = computed(() => {
  const [kind, count, value, unit] = packSignature.value.split('|')
  const pack: OfferPack = { kind: kind as PackKind, innerCount: Number(count), content: { value: value ?? '', unit: unit as MeasureUnit } }
  return isPackValid(pack) ? format.packEquation(pack) : t('supplierCabinet.offers.form.packIncomplete')
})

const openEditor = (offer: SupplierOffer | null) => {
  editingId.value = offer?.id ?? null
  form.reset(offer ? valuesOf(offer) : blank)
  sheetOpen.value = true
}

onMounted(() => {
  if (route.query.new === '1' && canEdit.value && viewState.value === 'ready') {
    openEditor(null)
  }
})

const kindOptions = computed(() => PACK_KINDS.map(kind => ({ value: kind, label: format.kindLabel(kind) })))
const unitOptions = computed(() => MEASURE_UNITS.map(unit => ({ value: unit, label: format.unitLabel(unit) })))
const basisOptions = computed(() => [
  { value: NONE, label: t('supplierCabinet.offers.form.basisNone') },
  ...PRICE_BASES.map(basis => ({ value: basis, label: format.perLabel(basis) })),
])
const formCategoryOptions = computed(() => [
  { value: NONE, label: t('supplierCabinet.offers.form.categoryNone') },
  ...demoCategories.map(category => ({ value: category.id, label: category.name })),
])
const availabilityOptions = computed(() => (['CONFIRMED', 'UNKNOWN', 'ABSENT'] as const).map(value => ({ value, label: t(`supplierCabinet.availability.${value}`) })))

const priceDate = (offer: SupplierOffer) => (offer.priceUpdatedAt ? t('supplierCabinet.offers.priceUpdated', { date: formatDate(offer.priceUpdatedAt) }) : t('supplierCabinet.offers.priceUpdatedUnknown'))
const validDate = (offer: SupplierOffer) => (offer.priceValidUntil ? t('supplierCabinet.offers.validUntil', { date: formatConstraintDate(offer.priceValidUntil) }) : t('supplierCabinet.offers.validUntilUnknown'))
const subtitle = (offer: SupplierOffer) => [offer.brand, offer.sku ? t('supplierCabinet.offers.sku', { sku: offer.sku }) : null, categoryName(offer.categoryId)].filter(Boolean).join(' · ')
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
        v-if="!verified && viewState === 'ready'"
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
        :title="$t('supplierCabinet.offers.publish.resultTitle', { published: publishResult.published, rejected: publishResult.rejected.length })"
        dismissible
        @close="publishResult = null"
      >
        <ul
          v-if="publishResult.rejected.length > 0"
          class="flex flex-col gap-1"
        >
          <li
            v-for="item in publishResult.rejected"
            :key="item.offer.id"
          >
            <span class="font-semibold">{{ item.offer.title }}:</span>
            {{ item.codes.map(code => $t(`supplierCabinet.offers.issue.${code}`)).join('; ') }}
          </li>
        </ul>
        <p v-else>
          {{ $t('supplierCabinet.offers.publish.allOk') }}
        </p>
      </OAlert>

      <div
        v-if="viewState === 'loading'"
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
        v-else-if="viewState === 'error'"
        tone="error"
        :title="$t('supplierCabinet.common.errorTitle')"
      >
        {{ $t('supplierCabinet.common.errorBody') }}
        <template #actions>
          <OButton
            variant="secondary"
            size="sm"
            icon-left="refresh"
            @click="retry"
          >
            {{ $t('supplierCabinet.common.retry') }}
          </OButton>
        </template>
      </OAlert>

      <OEmptyState
        v-else-if="offers.length === 0"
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
            <OChip
              v-model:pressed="priceUnknownOnly"
              icon="question"
            >
              {{ $t('supplierCabinet.offers.filters.priceUnknown') }}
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
              v-if="statusFilter !== 'active'"
              removable
              :remove-label="$t('supplierCabinet.offers.filters.removeStatus')"
              @remove="statusFilter = 'active'"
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
          v-if="canEdit && filtered.length > 0"
          class="flex flex-wrap items-center gap-x-4 gap-y-2"
        >
          <OCheckbox
            :model-value="allChecked"
            :label="$t('supplierCabinet.offers.selectAll', { count: filtered.length })"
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
          v-if="filtered.length === 0"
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
          <div class="hidden @3xl:block">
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
                  :label="row.offer.title"
                  :description="subtitle(row.offer)"
                  @update:model-value="toggleOne(row.id, $event)"
                />
                <div
                  v-else
                  class="min-w-48"
                >
                  <p class="font-medium">
                    {{ row.offer.title }}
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
                  <OBadge
                    v-if="row.offer.price.amount && row.offer.price.per === null"
                    tone="warn"
                    icon="question"
                    size="sm"
                  >
                    {{ $t('supplierCabinet.offers.basisUnknown') }}
                  </OBadge>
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
                  :label="$t('supplierCabinet.offers.editFor', { title: row.offer.title })"
                  @click="openEditor(row.offer)"
                />
              </template>
            </OTable>
          </div>

          <!-- карточки (телефон) -->
          <ul class="flex flex-col gap-3 @3xl:hidden">
            <li
              v-for="row in views"
              :key="row.id"
            >
              <OCard as="article">
                <div class="flex min-w-0 items-start justify-between gap-3">
                  <OCheckbox
                    v-if="canEdit"
                    :model-value="selected.includes(row.id)"
                    :label="row.offer.title"
                    :description="subtitle(row.offer)"
                    @update:model-value="toggleOne(row.id, $event)"
                  />
                  <div
                    v-else
                    class="min-w-0"
                  >
                    <h3 class="text-sm font-semibold wrap-break-word text-ink">
                      {{ row.offer.title }}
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
                    <OBadge
                      v-if="row.offer.price.amount && row.offer.price.per === null"
                      tone="warn"
                      icon="question"
                      size="sm"
                    >
                      {{ $t('supplierCabinet.offers.basisUnknown') }}
                    </OBadge>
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
                </div>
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
                    :aria-label="$t('supplierCabinet.offers.editFor', { title: row.offer.title })"
                    @click="openEditor(row.offer)"
                  >
                    {{ $t('supplierCabinet.offers.edit') }}
                  </OButton>
                </template>
              </OCard>
            </li>
          </ul>
        </template>
      </template>
    </div>

    <!-- создание и правка -->
    <OSheet
      v-model:open="sheetOpen"
      :title="editingOffer ? $t('supplierCabinet.offers.form.titleEdit') : $t('supplierCabinet.offers.form.titleNew')"
      :description="$t('supplierCabinet.offers.form.description')"
    >
      <OForm
        id="offer-form"
        :form="form"
      >
        <OFormInput
          name="title"
          :label="$t('supplierCabinet.offers.form.title')"
          :placeholder="$t('supplierCabinet.offers.form.titlePlaceholder')"
          required
        />
        <div class="grid grid-cols-2 gap-3">
          <OFormInput
            name="sku"
            :label="$t('supplierCabinet.offers.form.sku')"
          />
          <OFormInput
            name="brand"
            :label="$t('supplierCabinet.offers.form.brand')"
          />
        </div>
        <OFormSelect
          name="categoryId"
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
            :label="$t('supplierCabinet.offers.form.packKind')"
            :options="kindOptions"
          />
          <div class="grid grid-cols-2 gap-3">
            <OFormInput
              name="innerCount"
              type="number"
              inputmode="numeric"
              :min="1"
              :label="$t('supplierCabinet.offers.form.innerCount')"
              :hint="$t('supplierCabinet.offers.form.innerCountHint')"
            />
            <OFormInput
              name="contentValue"
              inputmode="decimal"
              :label="$t('supplierCabinet.offers.form.contentValue')"
              :hint="$t('supplierCabinet.offers.form.contentValueHint')"
            />
          </div>
          <OFormSelect
            name="contentUnit"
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

        <OFormSelect
          name="availability"
          :label="$t('supplierCabinet.offers.form.availability')"
          :hint="$t('supplierCabinet.offers.form.availabilityHint')"
          :options="availabilityOptions"
        />
        <OFormInput
          name="validUntil"
          type="date"
          :min="SUPPLIER_DEMO_TODAY"
          :label="$t('supplierCabinet.offers.form.validUntil')"
          :hint="$t('supplierCabinet.offers.form.validUntilHint')"
        />
      </OForm>
      <template #footer>
        <OButton
          variant="secondary"
          @click="sheetOpen = false"
        >
          {{ $t('supplierCabinet.common.cancel') }}
        </OButton>
        <OButton
          type="submit"
          form="offer-form"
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
          :min="SUPPLIER_DEMO_TODAY"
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
          @click="archiveSelected"
        >
          {{ $t('supplierCabinet.offers.archive.confirm') }}
        </OButton>
      </template>
    </ODialog>

    <OMobileAction v-if="canEdit && viewState === 'ready'">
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
