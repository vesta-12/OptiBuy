<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import { DEMO_CART_ID, useDemoCart, type DemoCartItem } from '~/mocks/cart'
import { demoSuppliers, productById } from '~/mocks/catalog'
import { DEMO_TODAY } from '~/mocks/procurement'
import { useDemoSession } from '~/mocks/session'
import { useDemoViewState } from '~/mocks/state'
import { formatConstraintDate, pluralForm, type ConstraintView } from '~/utils/catalog-view'
import { formatDateTime, unitLabel, type QuantityUnit } from '~/utils/format'

/**
 * Потребность (C-01, C-02, C-03, C-06, C-08; F-PRC-01…07). One task: say WHAT is needed (in litres,
 * kilos, pieces — not in packs) and under which conditions; then calculate the variants.
 * Analogs and surplus from packaging are OFF unless the user turns them on. The branch address and
 * the delivery date are never assumed: without them the calculation is not started.
 * MOCKUP: state is the in-memory demo draft from `~/mocks/cart`; edits are saved "on change".
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
useHead({ title: () => t('cart.title') })

const route = useRoute()
const router = useRouter()
const { toast } = useToast()
const session = useDemoSession()
const viewState = useDemoViewState()
const cartApi = useDemoCart()
const { cart } = cartApi

const notFound = computed(() => String(route.params.cartId) !== DEMO_CART_ID)
const canEdit = computed(() => session.can('PURCHASES_EDIT'))
const branch = computed(() => session.currentBranch.value)

const stale = computed(() => cart.value.status === 'recalculation_required')
const calculated = computed(() => cart.value.status === 'calculated')
const items = computed(() => cart.value.items)
const openItems = computed(() => items.value.filter(item => item.productId === null))

/* ---------------------------------------------------------------- quantities (an empty field is never 0) */

const quantityDraft = reactive<Record<string, number | null>>({})

const quantityOf = (item: DemoCartItem): number | null =>
  item.id in quantityDraft ? quantityDraft[item.id]! : item.quantity

const quantityError = (item: DemoCartItem): string | undefined => {
  const value = quantityOf(item)
  return value === null || value <= 0 ? t('cart.item.quantityError') : undefined
}

const setQuantity = (item: DemoCartItem, value: number | null) => {
  quantityDraft[item.id] = value
  if (value !== null && value > 0) {
    cartApi.updateItem(item.id, { quantity: value })
  }
}

const quantityStep = (unit: QuantityUnit): number => (unit === 'pcs' ? 10 : 1)

const setBrand = (item: DemoCartItem, value: string | number | null) => {
  const text = value === null ? '' : String(value)
  cartApi.updateItem(item.id, { requiredBrand: text === '' ? null : text })
}
const setNote = (item: DemoCartItem, value: string | number | null) => {
  const text = value === null ? '' : String(value)
  cartApi.updateItem(item.id, { note: text === '' ? null : text })
}

const categoryOf = (item: DemoCartItem): string | undefined =>
  item.productId ? productById(item.productId)?.category : undefined

/* ---------------------------------------------------------------- constraints (C-06) */

const constraints = computed(() => cart.value.constraints)

const addDays = (iso: string, days: number): string => {
  const date = new Date(`${iso}T12:00:00Z`)
  date.setUTCDate(date.getUTCDate() + days)
  return date.toISOString().slice(0, 10)
}
const dateShortcuts = [addDays(DEMO_TODAY, 1), addDays(DEMO_TODAY, 2)]

const setDeliveryDate = (value: string | number | null) => {
  const text = value === null ? '' : String(value)
  cartApi.setConstraints({ deliveryDate: text === '' ? null : text })
}

const supplierModeOptions = computed(() => [
  { value: 'any', label: t('cart.constraints.suppliers.any'), description: t('cart.constraints.suppliers.anyHint') },
  {
    value: 'mine',
    label: t('cart.constraints.suppliers.mine'),
    description: t('cart.constraints.suppliers.mineHint', { names: demoSuppliers.filter(supplier => supplier.mine).map(supplier => supplier.name).join(', ') }),
  },
  { value: 'selected', label: t('cart.constraints.suppliers.selected'), description: t('cart.constraints.suppliers.selectedHint') },
])

const setSupplierMode = (value: string | null) => {
  if (value === 'any' || value === 'mine' || value === 'selected') {
    cartApi.setConstraints({ supplierMode: value })
  }
}

const toggleSupplier = (id: string, checked: boolean) => {
  const current = constraints.value.selectedSupplierIds
  cartApi.setConstraints({ selectedSupplierIds: checked ? [...new Set([...current, id])] : current.filter(item => item !== id) })
}

const maxSuppliersOptions = computed(() => [
  { value: 'none', label: t('cart.constraints.max.none') },
  { value: '1', label: t('cart.constraints.max.one') },
  { value: '2', label: t('cart.constraints.max.two') },
  { value: '3', label: t('cart.constraints.max.three') },
])
const setMaxSuppliers = (value: string | null) => {
  cartApi.setConstraints({ maxSuppliers: value === null || value === 'none' ? null : Number(value) })
}

/** Read-only roles see the same conditions as a list. */
const constraintViews = computed<ConstraintView[]>(() => {
  const { deliveryDate, supplierMode, selectedSupplierIds, maxSuppliers } = constraints.value
  const names = supplierMode === 'selected'
    ? selectedSupplierIds.map(id => demoSuppliers.find(supplier => supplier.id === id)?.name).filter((name): name is string => Boolean(name))
    : supplierMode === 'mine'
      ? demoSuppliers.filter(supplier => supplier.mine).map(supplier => supplier.name)
      : []
  return [
    { key: 'deliveryAddress', value: branch.value?.address ?? null },
    { key: 'deliveryDate', value: deliveryDate },
    { key: 'allowedSuppliers', value: supplierMode === 'any' ? t('cart.constraints.suppliers.any') : names },
    { key: 'maxSuppliers', value: maxSuppliers },
  ]
})

/* ---------------------------------------------------------------- what is missing before the calculation (C-01) */

type Missing = { code: string, text: string, action?: { label: string, to?: string, run?: () => void } }

const focusDate = () => {
  const field = document.getElementById('cart-delivery-date')
  field?.scrollIntoView({ block: 'center' })
  field?.focus()
}

const missing = computed<Missing[]>(() => {
  const list: Missing[] = []
  if (items.value.length === 0) {
    list.push({ code: 'ITEMS', text: t('cart.missing.items'), action: { label: t('cart.items.add'), to: '/catalog' } })
  }
  if (!branch.value) {
    list.push({ code: 'BRANCH', text: t('cart.missing.branch'), action: { label: t('cart.branch.change'), to: '/org/branches' } })
  }
  else if (!branch.value.zone) {
    list.push({ code: 'DELIVERY_ZONE', text: t('cart.missing.zone', { name: branch.value.name }), action: { label: t('cart.missing.zoneAction'), to: '/org/branches' } })
  }
  if (!constraints.value.deliveryDate) {
    list.push({ code: 'DELIVERY_DATE', text: t('cart.missing.date'), action: { label: t('cart.missing.dateAction'), run: focusDate } })
  }
  if (constraints.value.supplierMode === 'selected' && constraints.value.selectedSupplierIds.length === 0) {
    list.push({ code: 'SUPPLIERS', text: t('cart.missing.suppliers') })
  }
  items.value.filter(item => quantityError(item)).forEach(item =>
    list.push({ code: `QUANTITY-${item.id}`, text: t('cart.missing.quantity', { name: item.name }) }))
  return list
})

const showMissing = computed(() => canEdit.value && items.value.length > 0 && missing.value.length > 0)

/* ---------------------------------------------------------------- calculation */

const calculate = () => {
  if (missing.value.length > 0) {
    toast({ title: t('cart.calculate.blockedTitle'), description: t('cart.calculate.blockedText'), tone: 'warn' })
    nextTick(() => {
      const alert = document.getElementById('cart-missing')
      alert?.scrollIntoView({ block: 'center' })
      alert?.focus()
    })
    return
  }
  cartApi.markCalculated()
  router.push(`/carts/${cart.value.id}/compare`)
}

const calculateLabel = computed(() => (stale.value ? t('cart.calculate.recalculate') : t('cart.calculate.button')))
const canCalculate = computed(() => canEdit.value && items.value.length > 0)

/* ---------------------------------------------------------------- rename */

const renameOpen = ref(false)
const renameValue = ref('')
const openRename = () => {
  renameValue.value = cart.value.title
  renameOpen.value = true
}
const saveRename = () => {
  const title = renameValue.value.trim()
  if (title === '') {
    return
  }
  cart.value.title = title
  cart.value.updatedAt = new Date().toISOString()
  renameOpen.value = false
  toast({ title: t('cart.rename.saved'), tone: 'success' })
}

/* ---------------------------------------------------------------- remove (confirmed) */

const removeTarget = ref<DemoCartItem | null>(null)
const removeOpen = computed({
  get: () => removeTarget.value !== null,
  set: (open) => {
    if (!open) {
      removeTarget.value = null
    }
  },
})
const confirmRemove = () => {
  const target = removeTarget.value
  if (!target) {
    return
  }
  cartApi.removeItem(target.id)
  Reflect.deleteProperty(quantityDraft, target.id)
  removeTarget.value = null
  toast({ title: t('cart.removeDialog.done', { name: target.name }), tone: 'info' })
}

/* ---------------------------------------------------------------- custom position (C-03) */

const customOpen = ref(false)
const unitOptions = (['l', 'kg', 'pcs', 'g', 'ml'] as const).map(unit => ({ value: unit, label: unitLabel(unit) }))

const customSchema = z.object({
  name: z.string().trim().min(1, t('cart.custom.errors.name')).max(120, t('cart.custom.errors.nameLong')),
  quantity: z.number().nullable().refine(value => value !== null && value > 0, t('cart.custom.errors.quantity')),
  unit: z.string().min(1),
  note: z.string().max(300, t('cart.custom.errors.note')),
})

const customForm = useForm({
  defaultValues: { name: '', quantity: null as number | null, unit: 'pcs', note: '' },
  validators: { onBlur: customSchema, onSubmit: customSchema },
  // Pressing «Добавить» on an incomplete form is how the user sees every remaining error.
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    cartApi.addCustom(value.name.trim(), value.quantity ?? 0, value.unit as QuantityUnit, value.note.trim() === '' ? null : value.note.trim())
    customOpen.value = false
    toast({ title: t('cart.custom.added'), description: t('cart.custom.addedHint'), tone: 'info' })
  },
})
const customUnit = useSelector(customForm.store, state => state.values.unit as QuantityUnit)

watch(customOpen, (open) => {
  if (!open) {
    customForm.reset()
  }
})

/* ---------------------------------------------------------------- misc */

const countText = (count: number): string => t(`cart.items.count.${pluralForm(count)}`, { count })

const retry = () => router.replace({ query: { ...route.query, state: undefined } })

const steps = computed(() => [
  { id: 'need', label: t('cart.steps.need') },
  { id: 'compare', label: t('cart.steps.compare') },
  { id: 'requests', label: t('cart.steps.requests') },
  { id: 'marks', label: t('cart.steps.marks') },
])
</script>

<template>
  <div>
    <OPageHeader
      :title="notFound ? t('cart.notFound.title') : cart.title"
      :eyebrow="t('cart.eyebrow')"
      :description="notFound ? undefined : t('cart.description')"
      :back="{ to: '/purchases', label: t('cart.back') }"
    >
      <template
        v-if="!notFound && canEdit"
        #actions
      >
        <div class="flex flex-wrap items-center gap-2 max-md:hidden">
          <OButton
            variant="ghost"
            @click="openRename"
          >
            {{ t('cart.rename.button') }}
          </OButton>
          <OButton
            v-if="canCalculate"
            icon-right="arrow"
            @click="calculate"
          >
            {{ calculateLabel }}
          </OButton>
        </div>
      </template>

      <div
        v-if="!notFound"
        class="flex flex-col gap-4"
      >
        <div class="flex flex-wrap items-center gap-x-4 gap-y-2 text-sm">
          <ODataStatus
            kind="purchase"
            :value="cart.status"
          />
          <p
            v-if="branch"
            class="inline-flex min-w-0 flex-wrap items-center gap-x-1.5 text-muted"
          >
            <OIcon
              name="pin"
              :size="16"
              class="shrink-0 text-action"
            />
            <span class="wrap-break-word">{{ t('cart.branch.deliver', { address: branch.address }) }}</span>
            <NuxtLink
              to="/org/branches"
              class="font-medium text-action hover:underline"
            >
              {{ t('cart.branch.change') }}
            </NuxtLink>
          </p>
          <p class="inline-flex items-center gap-1.5 text-muted">
            <OIcon
              name="clock"
              :size="16"
              class="shrink-0"
            />
            {{ t('cart.savedAt', { time: formatDateTime(cart.updatedAt) }) }}
          </p>
        </div>
        <OStepper
          :steps="steps"
          current="need"
        />
      </div>
    </OPageHeader>

    <!-- not found: only the demo draft exists -->
    <OEmptyState
      v-if="notFound"
      kind="nothing-found"
      :title="t('cart.notFound.title')"
      :description="t('cart.notFound.text')"
    >
      <template #actions>
        <OButton to="/purchases">
          {{ t('cart.notFound.action') }}
        </OButton>
      </template>
    </OEmptyState>

    <!-- loading -->
    <div
      v-else-if="viewState === 'loading'"
      class="flex flex-col gap-4"
      aria-busy="true"
    >
      <p
        class="sr-only"
        role="status"
      >
        {{ t('common.loading') }}
      </p>
      <OSkeleton
        shape="block"
        height="9rem"
      />
      <OSkeleton
        shape="block"
        height="9rem"
      />
      <OSkeleton
        shape="block"
        height="12rem"
      />
    </div>

    <!-- error -->
    <OAlert
      v-else-if="viewState === 'error'"
      tone="error"
      :title="t('cart.error.title')"
    >
      {{ t('cart.error.text') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="retry"
        >
          {{ t('cart.error.retry') }}
        </OButton>
      </template>
    </OAlert>

    <!-- empty -->
    <OEmptyState
      v-else-if="items.length === 0 || viewState === 'empty'"
      kind="no-data"
      icon="basket"
      :title="t('cart.empty.title')"
      :description="canEdit ? t('cart.empty.text') : t('cart.empty.textReadOnly')"
    >
      <template
        v-if="canEdit"
        #actions
      >
        <OButton
          to="/catalog"
          icon-left="search"
        >
          {{ t('cart.empty.catalog') }}
        </OButton>
        <OButton
          variant="secondary"
          icon-left="plus"
          @click="customOpen = true"
        >
          {{ t('cart.items.addCustom') }}
        </OButton>
      </template>
    </OEmptyState>

    <!-- ready -->
    <div
      v-else
      class="flex flex-col gap-6"
    >
      <OAlert
        v-if="!canEdit"
        tone="info"
      >
        {{ t('cart.readOnly') }}
      </OAlert>

      <OAlert
        v-if="stale"
        id="cart-stale"
        tone="warn"
        icon="refresh"
        :title="t('cart.stale.title')"
      >
        {{ t('cart.stale.text') }}
        <template
          v-if="canCalculate"
          #actions
        >
          <OButton
            size="sm"
            icon-left="refresh"
            @click="calculate"
          >
            {{ t('cart.calculate.recalculate') }}
          </OButton>
        </template>
      </OAlert>
      <OAlert
        v-else-if="calculated"
        tone="success"
        :title="t('cart.calculated.title')"
      >
        {{ t('cart.calculated.text') }}
        <template #actions>
          <OButton
            size="sm"
            variant="secondary"
            :to="`/carts/${cart.id}/compare`"
          >
            {{ t('cart.calculated.open') }}
          </OButton>
        </template>
      </OAlert>

      <OAlert
        v-if="showMissing"
        id="cart-missing"
        tabindex="-1"
        tone="warn"
        :title="t('cart.missing.title')"
      >
        <p>{{ t('cart.missing.intro') }}</p>
        <ul class="mt-2 flex flex-col gap-2">
          <li
            v-for="entry in missing"
            :key="entry.code"
            class="flex flex-wrap items-center gap-x-3 gap-y-1"
          >
            <span class="min-w-0 wrap-break-word">{{ entry.text }}</span>
            <OButton
              v-if="entry.action?.to"
              size="sm"
              variant="ghost"
              :to="entry.action.to"
            >
              {{ entry.action.label }}
            </OButton>
            <OButton
              v-else-if="entry.action?.run"
              size="sm"
              variant="ghost"
              @click="entry.action.run"
            >
              {{ entry.action.label }}
            </OButton>
          </li>
        </ul>
      </OAlert>

      <div class="grid grid-cols-[minmax(0,1fr)] gap-6 @3xl:grid-cols-[minmax(0,1fr)_minmax(0,22rem)] @3xl:items-start">
        <!-- positions -->
        <section
          class="flex min-w-0 flex-col gap-4"
          aria-labelledby="cart-items-title"
        >
          <div class="flex flex-wrap items-end justify-between gap-x-4 gap-y-3">
            <div class="min-w-0">
              <h2
                id="cart-items-title"
                class="font-display text-lg font-semibold text-ink"
              >
                {{ t('cart.items.title') }}
                <span class="ml-1 text-sm font-normal text-muted">{{ countText(items.length) }}</span>
              </h2>
              <p class="mt-1 text-sm text-muted">
                {{ t('cart.items.hint') }}
              </p>
            </div>
            <div
              v-if="canEdit"
              class="flex flex-wrap items-center gap-2"
            >
              <OButton
                variant="secondary"
                size="sm"
                to="/catalog"
                icon-left="plus"
              >
                {{ t('cart.items.add') }}
              </OButton>
              <OButton
                variant="ghost"
                size="sm"
                @click="customOpen = true"
              >
                {{ t('cart.items.addCustom') }}
              </OButton>
            </div>
          </div>

          <ul class="flex flex-col gap-4">
            <li
              v-for="item in items"
              :key="item.id"
            >
              <OCard
                as="article"
                :aria-labelledby="`item-${item.id}`"
              >
                <template #header>
                  <div class="min-w-0">
                    <h3
                      :id="`item-${item.id}`"
                      class="font-display text-base font-semibold wrap-break-word text-ink"
                    >
                      {{ item.name }}
                    </h3>
                    <p class="mt-1.5 flex flex-wrap items-center gap-1.5">
                      <OBadge
                        v-if="item.productId === null"
                        tone="warn"
                        icon="alert"
                      >
                        {{ t('cart.item.custom') }}
                      </OBadge>
                      <OBadge v-else-if="categoryOf(item)">
                        {{ categoryOf(item) }}
                      </OBadge>
                    </p>
                  </div>
                  <div class="flex items-center gap-1">
                    <OButton
                      v-if="item.productId"
                      variant="ghost"
                      size="sm"
                      :to="`/catalog/${item.productId}`"
                    >
                      {{ t('cart.item.offers') }}
                    </OButton>
                    <OButton
                      v-if="canEdit"
                      icon="trash"
                      variant="ghost"
                      size="sm"
                      :label="t('cart.item.removeLabel', { name: item.name })"
                      @click="removeTarget = item"
                    />
                  </div>
                </template>

                <p
                  v-if="item.productId === null"
                  class="text-xs leading-relaxed text-warn"
                >
                  {{ t('cart.item.customHint') }}
                </p>

                <div class="grid grid-cols-[minmax(0,1fr)] gap-4 @3xl:grid-cols-2">
                  <OQuantityInput
                    :model-value="quantityOf(item)"
                    :unit="item.unit"
                    :step="quantityStep(item.unit)"
                    :max-fraction-digits="item.unit === 'pcs' ? 0 : 2"
                    :label="t('cart.item.quantity')"
                    :hint="t('cart.item.quantityHint', { unit: unitLabel(item.unit) })"
                    :error="quantityError(item)"
                    :readonly="!canEdit"
                    @update:model-value="setQuantity(item, $event)"
                  />
                  <OInput
                    :model-value="item.requiredBrand ?? ''"
                    :label="t('cart.item.brand')"
                    :placeholder="t('cart.item.brandPlaceholder')"
                    :hint="t('cart.item.brandHint')"
                    :readonly="!canEdit"
                    @update:model-value="setBrand(item, $event)"
                  />
                </div>

                <div class="flex flex-col gap-3 rounded-field bg-canvas p-3">
                  <OSwitch
                    :model-value="item.allowAnalogs"
                    :label="t('cart.item.analogs')"
                    :description="t('cart.item.analogsHint')"
                    :disabled="!canEdit"
                    @update:model-value="cartApi.updateItem(item.id, { allowAnalogs: $event })"
                  />
                  <OSwitch
                    :model-value="item.allowOverbuy"
                    :label="t('cart.item.overbuy')"
                    :description="t('cart.item.overbuyHint')"
                    :disabled="!canEdit"
                    @update:model-value="cartApi.updateItem(item.id, { allowOverbuy: $event })"
                  />
                </div>

                <OInput
                  :model-value="item.note ?? ''"
                  :label="t('cart.item.note')"
                  :placeholder="t('cart.item.notePlaceholder')"
                  :readonly="!canEdit"
                  @update:model-value="setNote(item, $event)"
                />
              </OCard>
            </li>
          </ul>
        </section>

        <!-- conditions + summary -->
        <aside
          class="flex min-w-0 flex-col gap-4"
          :aria-label="t('cart.aside')"
        >
          <OCard
            as="section"
            aria-labelledby="cart-constraints-title"
          >
            <template #header>
              <div class="min-w-0">
                <h2
                  id="cart-constraints-title"
                  class="font-display text-lg font-semibold text-ink"
                >
                  {{ t('cart.constraints.title') }}
                </h2>
                <p class="mt-1 text-sm text-muted">
                  {{ canEdit ? t('cart.constraints.description') : t('cart.constraints.descriptionReadOnly') }}
                </p>
              </div>
            </template>

            <OConstraintList
              v-if="!canEdit"
              :constraints="constraintViews"
            />

            <div
              v-else
              class="flex flex-col gap-5"
            >
              <div class="flex flex-col gap-2">
                <OInput
                  id="cart-delivery-date"
                  type="date"
                  :model-value="constraints.deliveryDate ?? ''"
                  :min="DEMO_TODAY"
                  :label="t('cart.constraints.date.label')"
                  :hint="t('cart.constraints.date.hint')"
                  required
                  @update:model-value="setDeliveryDate"
                />
                <div
                  class="flex flex-wrap gap-2"
                  role="group"
                  :aria-label="t('cart.constraints.date.shortcuts')"
                >
                  <OChip
                    v-for="date in dateShortcuts"
                    :key="date"
                    :pressed="constraints.deliveryDate === date"
                    @update:pressed="setDeliveryDate(date)"
                  >
                    {{ formatConstraintDate(date) }}
                  </OChip>
                </div>
              </div>

              <div class="flex flex-col gap-3">
                <ORadioGroup
                  :model-value="constraints.supplierMode"
                  :options="supplierModeOptions"
                  :label="t('cart.constraints.suppliers.label')"
                  @update:model-value="setSupplierMode"
                />
                <fieldset
                  v-if="constraints.supplierMode === 'selected'"
                  class="flex min-w-0 flex-col gap-3 rounded-field bg-canvas p-3"
                >
                  <legend class="px-1 text-xs font-semibold text-muted">
                    {{ t('cart.constraints.suppliers.pick') }}
                  </legend>
                  <OCheckbox
                    v-for="supplier in demoSuppliers"
                    :key="supplier.id"
                    :model-value="constraints.selectedSupplierIds.includes(supplier.id)"
                    :label="supplier.name"
                    :description="supplier.mine ? t('cart.constraints.suppliers.mineTag') : supplier.description"
                    @update:model-value="toggleSupplier(supplier.id, $event === true)"
                  />
                </fieldset>
              </div>

              <OSelect
                :model-value="constraints.maxSuppliers === null ? 'none' : String(constraints.maxSuppliers)"
                :options="maxSuppliersOptions"
                :label="t('cart.constraints.max.label')"
                :hint="t('cart.constraints.max.hint')"
                @update:model-value="setMaxSuppliers"
              />

              <p class="text-xs text-muted">
                {{ t('cart.constraints.autosave') }}
              </p>
            </div>
          </OCard>

          <OCard
            as="section"
            variant="mint"
            aria-labelledby="cart-summary-title"
          >
            <h2
              id="cart-summary-title"
              class="font-display text-base font-semibold text-ink"
            >
              {{ t('cart.summary.title') }}
            </h2>
            <ODescriptionList
              layout="stacked"
              :items="[
                { term: t('cart.summary.positions'), value: String(items.length) },
                { term: t('cart.summary.open'), value: String(openItems.length), hint: openItems.length > 0 ? t('cart.summary.openHint') : undefined },
              ]"
            />
            <p class="text-xs leading-relaxed text-muted">
              {{ t('cart.summary.note') }}
            </p>
            <OPrivacyNote variant="purchase" />
          </OCard>
        </aside>
      </div>
    </div>

    <OMobileAction v-if="!notFound && canCalculate && viewState === 'ready'">
      <OButton
        block
        icon-right="arrow"
        @click="calculate"
      >
        {{ calculateLabel }}
      </OButton>
    </OMobileAction>

    <!-- rename -->
    <ODialog
      v-model:open="renameOpen"
      :title="t('cart.rename.title')"
      size="sm"
    >
      <form
        class="flex flex-col gap-4 pb-1"
        @submit.prevent="saveRename"
      >
        <OInput
          v-model="renameValue"
          :label="t('cart.rename.label')"
          :placeholder="t('cart.rename.placeholder')"
          maxlength="80"
          required
        />
        <div class="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
          <OButton
            variant="ghost"
            @click="renameOpen = false"
          >
            {{ t('cart.cancel') }}
          </OButton>
          <OButton
            type="submit"
            :disabled="renameValue.trim() === ''"
          >
            {{ t('cart.rename.save') }}
          </OButton>
        </div>
      </form>
    </ODialog>

    <!-- remove (destructive → confirmed) -->
    <ODialog
      v-model:open="removeOpen"
      :title="t('cart.removeDialog.title')"
      :description="t('cart.removeDialog.text', { name: removeTarget?.name ?? '' })"
      size="sm"
    >
      <template #footer>
        <OButton
          variant="ghost"
          @click="removeTarget = null"
        >
          {{ t('cart.cancel') }}
        </OButton>
        <OButton
          variant="danger"
          icon-left="trash"
          @click="confirmRemove"
        >
          {{ t('cart.removeDialog.confirm') }}
        </OButton>
      </template>
    </ODialog>

    <!-- custom position (C-03) -->
    <ODialog
      v-model:open="customOpen"
      :title="t('cart.custom.title')"
      :description="t('cart.custom.description')"
    >
      <OForm :form="customForm">
        <OFormInput
          name="name"
          :label="t('cart.custom.name')"
          :placeholder="t('cart.custom.namePlaceholder')"
          required
        />
        <div class="grid grid-cols-[minmax(0,1fr)] gap-4 sm:grid-cols-2">
          <OFormQuantity
            name="quantity"
            :unit="customUnit"
            :label="t('cart.custom.quantity')"
            :step="customUnit === 'pcs' ? 10 : 1"
            required
          />
          <OFormSelect
            name="unit"
            :options="unitOptions"
            :label="t('cart.custom.unit')"
          />
        </div>
        <OFormTextarea
          name="note"
          :label="t('cart.custom.note')"
          :hint="t('cart.custom.noteHint')"
          :rows="3"
        />
        <div class="flex flex-col-reverse gap-2 pb-1 sm:flex-row sm:justify-end">
          <OButton
            variant="ghost"
            @click="customOpen = false"
          >
            {{ t('cart.cancel') }}
          </OButton>
          <OFormSubmit>{{ t('cart.custom.submit') }}</OFormSubmit>
        </div>
      </OForm>
    </ODialog>
  </div>
</template>
