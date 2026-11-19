<script setup lang="ts">
import { useDebounceFn } from '@vueuse/core'
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import type { CartConstraints, CartItem, CartItemPatch, MeasureUnit, ProductPick, SupplierRef } from '~/utils/api-types-procurement'
import { pluralForm } from '~/utils/catalog-view'
import { formatDateTime } from '~/utils/format'
import {
  ALL_MEASURE_UNITS,
  cartStatusMeta,
  canCalculate as cartCanCalculate,
  localMissing,
  measureUnitLabel,
  parseQuantityValue,
  quantityFractionDigits,
  quantityStep,
  toQuantityUnit,
} from '~/utils/procurement-view'

/**
 * Потребность (C-01, C-02, C-03, C-06, C-08; F-PRC-01…07) on the real API. One task: say WHAT is
 * needed (litres, kilos, pieces — not packs) and under which conditions; then calculate the variants.
 * Analogs and extra volume are OFF unless the user turns them on. The branch, its delivery zone and
 * the date are never assumed: without them the calculation is not started («Рассчитать» is disabled
 * and the checklist says why). Every change is saved on the server with the cart version.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
useHead({ title: () => t('cart.title') })

const route = useRoute()
const router = useRouter()
const { toast } = useToast()
const { handle } = useErrorHandling()
const session = useSession()
const branchStore = useBranches()
const api = useProcurementApi()
const carts = useCarts()

const cartId = String(route.params.cartId)
const cartApi = useCart(cartId)
const { cart, state } = cartApi
const calculation = useCalculation(cartId)

const canEdit = computed(() => session.can('PURCHASES_EDIT') && cart.value?.status !== 'CHECKED_OUT')
const checkedOut = computed(() => cart.value?.status === 'CHECKED_OUT')
const stale = computed(() => cart.value?.status === 'RECALCULATION_REQUIRED')
useTour('cart', { ready: () => cart.value !== null && state.value === 'ready' })

const calculated = computed(() => cart.value?.status === 'CALCULATED')
const items = computed(() => cart.value?.items ?? [])
const openItems = computed(() => items.value.filter(item => item.coverage === 'OPEN' || item.kind === 'CUSTOM'))

const today = ref('')
const suppliers = ref<SupplierRef[]>([])

const localDate = (): string => {
  const now = new Date()
  const pad = (value: number) => String(value).padStart(2, '0')
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`
}

const loadAll = async () => {
  today.value = localDate()
  try {
    await Promise.all([
      cartApi.load(),
      branchStore.load(),
      api.listSuppliers().then((page) => {
        suppliers.value = page.items.map(row => row.supplier)
      }).catch(() => {
        // The picker stays empty; the rest of the need works without it.
      }),
    ])
  }
  catch (error) {
    handle(error, { title: t('cart.error.title') })
    return
  }
  // A suggestion on the comparison page sends the user to the control to change (date, suppliers).
  if (route.hash) {
    await nextTick()
    focusField(route.hash.slice(1))
  }
}

onMounted(loadAll)

/** The list in the header and on the home page shows what changed last. */
watch(() => cart.value?.updatedAt, () => {
  carts.load(true).catch(() => undefined)
})

/* ---------------------------------------------------------------- what is missing before the calculation (C-01) */

type Missing = { code: string, text: string, action?: { label: string, to?: string, run?: () => void } }

const focusField = (id: string) => {
  const field = document.getElementById(id)
  field?.scrollIntoView({ block: 'center' })
  field?.focus()
}

const missing = computed<Missing[]>(() => {
  const current = cart.value
  if (!current) {
    return []
  }
  const list: Missing[] = current.missingForCalculation.map((code): Missing => {
    switch (code) {
      case 'ITEMS':
        return { code, text: t('cart.missing.items'), action: { label: t('cart.items.add'), to: '/catalog' } }
      case 'BRANCH':
        return { code, text: t('cart.missing.branch'), action: { label: t('cart.missing.branchAction'), run: () => focusField('cart-branch') } }
      case 'DELIVERY_ZONE':
        return {
          code,
          text: t('cart.missing.zone', { name: current.branch?.name ?? '' }),
          action: { label: t('cart.missing.zoneAction'), to: '/org/branches' },
        }
      default:
        return { code, text: t('cart.missing.date'), action: { label: t('cart.missing.dateAction'), run: () => focusField('cart-delivery-date') } }
    }
  })
  if (localMissing(current).includes('SUPPLIERS')) {
    list.push({ code: 'SUPPLIERS', text: t('cart.missing.suppliers'), action: { label: t('cart.missing.suppliersAction'), run: () => focusField('cart-suppliers') } })
  }
  return list
})

const showMissing = computed(() => canEdit.value && missing.value.length > 0)
const calculateReady = computed(() => cart.value !== null && cartCanCalculate(cart.value))

/* ---------------------------------------------------------------- edits */

const patchItem = (itemId: string, patch: CartItemPatch) => cartApi.patchItem(itemId, patch)
const setConstraints = (constraints: CartConstraints) => cartApi.setConstraints(constraints)
const setBranch = async (branchId: string) => {
  await cartApi.setBranch(branchId)
}

/* ---------------------------------------------------------------- calculation */

const calculate = async () => {
  if (!cart.value || !calculateReady.value) {
    nextTick(() => document.getElementById('cart-missing')?.focus())
    return
  }
  await cartApi.settle()
  const current = cart.value
  if (!current) {
    return
  }
  const result = await calculation.run(current.version)
  if (result) {
    await router.push(`/carts/${cartId}/compare`)
    return
  }
  // A refusal (missing data, a concurrent change): show the need as the server has it now.
  await cartApi.load().catch(() => undefined)
}

const calculateLabel = computed(() => (stale.value ? t('cart.calculate.recalculate') : t('cart.calculate.button')))
const canCalculateButton = computed(() => canEdit.value && items.value.length > 0)

/* ---------------------------------------------------------------- rename */

const renameOpen = ref(false)
const renameValue = ref('')
const openRename = () => {
  renameValue.value = cart.value?.title ?? ''
  renameOpen.value = true
}
const saveRename = async () => {
  const title = renameValue.value.trim()
  if (title === '') {
    return
  }
  const saved = await cartApi.rename(title)
  if (saved) {
    renameOpen.value = false
    toast({ title: t('cart.rename.saved'), tone: 'success' })
  }
}

/* ---------------------------------------------------------------- remove (confirmed) */

const removeTarget = ref<CartItem | null>(null)
const removeOpen = computed({
  get: () => removeTarget.value !== null,
  set: (open) => {
    if (!open) {
      removeTarget.value = null
    }
  },
})
const confirmRemove = async () => {
  const target = removeTarget.value
  if (!target) {
    return
  }
  removeTarget.value = null
  const saved = await cartApi.removeItem(target.id)
  if (saved) {
    toast({ title: t('cart.removeDialog.done', { name: target.name }), tone: 'info' })
  }
}

/* ---------------------------------------------------------------- custom position (C-03) */

const customOpen = ref(false)
const unitOptions = ALL_MEASURE_UNITS.map(unit => ({ value: unit, label: measureUnitLabel(unit) }))

const customSchema = z.object({
  name: z.string().trim().min(1, t('cart.custom.errors.name')).max(120, t('cart.custom.errors.nameLong')),
  quantity: z.number().nullable().refine(value => value !== null && value > 0, t('cart.custom.errors.quantity')),
  unit: z.string().min(1),
  note: z.string().max(300, t('cart.custom.errors.note')),
})

const customForm = useForm({
  defaultValues: { name: '', quantity: null as number | null, unit: 'PCS', note: '' },
  validators: { onBlur: customSchema, onSubmit: customSchema },
  // Pressing «Добавить» on an incomplete form is how the user sees every remaining error.
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    const quantity = parseQuantityValue(value.quantity)
    if (quantity === null) {
      return
    }
    const note = value.note.trim()
    const saved = await cartApi.addItem({
      kind: 'CUSTOM',
      name: value.name.trim(),
      quantity: { value: quantity, unit: value.unit as MeasureUnit },
      ...(note === '' ? {} : { note }),
    })
    if (saved) {
      customOpen.value = false
      toast({ title: t('cart.custom.added'), description: t('cart.custom.addedHint'), tone: 'info' })
    }
  },
})
const customUnit = useSelector(customForm.store, state => state.values.unit as MeasureUnit)

watch(customOpen, (open) => {
  if (!open) {
    customForm.reset()
  }
})

/* ---------------------------------------------------------------- link a custom position to the catalog (G-5) */

const linkTarget = ref<CartItem | null>(null)
const linkOpen = computed({
  get: () => linkTarget.value !== null,
  set: (open) => {
    if (!open) {
      linkTarget.value = null
    }
  },
})
const linkQuery = ref('')
const linkResults = ref<ProductPick[]>([])
const linkSearching = ref(false)
const linkSearched = ref(false)

const runLinkSearch = async () => {
  const q = linkQuery.value.trim()
  if (q === '') {
    linkResults.value = []
    linkSearched.value = false
    return
  }
  linkSearching.value = true
  try {
    linkResults.value = (await api.searchProducts(q)).items
    linkSearched.value = true
  }
  catch (error) {
    handle(error)
  }
  finally {
    linkSearching.value = false
  }
}
const debouncedLinkSearch = useDebounceFn(runLinkSearch, 350)

const openLink = (item: CartItem) => {
  linkTarget.value = item
  linkQuery.value = item.name
  linkResults.value = []
  linkSearched.value = false
  runLinkSearch()
}

const link = async (product: ProductPick) => {
  const target = linkTarget.value
  if (!target) {
    return
  }
  const saved = await cartApi.patchItem(target.id, { kind: 'CATALOG', productId: product.id })
  if (saved) {
    linkTarget.value = null
    toast({ title: t('cart.link.done', { name: product.name }), description: t('cart.link.doneHint'), tone: 'success' })
  }
}

/* ---------------------------------------------------------------- misc */

const countText = (count: number): string => t(`cart.items.count.${pluralForm(count)}`, { count })

const steps = computed(() => [
  { id: 'need', label: t('cart.steps.need') },
  { id: 'compare', label: t('cart.steps.compare') },
  { id: 'requests', label: t('cart.steps.requests') },
  { id: 'marks', label: t('cart.steps.marks') },
])

const title = computed(() => cart.value?.title ?? t('cart.untitled'))
const activeBranches = computed(() => branchStore.active.value)
const zoneMissing = computed(() => cart.value?.branch !== null && cart.value?.branch?.deliveryZoneId === null)
</script>

<template>
  <div>
    <OPageHeader
      :title="state === 'notFound' ? t('cart.notFound.title') : title"
      :eyebrow="t('cart.eyebrow')"
      :description="state === 'notFound' ? undefined : t('cart.description')"
      :back="{ to: '/purchases', label: t('cart.back') }"
    >
      <template
        v-if="cart && canEdit"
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
            v-if="canCalculateButton"
            icon-right="arrow"
            data-tour="calculate"
            :disabled="!calculateReady || calculation.running.value"
            :aria-describedby="showMissing ? 'cart-missing' : undefined"
            @click="calculate"
          >
            {{ calculateLabel }}
          </OButton>
        </div>
      </template>

      <div
        v-if="cart"
        class="flex flex-col gap-4"
      >
        <div class="flex flex-wrap items-center gap-x-4 gap-y-2 text-sm">
          <OBadge
            :tone="cartStatusMeta[cart.status].tone"
            :icon="cartStatusMeta[cart.status].icon"
          >
            {{ t(`cart.status.${cart.status}`) }}
          </OBadge>
          <p
            v-if="cart.branch"
            class="inline-flex min-w-0 flex-wrap items-center gap-x-1.5 text-muted"
          >
            <OIcon
              name="pin"
              :size="16"
              class="shrink-0 text-action"
            />
            <span class="wrap-break-word">{{ t('cart.branch.deliver', { address: cart.branch.name }) }}</span>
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

    <!-- not found -->
    <OEmptyState
      v-if="state === 'notFound'"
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
      v-else-if="state === 'idle' || state === 'loading'"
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
      v-else-if="state === 'error' || !cart"
      tone="error"
      :title="t('cart.error.title')"
    >
      {{ t('cart.error.text') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="loadAll"
        >
          {{ t('cart.error.retry') }}
        </OButton>
      </template>
    </OAlert>

    <!-- ready -->
    <div
      v-else
      class="flex flex-col gap-6"
    >
      <OAlert
        v-if="checkedOut"
        tone="success"
        :title="t('cart.checkedOut.title')"
      >
        {{ t('cart.checkedOut.text') }}
        <template
          v-if="cart.purchaseId"
          #actions
        >
          <OButton
            size="sm"
            variant="secondary"
            :to="`/purchases/${cart.purchaseId}`"
          >
            {{ t('cart.checkedOut.open') }}
          </OButton>
        </template>
      </OAlert>
      <OAlert
        v-else-if="!canEdit"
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
          v-if="canCalculateButton && calculateReady"
          #actions
        >
          <OButton
            size="sm"
            icon-left="refresh"
            :disabled="calculation.running.value"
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
          data-tour="need-items"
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

          <OEmptyState
            v-if="items.length === 0"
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

          <ul
            v-else
            class="flex flex-col gap-4"
          >
            <li
              v-for="item in items"
              :key="item.id"
            >
              <ONeedItem
                :item="item"
                :can-edit="canEdit"
                @patch="patchItem"
                @remove="removeTarget = $event"
                @link="openLink"
              />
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
            data-tour="need-conditions"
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

            <OAlert
              v-if="zoneMissing"
              tone="warn"
            >
              {{ t('cart.missing.zone', { name: cart.branch?.name ?? '' }) }}
            </OAlert>

            <ONeedConstraints
              :cart="cart"
              :can-edit="canEdit"
              :suppliers="suppliers"
              :branches="activeBranches"
              :today="today"
              @update:constraints="setConstraints"
              @update:branch="setBranch"
            />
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

    <OMobileAction v-if="cart && canCalculateButton">
      <OButton
        block
        icon-right="arrow"
        data-tour="calculate"
        :disabled="!calculateReady || calculation.running.value"
        :aria-describedby="showMissing ? 'cart-missing' : undefined"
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
            :unit="toQuantityUnit(customUnit)"
            :label="t('cart.custom.quantity')"
            :step="quantityStep(customUnit)"
            :max-fraction-digits="quantityFractionDigits(customUnit)"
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

    <!-- link a custom position to a catalog product -->
    <ODialog
      v-model:open="linkOpen"
      :title="t('cart.link.title')"
      :description="t('cart.link.description', { name: linkTarget?.name ?? '' })"
    >
      <div class="flex flex-col gap-4 pb-1">
        <OInput
          v-model="linkQuery"
          type="search"
          icon-left="search"
          :label="t('cart.link.search')"
          :placeholder="t('cart.link.placeholder')"
          @update:model-value="debouncedLinkSearch()"
        />
        <p
          v-if="linkSearching"
          class="text-sm text-muted"
          role="status"
        >
          {{ t('common.loading') }}
        </p>
        <p
          v-else-if="linkSearched && linkResults.length === 0"
          class="text-sm text-muted"
          role="status"
        >
          {{ t('cart.link.empty') }}
        </p>
        <ul
          v-if="linkResults.length > 0"
          class="flex flex-col gap-2"
        >
          <li
            v-for="product in linkResults"
            :key="product.id"
            class="flex flex-wrap items-center justify-between gap-x-3 gap-y-2 rounded-field bg-canvas px-3 py-2"
          >
            <span class="min-w-0">
              <span class="block font-medium wrap-break-word text-ink">{{ product.name }}</span>
              <span class="block text-xs text-muted">{{ [product.brand, product.categoryName].filter(Boolean).join(' · ') }}</span>
            </span>
            <OButton
              size="sm"
              variant="secondary"
              @click="link(product)"
            >
              {{ t('cart.link.choose') }}
            </OButton>
          </li>
        </ul>
        <p class="text-xs leading-relaxed text-muted">
          {{ t('cart.link.note') }}
        </p>
      </div>
    </ODialog>
  </div>
</template>
