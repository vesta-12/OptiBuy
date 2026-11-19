<script setup lang="ts">
import type { InfeasibilityReason, Variant } from '~/utils/api-types-procurement'
import { isApiError } from '~/utils/api-client'
import { formatConstraintDate, pluralForm } from '~/utils/catalog-view'
import { formatDateTime } from '~/utils/format'
import {
  compareVariantTotals,
  formatApiQuantity,
  itemNames,
  overbuyAction,
  planSuggestion,
  variantName,
} from '~/utils/procurement-view'

/**
 * Сравнение вариантов (C-07, C-08; T-02, T-06; F-OPT-01…07) on the real API. One task: compare the
 * variants that satisfy the constraints and choose ONE to prepare requests for. Calculation ≠ order;
 * we compare only the offers we have, not the whole market. Goods, delivery and the known total are
 * shown apart; an unknown part makes the variant «предварительный» and the total «не подтверждён».
 * Differences are shown against an explicitly chosen variant (never «экономия»). The server never
 * relaxes constraints: a `suggestion` button changes ONE constraint on the user's click and recalculates.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
useHead({ title: () => t('cart.compare.title') })

const route = useRoute()
const router = useRouter()
const { toast } = useToast()
const { handle } = useErrorHandling()
const session = useSession()
const carts = useCarts()

const cartId = String(route.params.cartId)
const cartApi = useCart(cartId)
const { cart } = cartApi
const calc = useCalculation(cartId)
const checkout = useCheckout()

const loading = computed(() => cartApi.state.value === 'idle' || cartApi.state.value === 'loading' || calc.state.value === 'idle' || calc.state.value === 'loading')
const failed = computed(() => cartApi.state.value === 'error' || calc.state.value === 'error')
const notFound = computed(() => cartApi.state.value === 'notFound')

const canEdit = computed(() => session.can('PURCHASES_EDIT') && cart.value?.status !== 'CHECKED_OUT')
const checkedOut = computed(() => cart.value?.status === 'CHECKED_OUT')
const calculation = computed(() => calc.calculation.value)
const stale = computed(() => (calculation.value?.stale ?? false) || cart.value?.status === 'RECALCULATION_REQUIRED')
const outcome = computed(() => calculation.value?.outcome ?? null)
const variants = computed<Variant[]>(() => calculation.value?.variants ?? [])

const loadAll = async () => {
  selectedId.value = null
  try {
    await Promise.all([cartApi.load(), calc.loadLatest()])
  }
  catch (error) {
    handle(error, { title: t('cart.compare.error.title') })
  }
}

onMounted(loadAll)

/* ---------------------------------------------------------------- names, choice and difference */

const names = computed<Record<string, string>>(() =>
  Object.fromEntries((cart.value?.items ?? []).map(item => [item.id, item.name])))

const selectedId = ref<string | null>(null)
const selected = computed(() => variants.value.find(variant => variant.id === selectedId.value) ?? null)
const selectedName = computed(() => (selected.value ? variantName(variants.value.indexOf(selected.value)) : ''))

const baselineId = ref<string>('none')
const baselineOptions = computed(() => [
  { value: 'none', label: t('cart.compare.baseline.none') },
  ...variants.value.map((variant, index) => ({ value: variant.id, label: t('cart.compare.baseline.option', { name: variantName(index) }) })),
])
const baseline = computed(() => variants.value.find(variant => variant.id === baselineId.value) ?? null)
const baselineLabel = computed(() => (baseline.value ? variantName(variants.value.indexOf(baseline.value)) : ''))
const differenceFor = (variant: Variant) => (baseline.value ? compareVariantTotals(variant, baseline.value) : null)
/** A variant that is not the baseline but cannot be compared (unconfirmed total). */
const incomparable = computed(() =>
  baseline.value !== null && variants.value.some(variant => variant.id !== baseline.value?.id && differenceFor(variant) === null))

const hasUnknownDelivery = computed(() => variants.value.some(variant => variant.unknownParts.includes('DELIVERY')))
const variantsCount = computed(() => t(`cart.compare.variantsCount.${pluralForm(variants.value.length)}`, { count: variants.value.length }))

/* ---------------------------------------------------------------- what was calculated */

const appliedConstraints = computed(() => {
  const current = cart.value
  if (!current) {
    return []
  }
  const { desiredDeliveryDate, supplierMode, maxSuppliers, excludedSupplierIds } = current.constraints
  const chips: string[] = []
  chips.push(desiredDeliveryDate
    ? t('cart.compare.applied.date', { date: formatConstraintDate(desiredDeliveryDate) })
    : t('cart.compare.applied.dateUnknown'))
  chips.push(t(`cart.compare.applied.suppliers.${supplierMode}`))
  if (maxSuppliers !== null) {
    chips.push(t('cart.compare.applied.max', { count: maxSuppliers }))
  }
  if (excludedSupplierIds.length > 0) {
    chips.push(t('cart.compare.applied.excluded', { count: excludedSupplierIds.length }))
  }
  const overbuy = current.items.filter(item => item.allowOverbuy).map(item => item.name)
  chips.push(overbuy.length > 0 ? t('cart.compare.applied.overbuyOn', { names: overbuy.join(', ') }) : t('cart.compare.applied.overbuyOff'))
  chips.push(current.items.some(item => item.allowAnalogs) ? t('cart.compare.applied.analogsOn') : t('cart.compare.applied.analogsOff'))
  return chips
})

const needChip = (name: string, quantity: Parameters<typeof formatApiQuantity>[0]): string => `${name} · ${formatApiQuantity(quantity)}`
const openItemIds = computed(() => new Set(calculation.value?.openItemIds ?? []))
const openItems = computed(() => (cart.value?.items ?? []).filter(item => openItemIds.value.has(item.id)))

/* ---------------------------------------------------------------- recalculation and suggestions (user-driven only) */

const recalculate = async (): Promise<boolean> => {
  await cartApi.settle()
  const current = cart.value
  if (!current) {
    return false
  }
  const result = await calc.run(current.version)
  if (!result) {
    await cartApi.load().catch(() => undefined)
    return false
  }
  selectedId.value = null
  await cartApi.load().catch(() => undefined)
  return true
}

const onRecalculate = async () => {
  if (await recalculate()) {
    toast({ title: t('cart.compare.stale.done'), tone: 'success' })
  }
}

const planFor = (reason: InfeasibilityReason) => (cart.value ? planSuggestion(reason, cart.value) : { kind: 'none' as const })

const suggestionLabel = (reason: InfeasibilityReason): string => {
  if (!reason.suggestion || !cart.value) {
    return ''
  }
  const subject = itemNames(cart.value, reason.itemIds)
  if (reason.suggestion === 'ALLOW_OVERBUY') {
    return t(`cart.compare.none.overbuy.${overbuyAction(reason, cart.value)}`, { name: subject })
  }
  return t(`cart.compare.none.suggestion.${reason.suggestion}`, { name: subject })
}

const hasButton = (reason: InfeasibilityReason): boolean => canEdit.value && planFor(reason).kind !== 'none'

const applying = ref(false)

const applySuggestion = async (reason: InfeasibilityReason) => {
  const current = cart.value
  if (!current || applying.value) {
    return
  }
  const plan = planSuggestion(reason, current)
  if (plan.kind === 'edit') {
    await router.push({ path: `/carts/${cartId}`, hash: plan.target === 'date' ? '#cart-delivery-date' : '#cart-suppliers' })
    return
  }
  if (plan.kind === 'none') {
    return
  }
  applying.value = true
  try {
    if (plan.kind === 'items') {
      for (const change of plan.changes) {
        if (!await cartApi.patchItem(change.itemId, change.patch)) {
          return
        }
      }
    }
    else if (!await cartApi.setConstraints(plan.constraints)) {
      return
    }
    toast({ title: t('cart.compare.none.applied'), description: t('cart.compare.none.appliedHint'), tone: 'info' })
    await recalculate()
  }
  finally {
    applying.value = false
  }
}

const goToConstraints = () => router.push({ path: `/carts/${cartId}`, hash: '#cart-constraints-title' })

/* ---------------------------------------------------------------- checkout (no request is sent to a supplier) */

const confirmOpen = ref(false)
const checkoutError = ref<string | null>(null)
useTour('compare', { ready: () => !loading.value && !failed.value && !notFound.value && variants.value.length > 0 })

const prepareLabel = computed(() => (selected.value ? t('cart.compare.prepare.button') : t('cart.compare.prepare.choose')))
const canChoose = computed(() => canEdit.value && !stale.value && outcome.value !== 'NO_FEASIBLE_OPTION')

const openConfirm = () => {
  if (selected.value && canChoose.value) {
    checkoutError.value = null
    confirmOpen.value = true
  }
}

const confirmCheckout = async () => {
  const variant = selected.value
  const calculationNow = calculation.value
  const current = cart.value
  if (!variant || !calculationNow || !current) {
    return
  }
  checkoutError.value = null
  try {
    const purchase = await checkout.submit(cartId, {
      calculationId: calculationNow.id,
      variantId: variant.id,
      cartVersion: current.version,
    })
    carts.load(true).catch(() => undefined)
    confirmOpen.value = false
    toast({ title: t('cart.compare.prepare.done'), description: t('cart.compare.prepare.doneHint'), tone: 'success' })
    await navigateTo(`/purchases/${purchase.id}`)
  }
  catch (error) {
    if (isApiError(error) && error.code === 'CART_CHECKED_OUT') {
      const purchaseId = (error.problem as { purchaseId?: string } | null)?.purchaseId ?? cart.value?.purchaseId
      confirmOpen.value = false
      if (purchaseId) {
        await navigateTo(`/purchases/${purchaseId}`)
        return
      }
    }
    if (isApiError(error) && (error.code === 'RECALCULATION_REQUIRED' || error.code === 'OFFERS_CHANGED')) {
      checkoutError.value = t(`cart.compare.checkout.${error.code}`)
      await loadAll()
      return
    }
    if (isApiError(error) && (error.status === 404 || error.status === 405 || error.status === 501)) {
      // The checkout is not available on this server yet: say so, never pretend it worked.
      checkoutError.value = t('cart.compare.checkout.unavailable')
      return
    }
    confirmOpen.value = false
    handle(error, { title: t('cart.compare.checkout.failed') })
  }
}

const suppliersText = (count: number): string => t('cart.variant.suppliers', { count })
const confirmTotal = (variant: Variant) => variant.totals.total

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
      :title="notFound ? t('cart.notFound.title') : t('cart.compare.heading')"
      :eyebrow="t('cart.compare.eyebrow')"
      :description="notFound ? undefined : t('cart.compare.description')"
      :back="{ to: notFound ? '/purchases' : `/carts/${cartId}`, label: notFound ? t('cart.back') : t('cart.compare.back') }"
    >
      <div
        v-if="!notFound"
        class="flex flex-col gap-4"
      >
        <p
          v-if="calculation"
          class="inline-flex items-center gap-1.5 text-sm text-muted"
        >
          <OIcon
            name="clock"
            :size="16"
            class="shrink-0"
          />
          {{ t('cart.compare.calculatedAt', { time: formatDateTime(calculation.createdAt) }) }}
        </p>
        <OStepper
          :steps="steps"
          current="compare"
        />
      </div>
    </OPageHeader>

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
      v-else-if="loading && !failed"
      class="grid grid-cols-[minmax(0,1fr)] gap-4 @3xl:grid-cols-2"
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
        height="26rem"
      />
      <OSkeleton
        shape="block"
        height="26rem"
      />
    </div>

    <!-- error -->
    <OAlert
      v-else-if="failed"
      tone="error"
      :title="t('cart.compare.error.title')"
    >
      {{ t('cart.compare.error.text') }}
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

    <!-- no calculation yet -->
    <OEmptyState
      v-else-if="!calculation"
      kind="no-data"
      icon="compare"
      :title="t('cart.compare.empty.title')"
      :description="t('cart.compare.empty.text')"
    >
      <template #actions>
        <OButton
          :to="`/carts/${cartId}`"
          icon-left="back"
        >
          {{ t('cart.compare.empty.action') }}
        </OButton>
      </template>
    </OEmptyState>

    <!-- result -->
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
          v-if="cart?.purchaseId"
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
        v-else-if="stale"
        tone="warn"
        icon="refresh"
        :title="t('cart.compare.stale.title')"
      >
        {{ t('cart.compare.stale.text') }}
        <template #actions>
          <OButton
            v-if="canEdit"
            size="sm"
            icon-left="refresh"
            :disabled="calc.running.value"
            @click="onRecalculate"
          >
            {{ t('cart.calculate.recalculate') }}
          </OButton>
          <OButton
            size="sm"
            variant="secondary"
            :to="`/carts/${cartId}`"
          >
            {{ t('cart.compare.stale.toCart') }}
          </OButton>
        </template>
      </OAlert>

      <OAlert
        v-if="!canEdit && !checkedOut"
        tone="info"
      >
        {{ t('cart.compare.readOnly') }}
      </OAlert>

      <!-- what was calculated -->
      <section
        class="flex flex-col gap-3"
        aria-labelledby="compare-scope-title"
      >
        <h2
          id="compare-scope-title"
          class="font-display text-lg font-semibold text-ink"
        >
          {{ t('cart.compare.scope.title') }}
        </h2>
        <ul
          class="flex flex-wrap gap-2"
          :aria-label="t('cart.compare.scope.needs')"
        >
          <li
            v-for="item in cart?.items ?? []"
            :key="item.id"
          >
            <OBadge
              :tone="openItemIds.has(item.id) ? 'warn' : 'info'"
              :icon="item.kind === 'CUSTOM' ? 'alert' : 'package'"
            >
              {{ needChip(item.name, item.quantity) }}
            </OBadge>
          </li>
        </ul>
        <ul
          class="flex flex-wrap gap-2"
          :aria-label="t('cart.compare.scope.constraints')"
        >
          <li
            v-for="chip in appliedConstraints"
            :key="chip"
          >
            <OBadge>{{ chip }}</OBadge>
          </li>
        </ul>
        <OPrivacyNote variant="purchase" />
      </section>

      <!-- reasons (NO_FEASIBLE_OPTION, or what stayed open) -->
      <section
        v-if="calculation.reasons.length > 0"
        class="flex flex-col gap-4"
        aria-labelledby="compare-reasons-title"
      >
        <OAlert
          :tone="outcome === 'NO_FEASIBLE_OPTION' ? 'error' : 'warn'"
          :icon="outcome === 'NO_FEASIBLE_OPTION' ? 'alert' : 'circlealert'"
          :title="outcome === 'NO_FEASIBLE_OPTION' ? t('status.result.no_feasible_option') : t('cart.compare.reasons.titlePartial')"
        >
          <h2
            id="compare-reasons-title"
            class="sr-only"
          >
            {{ t('cart.compare.none.title') }}
          </h2>
          <p
            v-if="outcome === 'NO_FEASIBLE_OPTION'"
            class="leading-relaxed"
          >
            {{ t('purchase.infeasible.intro') }}
          </p>
          <ul class="mt-3 flex flex-col gap-2">
            <li
              v-for="(reason, index) in calculation.reasons"
              :key="`${reason.code}-${index}`"
              class="flex flex-col items-start gap-1.5 rounded-field bg-surface p-3"
            >
              <p class="leading-relaxed wrap-break-word">
                {{ reason.message }}
              </p>
              <template v-if="hasButton(reason)">
                <OButton
                  variant="secondary"
                  size="sm"
                  icon-left="sliders"
                  :disabled="applying || calc.running.value"
                  @click="applySuggestion(reason)"
                >
                  {{ suggestionLabel(reason) }}
                </OButton>
                <span class="text-xs text-muted">{{ t(`cart.compare.none.hint.${reason.suggestion}`) }}</span>
              </template>
            </li>
          </ul>
          <p class="mt-3 text-xs text-muted">
            {{ t('purchase.infeasible.noAuto') }}
          </p>
          <template
            v-if="outcome === 'NO_FEASIBLE_OPTION' && canEdit"
            #actions
          >
            <OButton
              icon-left="sliders"
              @click="goToConstraints"
            >
              {{ t('purchase.infeasible.edit') }}
            </OButton>
          </template>
        </OAlert>
      </section>

      <!-- COMPLETE / PARTIAL -->
      <template v-if="outcome !== 'NO_FEASIBLE_OPTION'">
        <OAlert
          v-if="outcome === 'PARTIAL'"
          tone="warn"
          icon="circlealert"
          :title="t('cart.compare.partial.title')"
        >
          <p>{{ t('cart.compare.partial.text') }}</p>
          <template v-if="openItems.length > 0">
            <h3 class="mt-3 text-xs font-semibold tracking-wide text-muted uppercase">
              {{ t('cart.compare.partial.uncovered') }}
            </h3>
            <ul class="mt-1.5 flex flex-col gap-1">
              <li
                v-for="item in openItems"
                :key="item.id"
                class="wrap-break-word"
              >
                {{ needChip(item.name, item.quantity) }}<span v-if="item.kind === 'CUSTOM'"> · {{ t('cart.item.custom') }}</span>
              </li>
            </ul>
            <p class="mt-2 text-xs text-muted">
              {{ t('cart.compare.partial.uncoveredHint') }}
            </p>
          </template>
          <p
            v-if="hasUnknownDelivery"
            class="mt-3"
          >
            {{ t('cart.compare.partial.delivery') }}
          </p>
          <template #actions>
            <OButton
              size="sm"
              variant="secondary"
              :to="`/carts/${cartId}`"
            >
              {{ t('cart.compare.partial.toCart') }}
            </OButton>
          </template>
        </OAlert>

        <section
          class="flex flex-col gap-4"
          aria-labelledby="compare-variants-title"
        >
          <div class="flex flex-wrap items-end justify-between gap-x-4 gap-y-3">
            <div class="min-w-0">
              <h2
                id="compare-variants-title"
                class="font-display text-lg font-semibold text-ink"
              >
                {{ t('cart.compare.variants.title') }}
                <span class="ml-1 text-sm font-normal text-muted">{{ variantsCount }}</span>
              </h2>
              <p class="mt-1 text-sm text-muted">
                {{ t('cart.compare.variants.hint') }}
              </p>
            </div>
            <div
              v-if="variants.length > 1"
              class="flex flex-wrap items-center gap-x-3 gap-y-2"
            >
              <span class="text-xs font-semibold text-muted">{{ t('cart.compare.baseline.label') }}</span>
              <div class="max-w-full overflow-x-auto">
                <OSegmented
                  v-model="baselineId"
                  :options="baselineOptions"
                  :label="t('cart.compare.baseline.label')"
                />
              </div>
            </div>
          </div>

          <OAlert
            v-if="variants.length === 1"
            tone="info"
          >
            {{ t('cart.compare.variants.single') }}
          </OAlert>

          <ul class="grid grid-cols-[minmax(0,1fr)] gap-4 @3xl:grid-cols-2">
            <li
              v-for="(variant, index) in variants"
              :key="variant.id"
              :data-tour="index === 0 ? 'variants' : undefined"
              class="flex min-w-0 flex-col gap-2"
            >
              <OVariantCard
                :variant="variant"
                :name="variantName(index)"
                :item-names="names"
                :selected="selectedId === variant.id"
                :selectable="canChoose"
                :difference="differenceFor(variant)"
                :difference-against="baselineLabel"
                class="flex-1"
                @select="selectedId = $event"
              />
              <p
                v-if="variant.preliminary && !confirmTotal(variant)"
                class="text-xs leading-relaxed text-warn"
              >
                {{ t('cart.compare.preliminaryNote') }}
              </p>
            </li>
          </ul>

          <div class="flex flex-col gap-1.5 text-xs leading-relaxed text-muted">
            <p v-if="incomparable">
              {{ t('cart.compare.noDifference') }}
            </p>
            <p>{{ t('cart.compare.marketNote') }}</p>
          </div>
        </section>

        <!-- choose -->
        <OCard
          v-if="canChoose"
          as="section"
          variant="mint"
          class="max-md:hidden"
          data-tour="choose-variant"
          aria-labelledby="compare-next-title"
        >
          <h2
            id="compare-next-title"
            class="font-display text-base font-semibold text-ink"
          >
            {{ t('cart.compare.next.title') }}
          </h2>
          <p
            class="text-sm text-ink"
            role="status"
          >
            {{ selected
              ? t('cart.compare.next.selected', { name: selectedName, suppliers: suppliersText(selected.supplierCount) })
              : t('cart.compare.next.none') }}
          </p>
          <p class="text-xs leading-relaxed text-muted">
            {{ t('cart.compare.next.note') }}
          </p>
          <div>
            <OButton
              :disabled="!selected"
              icon-right="arrow"
              @click="openConfirm"
            >
              {{ prepareLabel }}
            </OButton>
          </div>
        </OCard>
      </template>
    </div>

    <OMobileAction v-if="calculation && canChoose">
      <OButton
        block
        data-tour="choose-variant"
        :disabled="!selected"
        icon-right="arrow"
        @click="openConfirm"
      >
        {{ prepareLabel }}
      </OButton>
    </OMobileAction>

    <ODialog
      v-model:open="confirmOpen"
      :title="t('cart.compare.confirm.title')"
      :description="t('cart.compare.confirm.text')"
    >
      <div
        v-if="selected"
        class="flex flex-col gap-4 pb-1"
      >
        <p class="text-sm font-semibold text-ink">
          {{ t('cart.compare.confirm.variant', { name: selectedName }) }}
        </p>
        <ul class="flex flex-col gap-2">
          <li
            v-for="part in selected.parts"
            :key="part.supplier.id"
            class="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1 rounded-field bg-canvas px-3 py-2"
          >
            <span class="font-medium text-ink">{{ part.supplier.name }}</span>
            <span class="text-xs text-muted">{{ t('cart.compare.confirm.lines', { count: part.lines.length }) }}</span>
          </li>
        </ul>
        <OAlert
          v-if="selected.preliminary"
          tone="warn"
        >
          {{ t('cart.compare.confirm.preliminary') }}
        </OAlert>
        <OAlert
          v-if="checkoutError"
          tone="error"
        >
          {{ checkoutError }}
        </OAlert>
        <OPrivacyNote variant="request" />
      </div>
      <template #footer>
        <OButton
          variant="ghost"
          @click="confirmOpen = false"
        >
          {{ t('cart.cancel') }}
        </OButton>
        <OButton
          icon-right="arrow"
          :disabled="checkout.submitting.value"
          @click="confirmCheckout"
        >
          {{ t('cart.compare.confirm.action') }}
        </OButton>
      </template>
    </ODialog>
  </div>
</template>
