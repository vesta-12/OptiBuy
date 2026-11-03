<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import {
  adminPackKinds,
  adminUnits,
  compareOfferWithProduct,
  useAdminData,
  type AdminAttributeDef,
  type AdminCategory,
  type AdminProduct,
  type AttributeType,
  type MeasureUnit,
} from '~/mocks/admin'
import { useDemoViewState } from '~/mocks/state'
import type { SelectOption } from '~/utils/forms'

/**
 * /admin/catalog (F-OPS-01, F-OPS-04, F-REF-01…04; O-01, O-02) — the starting database.
 * Tabs: «Товары» (products, demo flag, merge duplicates), «Категории» (tree, attributes with the
 * «влияет на совпадение» flag, required documents) and «Справочники» (zones, document types, units).
 * Merging never touches purchase-history snapshots and never exposes private offers: the operator
 * only sees and moves PUBLIC offers.
 */
definePageMeta({ layout: 'admin' })

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const { toast } = useToast()
useHead({ title: () => t('admin.catalog.title') })

const state = useDemoViewState()
const data = useAdminData()
const {
  categories, documentTypes, zones, products,
  categoryById, productById,
  saveProduct, mergeProducts, saveCategory, saveAttributeDef, setRequiredDocuments, saveZone, saveDocumentType,
} = data

const retry = () => router.replace({ query: { ...route.query, state: undefined } })
const mockNotSent = (description: string) => toast({ title: t('admin.common.mockNotSent'), description, tone: 'info' })

const ALL = 'all'
const loading = computed(() => state.value === 'loading')
const emptyMode = computed(() => state.value === 'empty')

/* -------------------------------------------------------------- tabs */

const TABS = ['products', 'categories', 'references']
const tab = computed({
  get: () => (typeof route.query.tab === 'string' && TABS.includes(route.query.tab) ? route.query.tab : 'products'),
  set: (value: string) => {
    router.replace({ query: { ...route.query, tab: value } })
  },
})

const activeProducts = computed(() => (emptyMode.value ? [] : products.value.filter(item => item.mergedInto === null)))
const categoryList = computed(() => (emptyMode.value ? [] : categories.value))

const tabItems = computed(() => [
  { value: 'products', label: t('admin.catalog.tabs.products'), icon: 'package' as const, count: activeProducts.value.length },
  { value: 'categories', label: t('admin.catalog.tabs.categories'), icon: 'grid' as const, count: categoryList.value.length },
  { value: 'references', label: t('admin.catalog.tabs.references'), icon: 'list' as const },
])

/* -------------------------------------------------------------- helpers */

const categoryPath = (id: string) => {
  const item = categoryById(id)
  const parent = categoryById(item?.parentId)
  return [parent?.name.ru, item?.name.ru].filter(Boolean).join(' / ')
}
const unitLabel = (code: string) => t(`admin.catalog.units.${code}`)
const typeName = (code: string) => documentTypes.value.find(item => item.code === code)?.name ?? code

const categorySelectOptions = computed<SelectOption[]>(() => categories.value
  .filter(item => item.parentId !== null || !categories.value.some(child => child.parentId === item.id))
  .map(item => ({ value: item.id, label: categoryPath(item.id) })))

const unitOptions = computed<SelectOption[]>(() => adminUnits.map(unit => ({
  value: unit.code,
  label: `${unitLabel(unit.code)} (${t(`admin.catalog.unitsShort.${unit.code}`)})`,
})))

/* ============================================================== PRODUCTS */

const search = ref('')
const categoryFilter = ref<string | null>(ALL)
const demoOnly = ref(false)
const page = ref(0)
const PAGE_SIZE = 8

const filterCategoryOptions = computed<SelectOption[]>(() => [
  { value: ALL, label: t('admin.catalog.products.allCategories') },
  ...categories.value.map(item => ({ value: item.id, label: categoryPath(item.id) })),
])

const filteredProducts = computed<AdminProduct[]>(() => {
  const query = search.value.trim().toLowerCase().replace('ё', 'е')
  return activeProducts.value.filter((item) => {
    const inCategory = categoryFilter.value === ALL
      || item.categoryId === categoryFilter.value
      || categoryById(item.categoryId)?.parentId === categoryFilter.value
    const inSearch = !query || [item.name.ru, item.name.kk ?? '', item.brand ?? '', ...item.synonyms]
      .some(text => text.toLowerCase().replace('ё', 'е').includes(query))
    return inCategory && inSearch && (!demoOnly.value || item.isDemo)
  })
})

const pageRows = computed(() => filteredProducts.value.slice(page.value * PAGE_SIZE, (page.value + 1) * PAGE_SIZE))
watch([search, categoryFilter, demoOnly], () => {
  page.value = 0
})

type ProductChip = { id: 'search' | 'category' | 'demo', label: string }
const productChips = computed<ProductChip[]>(() => {
  const list: ProductChip[] = []
  if (search.value.trim()) {
    list.push({ id: 'search', label: t('admin.catalog.products.chips.search', { text: search.value.trim() }) })
  }
  if (categoryFilter.value !== ALL) {
    list.push({ id: 'category', label: t('admin.catalog.products.chips.category', { name: categoryPath(categoryFilter.value ?? '') }) })
  }
  if (demoOnly.value) {
    list.push({ id: 'demo', label: t('admin.catalog.products.chips.demo') })
  }
  return list
})
const clearProductFilter = (id: ProductChip['id']) => {
  if (id === 'search') {
    search.value = ''
  }
  else if (id === 'category') {
    categoryFilter.value = ALL
  }
  else {
    demoOnly.value = false
  }
}
const resetProductFilters = () => {
  search.value = ''
  categoryFilter.value = ALL
  demoOnly.value = false
}

const productColumns = computed(() => [
  { key: 'name', label: t('admin.catalog.products.columns.name') },
  { key: 'category', label: t('admin.catalog.products.columns.category') },
  { key: 'brand', label: t('admin.catalog.products.columns.brand') },
  { key: 'unit', label: t('admin.catalog.products.columns.unit') },
  { key: 'offers', label: t('admin.catalog.products.columns.offers'), align: 'end' as const },
  { key: 'demo', label: t('admin.catalog.products.columns.demo') },
  { key: 'actions', label: t('admin.common.actions'), align: 'end' as const },
])

/* ---- product sheet (add / edit) */

type AttrValue = string | number | null
type ProductFormValues = {
  nameRu: string
  nameKk: string
  categoryId: string | null
  brand: string
  baseUnit: string | null
  attrs: Record<string, AttrValue>
  synonyms: string[]
  isDemo: boolean
}

const productSheetOpen = ref(false)
const editingProductId = ref<string | null>(null)
const editingProduct = computed(() => productById(editingProductId.value))
const PRODUCT_FORM_ID = 'admin-product-form'

const productSchema = z.object({
  nameRu: z.string().trim().min(2, t('admin.catalog.productForm.nameRequired')),
  nameKk: z.string(),
  categoryId: z.string().nullable().refine(value => Boolean(value), t('admin.catalog.productForm.categoryRequired')),
  brand: z.string(),
  baseUnit: z.string().nullable().refine(value => Boolean(value), t('admin.catalog.productForm.unitRequired')),
  attrs: z.record(z.string(), z.union([z.string(), z.number()]).nullable()),
  synonyms: z.array(z.string()),
  isDemo: z.boolean(),
})

const emptyProduct = (): ProductFormValues => ({
  nameRu: '', nameKk: '', categoryId: null, brand: '', baseUnit: null, attrs: {}, synonyms: [], isDemo: false,
})

const attrsForForm = (item: AdminProduct): Record<string, AttrValue> => {
  const defs = categoryById(item.categoryId)?.attributeDefs ?? []
  return Object.fromEntries(Object.entries(item.attributes).map(([key, value]) => {
    const def = defs.find(entry => entry.key === key)
    return [key, def?.type === 'NUMBER' && value !== '' && !Number.isNaN(Number(value)) ? Number(value) : value]
  }))
}

const productForm = useForm({
  defaultValues: emptyProduct(),
  validators: { onBlur: productSchema, onSubmit: productSchema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    const saved = saveProduct({
      nameRu: value.nameRu,
      nameKk: value.nameKk,
      categoryId: value.categoryId ?? '',
      brand: value.brand,
      attributes: Object.fromEntries(Object.entries(value.attrs).map(([key, entry]) => [key, entry === null ? '' : String(entry)])),
      synonyms: value.synonyms,
      baseUnit: (value.baseUnit ?? 'PCS') as MeasureUnit,
      isDemo: value.isDemo,
    }, editingProductId.value)
    mockNotSent(editingProductId.value
      ? t('admin.catalog.productForm.doneUpdate', { name: saved.name.ru })
      : t('admin.catalog.productForm.doneCreate', { name: saved.name.ru }))
    productSheetOpen.value = false
  },
})

const formCategoryId = useSelector(productForm.store, formState => formState.values.categoryId)
const activeDefs = computed<AdminAttributeDef[]>(() => categoryById(formCategoryId.value)?.attributeDefs ?? [])

// A product keeps only the attributes that the chosen category defines.
watch(formCategoryId, (id) => {
  const keys = new Set((categoryById(id)?.attributeDefs ?? []).map(def => def.key))
  const current = (productForm.state.values.attrs ?? {}) as Record<string, AttrValue>
  const kept = Object.fromEntries(Object.entries(current).filter(([key]) => keys.has(key)))
  if (Object.keys(kept).length !== Object.keys(current).length) {
    productForm.setFieldValue('attrs', kept)
  }
})

const synonymDraft = ref('')

const addSynonym = (current: unknown, setValue: (value: unknown) => void) => {
  const text = synonymDraft.value.trim()
  const list = Array.isArray(current) ? (current as string[]) : []
  if (text && !list.some(item => item.toLowerCase() === text.toLowerCase())) {
    setValue([...list, text])
  }
  synonymDraft.value = ''
}
const removeSynonym = (current: unknown, text: string, setValue: (value: unknown) => void) => {
  setValue((Array.isArray(current) ? (current as string[]) : []).filter(item => item !== text))
}

const attributeOptions = (def: AdminAttributeDef): SelectOption[] => {
  if (def.type === 'BOOLEAN') {
    return [{ value: 'true', label: t('admin.common.yes') }, { value: 'false', label: t('admin.common.no') }]
  }
  return (def.options ?? []).map(option => ({ value: option.value, label: option.label }))
}

const openProductCreate = () => {
  tab.value = 'products'
  editingProductId.value = null
  synonymDraft.value = ''
  productForm.reset(emptyProduct())
  productSheetOpen.value = true
}
const openProductEdit = (item: AdminProduct) => {
  editingProductId.value = item.id
  synonymDraft.value = ''
  productForm.reset({
    nameRu: item.name.ru,
    nameKk: item.name.kk ?? '',
    categoryId: item.categoryId,
    brand: item.brand ?? '',
    baseUnit: item.baseUnit,
    attrs: attrsForForm(item),
    synonyms: [...item.synonyms],
    isDemo: item.isDemo,
  })
  productSheetOpen.value = true
}

/* ---- merge duplicates */

const mergeOpen = ref(false)
const mergeSourceId = ref<string | null>(null)
const mergeTargetId = ref<string | null>(null)
const mergeConfirmed = ref(false)
const mergeSource = computed(() => productById(mergeSourceId.value))
const mergeTarget = computed(() => productById(mergeTargetId.value))

const mergeTargetOptions = computed<SelectOption[]>(() => {
  const source = mergeSource.value
  return activeProducts.value
    .filter(item => item.id !== source?.id)
    .sort((a, b) => Number(b.categoryId === source?.categoryId) - Number(a.categoryId === source?.categoryId))
    .map(item => ({ value: item.id, label: `${item.name.ru}${item.brand ? ` · ${item.brand}` : ''}` }))
})

const mergeDifferences = computed(() => {
  const source = mergeSource.value
  const target = mergeTarget.value
  if (!source || !target) {
    return []
  }
  return compareOfferWithProduct(
    { brand: source.brand, attributes: source.attributes },
    target,
    categoryById(target.categoryId),
    { brand: t('admin.matching.brand'), yes: t('admin.common.yes'), no: t('admin.common.no') },
  ).filter(row => row.state === 'different' || row.state === 'missing')
})
const differentCategory = computed(() => Boolean(mergeSource.value && mergeTarget.value && mergeSource.value.categoryId !== mergeTarget.value.categoryId))

const openMerge = (item: AdminProduct) => {
  mergeSourceId.value = item.id
  mergeTargetId.value = null
  mergeConfirmed.value = false
  mergeOpen.value = true
}
const confirmMerge = () => {
  const source = mergeSource.value
  const target = mergeTarget.value
  if (!source || !target || !mergeConfirmed.value) {
    return
  }
  mergeProducts(source.id, target.id)
  mockNotSent(t('admin.catalog.merge.done', { source: source.name.ru, target: target.name.ru }))
  mergeOpen.value = false
}
watch(mergeTargetId, () => {
  mergeConfirmed.value = false
})

/* ============================================================== CATEGORIES */

const selectedCategoryId = ref<string>(categories.value.find(item => item.parentId !== null)?.id ?? categories.value[0]?.id ?? '')
const selectedCategory = computed<AdminCategory | null>(() => categoryList.value.find(item => item.id === selectedCategoryId.value) ?? categoryList.value[0] ?? null)
const rootCategories = computed(() => categoryList.value.filter(item => item.parentId === null).sort((a, b) => a.sortOrder - b.sortOrder))
const childrenOf = (id: string) => categoryList.value.filter(item => item.parentId === id).sort((a, b) => a.sortOrder - b.sortOrder)

const treeOpen = ref(false)
const pickCategory = (id: string) => {
  selectedCategoryId.value = id
  treeOpen.value = false
}

const ATTRIBUTE_TYPES: AttributeType[] = ['TEXT', 'NUMBER', 'ENUM', 'BOOLEAN']

/* ---- category sheet */

const categorySheetOpen = ref(false)
const editingCategoryId = ref<string | null>(null)
const editingCategory = computed(() => categoryById(editingCategoryId.value))
const CATEGORY_FORM_ID = 'admin-category-form'
const ROOT = 'root'

const categorySchema = z.object({
  nameRu: z.string().trim().min(2, t('admin.catalog.categoryForm.nameRequired')),
  nameKk: z.string(),
  parentId: z.string().nullable(),
  slug: z.string().regex(/^[a-z0-9]+(-[a-z0-9]+)*$/, t('admin.catalog.categoryForm.slugInvalid')),
})

const categoryForm = useForm({
  defaultValues: { nameRu: '', nameKk: '', parentId: ROOT as string | null, slug: '' },
  validators: { onBlur: categorySchema, onSubmit: categorySchema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    const id = saveCategory({
      nameRu: value.nameRu,
      nameKk: value.nameKk,
      parentId: value.parentId === ROOT ? null : value.parentId,
      slug: value.slug,
    }, editingCategoryId.value)
    selectedCategoryId.value = id
    mockNotSent(editingCategoryId.value
      ? t('admin.catalog.categoryForm.doneUpdate', { name: value.nameRu })
      : t('admin.catalog.categoryForm.doneCreate', { name: value.nameRu }))
    categorySheetOpen.value = false
  },
})

const parentOptions = computed<SelectOption[]>(() => [
  { value: ROOT, label: t('admin.catalog.categoryForm.noParent') },
  ...rootCategories.value
    .filter(item => item.id !== editingCategoryId.value)
    .map(item => ({ value: item.id, label: item.name.ru })),
])
// A category that already has children stays a top-level one.
const canChooseParent = computed(() => !editingCategoryId.value || childrenOf(editingCategoryId.value).length === 0)

const openCategoryCreate = (parentId: string | null = null) => {
  editingCategoryId.value = null
  categoryForm.reset({ nameRu: '', nameKk: '', parentId: parentId ?? ROOT, slug: '' })
  categorySheetOpen.value = true
}
const openCategoryEdit = (item: AdminCategory) => {
  editingCategoryId.value = item.id
  categoryForm.reset({ nameRu: item.name.ru, nameKk: item.name.kk ?? '', parentId: item.parentId ?? ROOT, slug: item.slug })
  categorySheetOpen.value = true
}

/* ---- attribute sheet */

type AttributeFormValues = {
  key: string
  nameRu: string
  nameKk: string
  type: string | null
  unit: string
  optionsText: string
  filterable: boolean
  matchRelevant: boolean
}

const attributeSheetOpen = ref(false)
const editingAttributeKey = ref<string | null>(null)
const ATTRIBUTE_FORM_ID = 'admin-attribute-form'

const attributeSchema = z.object({
  key: z.string().regex(/^[a-z][a-z0-9_]*$/, t('admin.catalog.attributeForm.keyInvalid')),
  nameRu: z.string().trim().min(2, t('admin.catalog.attributeForm.nameRequired')),
  nameKk: z.string(),
  type: z.string().nullable().refine(value => Boolean(value), t('admin.catalog.attributeForm.typeRequired')),
  unit: z.string(),
  optionsText: z.string(),
  filterable: z.boolean(),
  matchRelevant: z.boolean(),
}).superRefine((value, ctx) => {
  if (value.type === 'ENUM' && value.optionsText.split('\n').filter(line => line.trim()).length < 2) {
    ctx.addIssue({ code: 'custom', path: ['optionsText'], message: t('admin.catalog.attributeForm.optionsRequired') })
  }
})

const emptyAttribute = (): AttributeFormValues => ({
  key: '', nameRu: '', nameKk: '', type: null, unit: '', optionsText: '', filterable: false, matchRelevant: false,
})

const slug = (text: string) => text.trim().toLowerCase().replace(/\s+/g, '_')

const attributeForm = useForm({
  defaultValues: emptyAttribute(),
  validators: { onBlur: attributeSchema, onSubmit: attributeSchema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    const owner = selectedCategory.value
    if (!owner) {
      return
    }
    const type = value.type as AttributeType
    const options = type === 'ENUM'
      ? value.optionsText.split('\n').map(line => line.trim()).filter(Boolean).map(label => ({ value: slug(label), label }))
      : null
    saveAttributeDef(owner.id, {
      key: value.key,
      name: { ru: value.nameRu.trim(), kk: value.nameKk.trim() || null },
      type,
      unit: type === 'NUMBER' ? value.unit.trim() || null : null,
      options,
      filterable: value.filterable,
      matchRelevant: value.matchRelevant,
    }, editingAttributeKey.value)
    mockNotSent(t('admin.catalog.attributeForm.done', { name: value.nameRu.trim() }))
    attributeSheetOpen.value = false
  },
})
const attributeType = useSelector(attributeForm.store, formState => formState.values.type)

const attributeTypeOptions = computed<SelectOption[]>(() => ATTRIBUTE_TYPES.map(type => ({ value: type, label: t(`admin.catalog.attributeTypes.${type}`) })))

const openAttributeCreate = () => {
  editingAttributeKey.value = null
  attributeForm.reset(emptyAttribute())
  attributeSheetOpen.value = true
}
const openAttributeEdit = (def: AdminAttributeDef) => {
  editingAttributeKey.value = def.key
  attributeForm.reset({
    key: def.key,
    nameRu: def.name.ru,
    nameKk: def.name.kk ?? '',
    type: def.type,
    unit: def.unit ?? '',
    optionsText: (def.options ?? []).map(option => option.label).join('\n'),
    filterable: def.filterable,
    matchRelevant: def.matchRelevant,
  })
  attributeSheetOpen.value = true
}

/* ---- required documents sheet */

type RequiredDraft = Record<string, { on: boolean, mandatory: boolean, note: string }>

const requiredOpen = ref(false)
const requiredDraft = ref<RequiredDraft>({})

const openRequired = () => {
  const owner = selectedCategory.value
  if (!owner) {
    return
  }
  requiredDraft.value = Object.fromEntries(documentTypes.value.map((type) => {
    const current = owner.requiredDocuments.find(item => item.documentType === type.code)
    return [type.code, { on: Boolean(current), mandatory: current?.mandatory ?? true, note: current?.note ?? '' }]
  }))
  requiredOpen.value = true
}
const saveRequired = () => {
  const owner = selectedCategory.value
  if (!owner) {
    return
  }
  setRequiredDocuments(owner.id, documentTypes.value
    .filter(type => requiredDraft.value[type.code]?.on)
    .map(type => ({
      documentType: type.code,
      mandatory: requiredDraft.value[type.code]!.mandatory,
      note: requiredDraft.value[type.code]!.note.trim() || null,
    })))
  mockNotSent(t('admin.catalog.required.done', { name: owner.name.ru }))
  requiredOpen.value = false
}

/* ============================================================== REFERENCES */

type RefKind = 'zone' | 'docType'

const refOpen = ref(false)
const refKind = ref<RefKind>('zone')
const refEditId = ref<string | null>(null)
const REF_FORM_ID = 'admin-reference-form'

const refSchema = z.object({
  code: z.string(),
  name: z.string().trim().min(2, t('admin.catalog.refForm.nameRequired')),
  description: z.string().max(300, t('admin.catalog.refForm.descriptionMax')),
}).superRefine((value, ctx) => {
  if (refKind.value === 'docType' && !/^[A-Za-z][A-Za-z0-9_]*$/.test(value.code.trim())) {
    ctx.addIssue({ code: 'custom', path: ['code'], message: t('admin.catalog.refForm.codeInvalid') })
  }
})

const refForm = useForm({
  defaultValues: { code: '', name: '', description: '' },
  validators: { onBlur: refSchema, onSubmit: refSchema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    if (refKind.value === 'zone') {
      saveZone({ name: value.name, description: value.description }, refEditId.value)
    }
    else {
      saveDocumentType({ code: value.code, name: value.name, description: value.description }, refEditId.value)
    }
    mockNotSent(t('admin.catalog.refForm.done', { name: value.name.trim() }))
    refOpen.value = false
  },
})

const openRef = (kind: RefKind, editId: string | null) => {
  refKind.value = kind
  refEditId.value = editId
  if (kind === 'zone') {
    const zone = zones.value.find(item => item.id === editId)
    refForm.reset({ code: '', name: zone?.name ?? '', description: zone?.description ?? '' })
  }
  else {
    const type = documentTypes.value.find(item => item.code === editId)
    refForm.reset({ code: type?.code ?? '', name: type?.name ?? '', description: type?.description ?? '' })
  }
  refOpen.value = true
}

const visibleZones = computed(() => (emptyMode.value ? [] : [...zones.value].sort((a, b) => a.sortOrder - b.sortOrder)))
const visibleDocTypes = computed(() => (emptyMode.value ? [] : documentTypes.value))
const dimensionLabel = (dimension: string) => t(`admin.catalog.dimensions.${dimension}`)
</script>

<template>
  <div>
    <OPageHeader
      :eyebrow="t('admin.catalog.eyebrow')"
      :title="t('admin.catalog.title')"
      :description="t('admin.catalog.description')"
    >
      <template #actions>
        <div class="hidden @3xl:block">
          <OButton
            icon-left="plus"
            @click="openProductCreate"
          >
            {{ t('admin.catalog.addProduct') }}
          </OButton>
        </div>
      </template>
    </OPageHeader>

    <OMobileAction>
      <OButton
        block
        icon-left="plus"
        @click="openProductCreate"
      >
        {{ t('admin.catalog.addProduct') }}
      </OButton>
    </OMobileAction>

    <OAlert
      v-if="state === 'error'"
      tone="error"
      :title="t('admin.common.errorTitle')"
    >
      {{ t('admin.catalog.errorText') }}
      <template #actions>
        <OButton
          size="sm"
          variant="secondary"
          icon-left="refresh"
          @click="retry"
        >
          {{ t('admin.common.retry') }}
        </OButton>
      </template>
    </OAlert>

    <OTabs
      v-else
      v-model="tab"
      :items="tabItems"
      :label="t('admin.catalog.tabsLabel')"
    >
      <!-- ============================================================ products -->
      <template #panel-products>
        <div class="flex flex-col gap-4">
          <OAlert
            tone="info"
            icon="info"
          >
            {{ t('admin.catalog.products.rule') }}
          </OAlert>

          <div class="grid grid-cols-1 gap-3 @3xl:grid-cols-[minmax(0,2fr)_minmax(0,1.5fr)_auto] @3xl:items-end">
            <OInput
              v-model="search"
              type="search"
              icon-left="search"
              clearable
              :label="t('admin.catalog.products.searchLabel')"
              :placeholder="t('admin.catalog.products.searchPlaceholder')"
            />
            <OSelect
              v-model="categoryFilter"
              :label="t('admin.catalog.products.categoryLabel')"
              :options="filterCategoryOptions"
            />
            <OChip
              v-model:pressed="demoOnly"
              icon="info"
              class="self-start @3xl:mb-1.5"
            >
              {{ t('admin.catalog.products.demoOnly') }}
            </OChip>
          </div>
          <div
            v-if="productChips.length"
            class="flex flex-wrap items-center gap-2"
            role="group"
            :aria-label="t('admin.common.activeFilters')"
          >
            <OChip
              v-for="chip in productChips"
              :key="chip.id"
              removable
              :remove-label="t('admin.common.removeFilter', { name: chip.label })"
              @remove="clearProductFilter(chip.id)"
            >
              {{ chip.label }}
            </OChip>
            <OButton
              variant="ghost"
              size="sm"
              @click="resetProductFilters"
            >
              {{ t('admin.common.resetFilters') }}
            </OButton>
          </div>

          <div
            v-if="loading"
            aria-busy="true"
          >
            <OTable
              class="hidden @3xl:block"
              loading
              :loading-rows="5"
              :columns="productColumns"
              :rows="[]"
              :row-key="(row: AdminProduct) => row.id"
              :caption="t('admin.catalog.products.caption')"
            />
            <div class="flex flex-col gap-3 @3xl:hidden">
              <OSkeleton
                v-for="index in 3"
                :key="index"
                shape="block"
                height="8rem"
              />
              <p
                class="sr-only"
                role="status"
              >
                {{ $t('common.loading') }}
              </p>
            </div>
          </div>

          <OEmptyState
            v-else-if="filteredProducts.length === 0"
            :kind="productChips.length ? 'nothing-found' : 'no-data'"
            :title="productChips.length ? t('admin.catalog.products.noMatchTitle') : t('admin.catalog.products.emptyTitle')"
            :description="productChips.length ? t('admin.catalog.products.noMatchText') : t('admin.catalog.products.emptyText')"
          >
            <template #actions>
              <OButton
                v-if="productChips.length"
                variant="secondary"
                @click="resetProductFilters"
              >
                {{ t('admin.common.resetFilters') }}
              </OButton>
              <OButton
                v-else
                icon-left="plus"
                @click="openProductCreate"
              >
                {{ t('admin.catalog.addProduct') }}
              </OButton>
            </template>
          </OEmptyState>

          <template v-else>
            <OTable
              class="hidden @3xl:block"
              :columns="productColumns"
              :rows="pageRows"
              :row-key="(row: AdminProduct) => row.id"
              :caption="t('admin.catalog.products.caption')"
            >
              <template #cell-name="{ row }">
                <span class="block font-semibold wrap-break-word">{{ row.name.ru }}</span>
                <span
                  v-if="row.name.kk"
                  class="block text-xs text-muted"
                >{{ row.name.kk }}</span>
                <span
                  v-else
                  class="inline-flex items-center gap-1 text-xs text-warn"
                >
                  <OIcon
                    name="alert"
                    :size="12"
                  />{{ t('admin.catalog.noKk') }}
                </span>
              </template>
              <template #cell-category="{ row }">
                {{ categoryPath(row.categoryId) }}
              </template>
              <template #cell-brand="{ row }">
                <span v-if="row.brand">{{ row.brand }}</span>
                <span
                  v-else
                  class="text-muted"
                >{{ t('admin.catalog.products.noBrand') }}</span>
              </template>
              <template #cell-unit="{ row }">
                {{ unitLabel(row.baseUnit) }}
              </template>
              <template #cell-offers="{ row }">
                <span class="tabular-nums">{{ row.offersCount }}</span>
              </template>
              <template #cell-demo="{ row }">
                <OBadge
                  v-if="row.isDemo"
                  icon="info"
                >
                  {{ t('admin.catalog.products.demoBadge') }}
                </OBadge>
                <span
                  v-else
                  class="text-muted"
                >—<span class="sr-only">{{ t('admin.catalog.products.notDemo') }}</span></span>
              </template>
              <template #cell-actions="{ row }">
                <span class="inline-flex flex-wrap justify-end gap-1">
                  <OButton
                    variant="ghost"
                    size="sm"
                    @click="openProductEdit(row)"
                  >
                    {{ t('admin.catalog.products.edit') }}
                  </OButton>
                  <OButton
                    variant="ghost"
                    size="sm"
                    @click="openMerge(row)"
                  >
                    {{ t('admin.catalog.products.merge') }}
                  </OButton>
                </span>
              </template>
            </OTable>

            <ul class="flex flex-col gap-3 @3xl:hidden">
              <OCard
                v-for="item in pageRows"
                :key="item.id"
                as="li"
              >
                <template #header>
                  <div class="min-w-0">
                    <h3 class="text-sm font-semibold wrap-break-word text-ink">
                      {{ item.name.ru }}
                    </h3>
                    <p
                      v-if="item.name.kk"
                      class="text-xs text-muted"
                    >
                      {{ item.name.kk }}
                    </p>
                    <p
                      v-else
                      class="inline-flex items-center gap-1 text-xs text-warn"
                    >
                      <OIcon
                        name="alert"
                        :size="12"
                      />{{ t('admin.catalog.noKk') }}
                    </p>
                  </div>
                  <OBadge
                    v-if="item.isDemo"
                    icon="info"
                  >
                    {{ t('admin.catalog.products.demoBadge') }}
                  </OBadge>
                </template>
                <p class="text-xs text-muted">
                  {{ categoryPath(item.categoryId) }} · {{ item.brand ?? t('admin.catalog.products.noBrand') }} · {{ unitLabel(item.baseUnit) }}
                </p>
                <p class="text-xs text-muted">
                  {{ t('admin.catalog.products.offersCount', { count: item.offersCount }) }}
                </p>
                <template #footer>
                  <OButton
                    variant="ghost"
                    size="sm"
                    @click="openProductEdit(item)"
                  >
                    {{ t('admin.catalog.products.edit') }}
                  </OButton>
                  <OButton
                    variant="ghost"
                    size="sm"
                    @click="openMerge(item)"
                  >
                    {{ t('admin.catalog.products.merge') }}
                  </OButton>
                </template>
              </OCard>
            </ul>

            <OPagination
              v-if="filteredProducts.length > PAGE_SIZE"
              v-model:page="page"
              :size="PAGE_SIZE"
              :total-elements="filteredProducts.length"
            />
          </template>
        </div>
      </template>

      <!-- ============================================================ categories -->
      <template #panel-categories>
        <div
          v-if="loading"
          class="grid grid-cols-1 gap-6 @3xl:grid-cols-[18rem_minmax(0,1fr)]"
          aria-busy="true"
        >
          <OSkeleton
            shape="block"
            height="14rem"
          />
          <OSkeleton
            shape="block"
            height="22rem"
          />
          <p
            class="sr-only"
            role="status"
          >
            {{ $t('common.loading') }}
          </p>
        </div>

        <OEmptyState
          v-else-if="!selectedCategory"
          kind="no-data"
          :title="t('admin.catalog.categories.emptyTitle')"
          :description="t('admin.catalog.categories.emptyText')"
        >
          <template #actions>
            <OButton
              icon-left="plus"
              @click="openCategoryCreate()"
            >
              {{ t('admin.catalog.categories.add') }}
            </OButton>
          </template>
        </OEmptyState>

        <div
          v-else
          class="grid grid-cols-1 gap-6 @3xl:grid-cols-[18rem_minmax(0,1fr)]"
        >
          <!-- tree -->
          <div class="flex min-w-0 flex-col gap-3">
            <OButton
              class="@3xl:hidden"
              variant="secondary"
              :icon-right="treeOpen ? 'down' : 'chevron'"
              :aria-expanded="treeOpen"
              aria-controls="category-tree"
              @click="treeOpen = !treeOpen"
            >
              {{ t('admin.catalog.categories.treeToggle', { name: selectedCategory.name.ru }) }}
            </OButton>
            <div
              id="category-tree"
              :class="treeOpen ? 'flex' : 'hidden @3xl:flex'"
              class="flex-col gap-3"
            >
              <nav
                :aria-label="t('admin.catalog.categories.treeLabel')"
                class="rounded-component border border-line bg-surface p-2"
              >
                <ul class="flex flex-col gap-0.5">
                  <li
                    v-for="root in rootCategories"
                    :key="root.id"
                  >
                    <button
                      type="button"
                      class="flex min-h-10 w-full items-center gap-2 rounded-control px-3 py-2 text-left text-sm font-semibold transition-colors duration-short"
                      :class="root.id === selectedCategory.id ? 'bg-pear text-pear-ink' : 'text-ink hover:bg-canvas'"
                      :aria-current="root.id === selectedCategory.id ? 'true' : undefined"
                      @click="pickCategory(root.id)"
                    >
                      <span class="min-w-0 flex-1 truncate">{{ root.name.ru }}</span>
                      <span
                        v-if="!root.name.kk"
                        class="inline-flex items-center gap-1 text-xs font-normal"
                      >
                        <OIcon
                          name="alert"
                          :size="12"
                        />{{ t('admin.catalog.categories.noKkShort') }}
                      </span>
                    </button>
                    <ul
                      v-if="childrenOf(root.id).length"
                      class="mt-0.5 ms-4 flex flex-col gap-0.5 border-s border-line ps-2"
                    >
                      <li
                        v-for="child in childrenOf(root.id)"
                        :key="child.id"
                      >
                        <button
                          type="button"
                          class="flex min-h-10 w-full items-center gap-2 rounded-control px-3 py-2 text-left text-sm transition-colors duration-short"
                          :class="child.id === selectedCategory.id ? 'bg-pear text-pear-ink' : 'text-ink hover:bg-canvas'"
                          :aria-current="child.id === selectedCategory.id ? 'true' : undefined"
                          @click="pickCategory(child.id)"
                        >
                          <span class="min-w-0 flex-1 truncate">{{ child.name.ru }}</span>
                          <span
                            v-if="!child.name.kk"
                            class="inline-flex items-center gap-1 text-xs"
                          >
                            <OIcon
                              name="alert"
                              :size="12"
                            />{{ t('admin.catalog.categories.noKkShort') }}
                          </span>
                        </button>
                      </li>
                    </ul>
                  </li>
                </ul>
              </nav>
              <OButton
                variant="secondary"
                icon-left="plus"
                @click="openCategoryCreate()"
              >
                {{ t('admin.catalog.categories.add') }}
              </OButton>
            </div>
          </div>

          <!-- selected category -->
          <OCard
            as="article"
            class="min-w-0"
          >
            <div class="flex flex-wrap items-start justify-between gap-3">
              <div class="min-w-0">
                <h2 class="font-display text-lg font-semibold wrap-break-word text-ink">
                  {{ selectedCategory.name.ru }}
                </h2>
                <p
                  v-if="selectedCategory.name.kk"
                  class="text-sm text-muted"
                >
                  {{ selectedCategory.name.kk }}
                </p>
                <OBadge
                  v-else
                  class="mt-1"
                  tone="warn"
                  icon="alert"
                >
                  {{ t('admin.catalog.noKk') }}
                </OBadge>
              </div>
              <div class="flex flex-wrap gap-2">
                <OButton
                  v-if="selectedCategory.parentId === null"
                  variant="secondary"
                  size="sm"
                  icon-left="plus"
                  @click="openCategoryCreate(selectedCategory.id)"
                >
                  {{ t('admin.catalog.categories.addChild') }}
                </OButton>
                <OButton
                  variant="secondary"
                  size="sm"
                  icon-left="settings"
                  @click="openCategoryEdit(selectedCategory)"
                >
                  {{ t('admin.catalog.categories.edit') }}
                </OButton>
              </div>
            </div>

            <section
              class="flex flex-col gap-3"
              aria-labelledby="cat-attrs-heading"
            >
              <div class="flex flex-wrap items-center justify-between gap-2">
                <h3
                  id="cat-attrs-heading"
                  class="text-sm font-semibold text-ink"
                >
                  {{ t('admin.catalog.attributes.title') }}
                </h3>
                <OButton
                  variant="ghost"
                  size="sm"
                  icon-left="plus"
                  @click="openAttributeCreate"
                >
                  {{ t('admin.catalog.attributes.add') }}
                </OButton>
              </div>
              <p class="text-xs text-muted">
                {{ t('admin.catalog.attributes.hint') }}
              </p>
              <p
                v-if="selectedCategory.attributeDefs.length === 0"
                class="rounded-field bg-canvas px-4 py-3 text-sm text-muted"
              >
                {{ t('admin.catalog.attributes.none') }}
              </p>
              <ul
                v-else
                class="flex flex-col gap-2"
              >
                <li
                  v-for="def in selectedCategory.attributeDefs"
                  :key="def.key"
                  class="flex flex-wrap items-start justify-between gap-2 rounded-field border border-line px-3 py-2.5"
                >
                  <div class="min-w-0">
                    <p class="text-sm font-medium wrap-break-word text-ink">
                      {{ def.name.ru }}
                      <span
                        v-if="def.name.kk"
                        class="font-normal text-muted"
                      >· {{ def.name.kk }}</span>
                    </p>
                    <p class="text-xs text-muted">
                      <code class="font-mono">{{ def.key }}</code>
                      · {{ t(`admin.catalog.attributeTypes.${def.type}`) }}<template v-if="def.unit">
                        , {{ def.unit }}
                      </template>
                      <template v-if="def.options">
                        · {{ def.options.map(option => option.label).join(', ') }}
                      </template>
                    </p>
                    <p class="mt-1.5 flex flex-wrap gap-1.5">
                      <OBadge
                        v-if="def.matchRelevant"
                        size="sm"
                        tone="info"
                        icon="compare"
                      >
                        {{ t('admin.catalog.attributes.matchRelevant') }}
                      </OBadge>
                      <OBadge
                        v-if="def.filterable"
                        size="sm"
                        icon="filter"
                      >
                        {{ t('admin.catalog.attributes.filterable') }}
                      </OBadge>
                    </p>
                  </div>
                  <OButton
                    variant="ghost"
                    size="sm"
                    @click="openAttributeEdit(def)"
                  >
                    {{ t('admin.catalog.attributes.edit') }}
                  </OButton>
                </li>
              </ul>
            </section>

            <section
              class="flex flex-col gap-3"
              aria-labelledby="cat-docs-heading"
            >
              <div class="flex flex-wrap items-center justify-between gap-2">
                <h3
                  id="cat-docs-heading"
                  class="text-sm font-semibold text-ink"
                >
                  {{ t('admin.catalog.required.title') }}
                </h3>
                <OButton
                  variant="ghost"
                  size="sm"
                  icon-left="settings"
                  @click="openRequired"
                >
                  {{ t('admin.catalog.required.edit') }}
                </OButton>
              </div>
              <p class="text-xs text-muted">
                {{ t('admin.catalog.required.hint') }}
              </p>
              <p
                v-if="selectedCategory.requiredDocuments.length === 0"
                class="rounded-field bg-canvas px-4 py-3 text-sm text-muted"
              >
                {{ t('admin.catalog.required.none') }}
              </p>
              <ul
                v-else
                class="flex flex-col gap-2"
              >
                <li
                  v-for="item in selectedCategory.requiredDocuments"
                  :key="item.documentType"
                  class="flex flex-wrap items-center justify-between gap-2 rounded-field border border-line px-3 py-2.5"
                >
                  <div class="min-w-0">
                    <p class="text-sm font-medium wrap-break-word text-ink">
                      {{ typeName(item.documentType) }}
                    </p>
                    <p
                      v-if="item.note"
                      class="text-xs text-muted"
                    >
                      {{ item.note }}
                    </p>
                  </div>
                  <OBadge
                    size="sm"
                    :tone="item.mandatory ? 'warn' : 'neutral'"
                    :icon="item.mandatory ? 'file' : 'info'"
                  >
                    {{ item.mandatory ? t('admin.catalog.required.mandatory') : t('admin.catalog.required.optional') }}
                  </OBadge>
                </li>
              </ul>
            </section>
          </OCard>
        </div>
      </template>

      <!-- ============================================================ references -->
      <template #panel-references>
        <div
          v-if="loading"
          class="flex flex-col gap-4"
          aria-busy="true"
        >
          <OSkeleton
            v-for="index in 3"
            :key="index"
            shape="block"
            height="9rem"
          />
          <p
            class="sr-only"
            role="status"
          >
            {{ $t('common.loading') }}
          </p>
        </div>
        <div
          v-else
          class="flex flex-col gap-6"
        >
          <OAlert
            tone="info"
            icon="info"
          >
            {{ t('admin.catalog.references.tempNote') }}
          </OAlert>

          <OCard as="section">
            <template #header>
              <div class="min-w-0">
                <h2 class="text-base font-semibold text-ink">
                  {{ t('admin.catalog.references.zonesTitle') }}
                </h2>
                <p class="text-xs text-muted">
                  {{ t('admin.catalog.references.zonesHint') }}
                </p>
              </div>
              <OButton
                variant="secondary"
                size="sm"
                icon-left="plus"
                @click="openRef('zone', null)"
              >
                {{ t('admin.catalog.references.addZone') }}
              </OButton>
            </template>
            <OEmptyState
              v-if="visibleZones.length === 0"
              kind="no-data"
              :title="t('admin.catalog.references.zonesEmpty')"
              :description="t('admin.catalog.references.zonesEmptyText')"
            />
            <ul
              v-else
              class="flex flex-col divide-y divide-line"
            >
              <li
                v-for="zone in visibleZones"
                :key="zone.id"
                class="flex flex-wrap items-center justify-between gap-2 py-2.5 first:pt-0 last:pb-0"
              >
                <div class="min-w-0">
                  <p class="text-sm font-medium wrap-break-word text-ink">
                    {{ zone.name }}
                  </p>
                  <p
                    v-if="zone.description"
                    class="text-xs text-muted"
                  >
                    {{ zone.description }}
                  </p>
                </div>
                <OButton
                  variant="ghost"
                  size="sm"
                  @click="openRef('zone', zone.id)"
                >
                  {{ t('admin.catalog.references.edit') }}
                </OButton>
              </li>
            </ul>
          </OCard>

          <OCard as="section">
            <template #header>
              <div class="min-w-0">
                <h2 class="text-base font-semibold text-ink">
                  {{ t('admin.catalog.references.docTypesTitle') }}
                </h2>
                <p class="text-xs text-muted">
                  {{ t('admin.catalog.references.docTypesHint') }}
                </p>
              </div>
              <OButton
                variant="secondary"
                size="sm"
                icon-left="plus"
                @click="openRef('docType', null)"
              >
                {{ t('admin.catalog.references.addDocType') }}
              </OButton>
            </template>
            <OEmptyState
              v-if="visibleDocTypes.length === 0"
              kind="no-data"
              :title="t('admin.catalog.references.docTypesEmpty')"
              :description="t('admin.catalog.references.docTypesEmptyText')"
            />
            <ul
              v-else
              class="flex flex-col divide-y divide-line"
            >
              <li
                v-for="type in visibleDocTypes"
                :key="type.code"
                class="flex flex-wrap items-center justify-between gap-2 py-2.5 first:pt-0 last:pb-0"
              >
                <div class="min-w-0">
                  <p class="text-sm font-medium wrap-break-word text-ink">
                    {{ type.name }}
                    <code class="ms-1 font-mono text-xs font-normal text-muted">{{ type.code }}</code>
                  </p>
                  <p
                    v-if="type.description"
                    class="text-xs text-muted"
                  >
                    {{ type.description }}
                  </p>
                </div>
                <OButton
                  variant="ghost"
                  size="sm"
                  @click="openRef('docType', type.code)"
                >
                  {{ t('admin.catalog.references.edit') }}
                </OButton>
              </li>
            </ul>
          </OCard>

          <OCard as="section">
            <template #header>
              <div class="min-w-0">
                <h2 class="text-base font-semibold text-ink">
                  {{ t('admin.catalog.references.unitsTitle') }}
                </h2>
                <p class="text-xs text-muted">
                  {{ t('admin.catalog.references.unitsHint') }}
                </p>
              </div>
            </template>
            <ul class="grid grid-cols-1 gap-2 sm:grid-cols-2">
              <li
                v-for="unit in adminUnits"
                :key="unit.code"
                class="flex items-center justify-between gap-2 rounded-field border border-line px-3 py-2 text-sm"
              >
                <span class="text-ink">{{ unitLabel(unit.code) }} <span class="text-muted">({{ t(`admin.catalog.unitsShort.${unit.code}`) }})</span></span>
                <span class="text-xs text-muted">{{ dimensionLabel(unit.dimension) }}</span>
              </li>
            </ul>
            <h3 class="text-sm font-semibold text-ink">
              {{ t('admin.catalog.references.packKindsTitle') }}
            </h3>
            <ul class="flex flex-wrap gap-2">
              <li
                v-for="kind in adminPackKinds"
                :key="kind"
              >
                <OBadge>{{ t(`admin.catalog.packKinds.${kind}`) }}</OBadge>
              </li>
            </ul>
          </OCard>
        </div>
      </template>
    </OTabs>

    <!-- ============================================================ product sheet -->
    <OSheet
      v-model:open="productSheetOpen"
      :title="editingProduct ? t('admin.catalog.productForm.editTitle') : t('admin.catalog.productForm.createTitle')"
      :description="t('admin.catalog.productForm.description')"
    >
      <OForm
        :id="PRODUCT_FORM_ID"
        :form="productForm"
        class="pb-4"
      >
        <OFormInput
          name="nameRu"
          :label="t('admin.catalog.productForm.nameRu')"
          required
        />
        <OFormInput
          name="nameKk"
          :label="t('admin.catalog.productForm.nameKk')"
          :hint="t('admin.catalog.productForm.nameKkHint')"
        />
        <OFormSelect
          name="categoryId"
          :label="t('admin.catalog.productForm.category')"
          :placeholder="t('admin.catalog.productForm.categoryPlaceholder')"
          :options="categorySelectOptions"
          required
        />
        <OFormInput
          name="brand"
          :label="t('admin.catalog.productForm.brand')"
          :hint="t('admin.catalog.productForm.brandHint')"
        />
        <OFormSelect
          name="baseUnit"
          :label="t('admin.catalog.productForm.baseUnit')"
          :hint="t('admin.catalog.productForm.baseUnitHint')"
          :placeholder="t('admin.catalog.productForm.unitPlaceholder')"
          :options="unitOptions"
          required
        />

        <fieldset class="flex flex-col gap-4 rounded-component border border-line p-4">
          <legend class="px-1 text-sm font-semibold text-ink">
            {{ t('admin.catalog.productForm.attributes') }}
          </legend>
          <p
            v-if="!formCategoryId"
            class="text-xs text-muted"
          >
            {{ t('admin.catalog.productForm.attributesPickCategory') }}
          </p>
          <p
            v-else-if="activeDefs.length === 0"
            class="text-xs text-muted"
          >
            {{ t('admin.catalog.productForm.attributesNone') }}
          </p>
          <template v-else>
            <p class="text-xs text-muted">
              {{ t('admin.catalog.productForm.attributesHint') }}
            </p>
            <template
              v-for="def in activeDefs"
              :key="def.key"
            >
              <OFormInput
                v-if="def.type === 'TEXT'"
                :name="`attrs.${def.key}`"
                :label="def.name.ru"
                :hint="def.matchRelevant ? t('admin.catalog.productForm.relevantHint') : undefined"
              />
              <OFormInput
                v-else-if="def.type === 'NUMBER'"
                :name="`attrs.${def.key}`"
                type="number"
                inputmode="decimal"
                step="any"
                :suffix="def.unit ?? undefined"
                :label="def.name.ru"
                :hint="def.matchRelevant ? t('admin.catalog.productForm.relevantHint') : undefined"
              />
              <OFormSelect
                v-else
                :name="`attrs.${def.key}`"
                :label="def.name.ru"
                :placeholder="t('admin.catalog.productForm.notSpecified')"
                :options="attributeOptions(def)"
                :hint="def.matchRelevant ? t('admin.catalog.productForm.relevantHint') : undefined"
              />
            </template>
          </template>
        </fieldset>

        <OFormField
          v-slot="field"
          name="synonyms"
          :label="t('admin.catalog.productForm.synonyms')"
          :hint="t('admin.catalog.productForm.synonymsHint')"
        >
          <div class="flex flex-col gap-2">
            <div class="flex gap-2">
              <OInput
                :id="field.id"
                v-model="synonymDraft"
                class="min-w-0 flex-1"
                :described-by="field.describedBy"
                :placeholder="t('admin.catalog.productForm.synonymPlaceholder')"
                @keydown.enter.prevent="addSynonym(field.value, field.setValue)"
              />
              <OButton
                variant="secondary"
                icon-left="plus"
                @click="addSynonym(field.value, field.setValue)"
              >
                {{ t('admin.catalog.productForm.addSynonym') }}
              </OButton>
            </div>
            <ul
              v-if="Array.isArray(field.value) && field.value.length"
              class="flex flex-wrap gap-2"
            >
              <li
                v-for="synonym in (field.value as string[])"
                :key="synonym"
              >
                <OChip
                  removable
                  :remove-label="t('admin.catalog.productForm.removeSynonym', { name: synonym })"
                  @remove="removeSynonym(field.value, synonym, field.setValue)"
                >
                  {{ synonym }}
                </OChip>
              </li>
            </ul>
          </div>
        </OFormField>

        <OFormSwitch
          name="isDemo"
          :label="t('admin.catalog.productForm.isDemo')"
          :description="t('admin.catalog.productForm.isDemoHint')"
        />
      </OForm>
      <template #footer>
        <OButton
          variant="secondary"
          @click="productSheetOpen = false"
        >
          {{ t('admin.common.cancel') }}
        </OButton>
        <OButton
          type="submit"
          :form="PRODUCT_FORM_ID"
          icon-left="check"
        >
          {{ editingProduct ? t('admin.catalog.productForm.submitEdit') : t('admin.catalog.productForm.submitCreate') }}
        </OButton>
      </template>
    </OSheet>

    <!-- ============================================================ merge dialog -->
    <ODialog
      v-model:open="mergeOpen"
      size="lg"
      :title="t('admin.catalog.merge.title')"
      :description="mergeSource ? t('admin.catalog.merge.description', { name: mergeSource.name.ru }) : undefined"
    >
      <div
        v-if="mergeSource"
        class="flex flex-col gap-4"
      >
        <OSelect
          v-model="mergeTargetId"
          :label="t('admin.catalog.merge.target')"
          :hint="t('admin.catalog.merge.targetHint')"
          :placeholder="t('admin.catalog.merge.targetPlaceholder')"
          :options="mergeTargetOptions"
        />

        <template v-if="mergeTarget">
          <section
            class="flex flex-col gap-2 rounded-component bg-canvas p-4"
            aria-labelledby="merge-preview-heading"
          >
            <h3
              id="merge-preview-heading"
              class="text-sm font-semibold text-ink"
            >
              {{ t('admin.catalog.merge.previewTitle') }}
            </h3>
            <ul class="flex flex-col gap-2 text-sm text-ink">
              <li class="flex items-start gap-2">
                <OIcon
                  name="package"
                  :size="16"
                  class="mt-0.5 text-action"
                />
                <span>{{ t('admin.catalog.merge.moves', { count: mergeSource.offersCount, source: mergeSource.name.ru, target: mergeTarget.name.ru }) }}</span>
              </li>
              <li class="flex items-start gap-2">
                <OIcon
                  name="eye"
                  :size="16"
                  class="mt-0.5 text-action"
                />
                <span>{{ t('admin.catalog.merge.hides', { source: mergeSource.name.ru }) }}</span>
              </li>
            </ul>
          </section>

          <OAlert
            v-if="differentCategory || mergeDifferences.length"
            tone="warn"
            :title="t('admin.catalog.merge.differenceTitle')"
          >
            <p>{{ t('admin.catalog.merge.differenceText') }}</p>
            <ul class="mt-2 flex list-disc flex-col gap-0.5 pl-4">
              <li v-if="differentCategory">
                {{ t('admin.catalog.merge.differentCategory') }}
              </li>
              <li
                v-for="row in mergeDifferences"
                :key="row.key"
              >
                {{ t('admin.matching.differenceLine', { name: row.name, offer: row.offer ?? t('admin.matching.notStated'), candidate: row.candidate ?? t('admin.matching.notSet') }) }}
              </li>
            </ul>
          </OAlert>

          <section
            class="flex flex-col gap-2"
            aria-labelledby="merge-notes-heading"
          >
            <h3
              id="merge-notes-heading"
              class="text-sm font-semibold text-ink"
            >
              {{ t('admin.catalog.merge.notesTitle') }}
            </h3>
            <ul class="flex flex-col gap-2 text-sm text-ink">
              <li class="flex items-start gap-2">
                <OIcon
                  name="link"
                  :size="16"
                  class="mt-0.5 text-action"
                />
                <span>{{ t('admin.catalog.merge.noteProvenance') }}</span>
              </li>
              <li class="flex items-start gap-2">
                <OIcon
                  name="clock"
                  :size="16"
                  class="mt-0.5 text-action"
                />
                <span>{{ t('admin.catalog.merge.noteHistory') }}</span>
              </li>
              <li class="flex items-start gap-2">
                <OIcon
                  name="lock"
                  :size="16"
                  class="mt-0.5 text-action"
                />
                <span>{{ t('admin.catalog.merge.notePrivate') }}</span>
              </li>
            </ul>
          </section>

          <OCheckbox
            v-model="mergeConfirmed"
            :label="t('admin.catalog.merge.confirm')"
            :description="t('admin.catalog.merge.confirmHint')"
          />
        </template>
      </div>
      <template #footer>
        <OButton
          variant="secondary"
          @click="mergeOpen = false"
        >
          {{ t('admin.common.cancel') }}
        </OButton>
        <OButton
          variant="danger"
          icon-left="repeat"
          :disabled="!mergeTarget || mergeConfirmed !== true"
          @click="confirmMerge"
        >
          {{ t('admin.catalog.merge.submit') }}
        </OButton>
      </template>
    </ODialog>

    <!-- ============================================================ category sheet -->
    <OSheet
      v-model:open="categorySheetOpen"
      :title="editingCategory ? t('admin.catalog.categoryForm.editTitle') : t('admin.catalog.categoryForm.createTitle')"
      :description="t('admin.catalog.categoryForm.description')"
    >
      <OForm
        :id="CATEGORY_FORM_ID"
        :form="categoryForm"
        class="pb-4"
      >
        <OFormInput
          name="nameRu"
          :label="t('admin.catalog.categoryForm.nameRu')"
          required
        />
        <OFormInput
          name="nameKk"
          :label="t('admin.catalog.categoryForm.nameKk')"
          :hint="t('admin.catalog.categoryForm.nameKkHint')"
        />
        <OFormSelect
          v-if="canChooseParent"
          name="parentId"
          :label="t('admin.catalog.categoryForm.parent')"
          :options="parentOptions"
        />
        <OFormInput
          name="slug"
          :label="t('admin.catalog.categoryForm.slug')"
          :hint="t('admin.catalog.categoryForm.slugHint')"
          required
        />
      </OForm>
      <template #footer>
        <OButton
          variant="secondary"
          @click="categorySheetOpen = false"
        >
          {{ t('admin.common.cancel') }}
        </OButton>
        <OButton
          type="submit"
          :form="CATEGORY_FORM_ID"
          icon-left="check"
        >
          {{ t('admin.common.save') }}
        </OButton>
      </template>
    </OSheet>

    <!-- ============================================================ attribute sheet -->
    <OSheet
      v-model:open="attributeSheetOpen"
      :title="editingAttributeKey ? t('admin.catalog.attributeForm.editTitle') : t('admin.catalog.attributeForm.createTitle')"
      :description="selectedCategory ? t('admin.catalog.attributeForm.description', { name: selectedCategory.name.ru }) : undefined"
    >
      <OForm
        :id="ATTRIBUTE_FORM_ID"
        :form="attributeForm"
        class="pb-4"
      >
        <OFormInput
          name="key"
          :label="t('admin.catalog.attributeForm.key')"
          :hint="t('admin.catalog.attributeForm.keyHint')"
          :readonly="Boolean(editingAttributeKey)"
          required
        />
        <OFormInput
          name="nameRu"
          :label="t('admin.catalog.attributeForm.nameRu')"
          required
        />
        <OFormInput
          name="nameKk"
          :label="t('admin.catalog.attributeForm.nameKk')"
        />
        <OFormSelect
          name="type"
          :label="t('admin.catalog.attributeForm.type')"
          :placeholder="t('admin.catalog.attributeForm.typePlaceholder')"
          :options="attributeTypeOptions"
          required
        />
        <OFormInput
          v-if="attributeType === 'NUMBER'"
          name="unit"
          :label="t('admin.catalog.attributeForm.unit')"
          :hint="t('admin.catalog.attributeForm.unitHint')"
        />
        <OFormTextarea
          v-if="attributeType === 'ENUM'"
          name="optionsText"
          :label="t('admin.catalog.attributeForm.options')"
          :hint="t('admin.catalog.attributeForm.optionsHint')"
          :rows="4"
          required
        />
        <OFormSwitch
          name="filterable"
          :label="t('admin.catalog.attributeForm.filterable')"
          :description="t('admin.catalog.attributeForm.filterableHint')"
        />
        <OFormSwitch
          name="matchRelevant"
          :label="t('admin.catalog.attributeForm.matchRelevant')"
          :description="t('admin.catalog.attributeForm.matchRelevantHint')"
        />
      </OForm>
      <template #footer>
        <OButton
          variant="secondary"
          @click="attributeSheetOpen = false"
        >
          {{ t('admin.common.cancel') }}
        </OButton>
        <OButton
          type="submit"
          :form="ATTRIBUTE_FORM_ID"
          icon-left="check"
        >
          {{ t('admin.common.save') }}
        </OButton>
      </template>
    </OSheet>

    <!-- ============================================================ required documents sheet -->
    <OSheet
      v-model:open="requiredOpen"
      :title="t('admin.catalog.required.sheetTitle')"
      :description="selectedCategory ? t('admin.catalog.required.sheetDescription', { name: selectedCategory.name.ru }) : undefined"
    >
      <ul class="flex flex-col gap-4 pb-4">
        <li
          v-for="type in documentTypes"
          :key="type.code"
          class="flex flex-col gap-3 rounded-component border border-line p-3"
        >
          <OCheckbox
            v-model="requiredDraft[type.code]!.on"
            :label="type.name"
            :description="type.description ?? undefined"
          />
          <template v-if="requiredDraft[type.code]?.on">
            <OSwitch
              v-model="requiredDraft[type.code]!.mandatory"
              :label="t('admin.catalog.required.mandatorySwitch')"
              :description="t('admin.catalog.required.mandatorySwitchHint')"
            />
            <OInput
              v-model="requiredDraft[type.code]!.note"
              :label="t('admin.catalog.required.note')"
              :placeholder="t('admin.catalog.required.notePlaceholder')"
            />
          </template>
        </li>
      </ul>
      <template #footer>
        <OButton
          variant="secondary"
          @click="requiredOpen = false"
        >
          {{ t('admin.common.cancel') }}
        </OButton>
        <OButton
          icon-left="check"
          @click="saveRequired"
        >
          {{ t('admin.common.save') }}
        </OButton>
      </template>
    </OSheet>

    <!-- ============================================================ reference dialog -->
    <ODialog
      v-model:open="refOpen"
      :title="refKind === 'zone' ? (refEditId ? t('admin.catalog.refForm.zoneEdit') : t('admin.catalog.refForm.zoneCreate')) : (refEditId ? t('admin.catalog.refForm.docTypeEdit') : t('admin.catalog.refForm.docTypeCreate'))"
    >
      <OForm
        :id="REF_FORM_ID"
        :form="refForm"
      >
        <OFormInput
          v-if="refKind === 'docType'"
          name="code"
          :label="t('admin.catalog.refForm.code')"
          :hint="t('admin.catalog.refForm.codeHint')"
          :readonly="Boolean(refEditId)"
          required
        />
        <OFormInput
          name="name"
          :label="t('admin.catalog.refForm.name')"
          required
        />
        <OFormTextarea
          name="description"
          :label="t('admin.catalog.refForm.description')"
          :hint="t('admin.catalog.refForm.descriptionHint')"
          :rows="3"
          :maxlength="300"
          counter
        />
      </OForm>
      <template #footer>
        <OButton
          variant="secondary"
          @click="refOpen = false"
        >
          {{ t('admin.common.cancel') }}
        </OButton>
        <OButton
          type="submit"
          :form="REF_FORM_ID"
          icon-left="check"
        >
          {{ t('admin.common.save') }}
        </OButton>
      </template>
    </ODialog>
  </div>
</template>
