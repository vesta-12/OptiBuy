<script setup lang="ts">
import { DEMO_CART_ID, useDemoCart } from '~/mocks/cart'
import { supplierById } from '~/mocks/catalog'
import {
  CALC_OUTCOMES,
  DEMO_PURCHASE_ID,
  demoCalculation,
  usePurchases,
  variantSupplierNames,
  type CalcOutcome,
  type CalcSuggestion,
} from '~/mocks/procurement'
import { useDemoSession } from '~/mocks/session'
import { useDemoViewState } from '~/mocks/state'
import { formatConstraintDate, pluralForm } from '~/utils/catalog-view'
import { formatDateTime, formatQuantity } from '~/utils/format'
import { compareTotals, effectiveCompleteness, ruPluralForm, summarizeParts, type ComparisonOption } from '~/utils/purchase-view'

/**
 * Сравнение вариантов (C-07, C-08; T-02, T-06; F-OPT-01…07). One task: compare the variants that
 * satisfy the constraints and choose ONE to prepare requests for. Calculation ≠ order; we compare
 * only the offers we have, not the whole market. Goods, delivery and the known total are shown
 * apart; an unknown part makes the variant «предварительный». Differences are shown against an
 * explicitly chosen variant (never «экономия»). Constraints are never relaxed automatically.
 * MOCKUP: the result is a fixture (`~/mocks/procurement`); preview the outcomes with
 * `?outcome=complete|partial|none`.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
useHead({ title: () => t('cart.compare.title') })

const route = useRoute()
const router = useRouter()
const { toast } = useToast()
const session = useDemoSession()
const viewState = useDemoViewState()
const cartApi = useDemoCart()
const { cart } = cartApi
const purchasesApi = usePurchases()

const notFound = computed(() => String(route.params.cartId) !== DEMO_CART_ID)
const canEdit = computed(() => session.can('PURCHASES_EDIT'))
const stale = computed(() => cart.value.status === 'recalculation_required')

/* ---------------------------------------------------------------- outcome (mockup preview) */

const outcomeParam = computed(() => {
  const value = route.query.outcome
  return typeof value === 'string' && (CALC_OUTCOMES as string[]).includes(value) ? (value as CalcOutcome) : null
})
const outcome = computed<CalcOutcome>(() => outcomeParam.value ?? 'complete')
const outcomeModel = computed({
  get: () => outcome.value,
  set: (value: string) => {
    router.replace({ query: { ...route.query, outcome: value } })
  },
})
const outcomeOptions = computed(() => CALC_OUTCOMES.map(value => ({ value, label: t(`cart.compare.outcome.${value}`) })))

/** No calculation was made yet (the API answers 404): a plain draft without the preview switch. */
const hasResult = computed(() => outcomeParam.value !== null || cart.value.status !== 'draft')

const calculation = computed(() => demoCalculation(outcome.value))
const variants = computed(() => calculation.value.variants)

/* ---------------------------------------------------------------- choice and difference */

const selectedId = ref<string | null>(null)
watch(outcome, () => {
  selectedId.value = null
})
const selected = computed<ComparisonOption | null>(() => variants.value.find(option => option.id === selectedId.value) ?? null)

const baselineId = ref<string>('v1')
const baselineOptions = computed(() => [
  { value: 'none', label: t('cart.compare.baseline.none') },
  ...variants.value.map(option => ({ value: option.id, label: t('cart.compare.baseline.option', { name: option.name }) })),
])
const baseline = computed(() => variants.value.find(option => option.id === baselineId.value) ?? null)
const differenceFor = (option: ComparisonOption) => (baseline.value ? compareTotals(option, baseline.value) : null)
/** A variant that is not the baseline but cannot be compared (unconfirmed total). */
const incomparable = computed(() =>
  baseline.value !== null && variants.value.some(option => option.id !== baseline.value?.id && differenceFor(option) === null))

const isPreliminary = (option: ComparisonOption): boolean => effectiveCompleteness(option) === 'partial'

const supplierLine = (option: ComparisonOption): string => variantSupplierNames(option).join(', ')
const allMine = (option: ComparisonOption): boolean =>
  option.parts.every(part => supplierById(part.supplierId)?.mine === true)

const hasUnknownDelivery = computed(() =>
  variants.value.some(option => option.parts.some(part => part.delivery.status === 'needs_clarification')))

/* ---------------------------------------------------------------- what was calculated */

const desiredDate = computed(() => cart.value.constraints.deliveryDate)
const appliedConstraints = computed(() => {
  const chips: string[] = []
  const date = desiredDate.value
  chips.push(date ? t('cart.compare.applied.date', { date: formatConstraintDate(date) }) : t('cart.compare.applied.dateUnknown'))
  const { supplierMode, maxSuppliers } = cart.value.constraints
  chips.push(t(`cart.compare.applied.suppliers.${supplierMode}`))
  if (maxSuppliers !== null) {
    chips.push(t('cart.compare.applied.max', { count: maxSuppliers }))
  }
  const overbuyNames = outcome.value === 'none'
    ? []
    : cart.value.items.filter(item => item.allowOverbuy).map(item => item.name)
  chips.push(overbuyNames.length > 0
    ? t('cart.compare.applied.overbuyOn', { names: overbuyNames.join(', ') })
    : t('cart.compare.applied.overbuyOff'))
  chips.push(cart.value.items.some(item => item.allowAnalogs) && outcome.value !== 'none'
    ? t('cart.compare.applied.analogsOn')
    : t('cart.compare.applied.analogsOff'))
  return chips
})

const needChip = (need: { name: string, quantity: number, unit: Parameters<typeof formatQuantity>[1] }): string =>
  `${need.name} · ${formatQuantity(need.quantity, need.unit)}`

const variantsCount = computed(() => t(`cart.compare.variantsCount.${pluralForm(variants.value.length)}`, { count: variants.value.length }))

/* ---------------------------------------------------------------- infeasible: user-driven changes only */

const goToConstraints = () => router.push({ path: `/carts/${cart.value.id}`, hash: '#cart-constraints-title' })

const applySuggestion = (suggestion: CalcSuggestion) => {
  if (suggestion.code === 'ALLOW_OVERBUY' && suggestion.itemId) {
    const item = cart.value.items.find(entry => entry.id === suggestion.itemId)
    if (item) {
      cartApi.updateItem(item.id, { allowOverbuy: true })
      toast({ title: t('cart.compare.none.applied', { name: item.name }), description: t('cart.compare.none.appliedHint'), tone: 'info' })
    }
    router.push(`/carts/${cart.value.id}`)
  }
}

const suggestionLabel = (suggestion: CalcSuggestion): string => {
  const item = cart.value.items.find(entry => entry.id === suggestion.itemId)
  return t(`cart.compare.none.suggestion.${suggestion.code}`, { name: item?.name ?? '' })
}

/* ---------------------------------------------------------------- checkout (no request is sent) */

const confirmOpen = ref(false)
const prepareLabel = computed(() => (selected.value
  ? t('cart.compare.prepare.button')
  : t('cart.compare.prepare.choose')))

const openConfirm = () => {
  if (selected.value) {
    confirmOpen.value = true
  }
}

const confirmCheckout = () => {
  const option = selected.value
  const branch = session.currentBranch.value
  if (!option || !branch) {
    return
  }
  purchasesApi.checkout(option, calculation.value, {
    title: cart.value.title,
    branch,
    desiredDeliveryDate: desiredDate.value ?? '2026-11-05',
    by: session.me.value.displayName,
  })
  confirmOpen.value = false
  toast({ title: t('cart.compare.prepare.done'), description: t('cart.compare.prepare.doneHint'), tone: 'success' })
  navigateTo(`/purchases/${DEMO_PURCHASE_ID}`)
}

const recalculate = () => {
  cartApi.markCalculated()
  toast({ title: t('cart.compare.stale.done'), tone: 'success' })
}

const suppliersText = (count: number): string => t(`purchase.option.suppliers.${ruPluralForm(count)}`, { count })
const confirmTotal = (option: ComparisonOption) => summarizeParts(option.parts).total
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
      :title="notFound ? t('cart.notFound.title') : t('cart.compare.heading')"
      :eyebrow="t('cart.compare.eyebrow')"
      :description="notFound ? undefined : t('cart.compare.description')"
      :back="{ to: notFound ? '/purchases' : `/carts/${cart.id}`, label: notFound ? t('cart.back') : t('cart.compare.back') }"
    >
      <div
        v-if="!notFound"
        class="flex flex-col gap-4"
      >
        <p
          v-if="hasResult && viewState === 'ready'"
          class="inline-flex items-center gap-1.5 text-sm text-muted"
        >
          <OIcon
            name="clock"
            :size="16"
            class="shrink-0"
          />
          {{ t('cart.compare.calculatedAt', { time: formatDateTime(calculation.calculatedAt) }) }}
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
      v-else-if="viewState === 'error'"
      tone="error"
      :title="t('cart.compare.error.title')"
    >
      {{ t('cart.compare.error.text') }}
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

    <!-- no calculation yet -->
    <OEmptyState
      v-else-if="viewState === 'empty' || !hasResult"
      kind="no-data"
      icon="compare"
      :title="t('cart.compare.empty.title')"
      :description="t('cart.compare.empty.text')"
    >
      <template #actions>
        <OButton
          :to="`/carts/${cart.id}`"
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
        v-if="stale"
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
            @click="recalculate"
          >
            {{ t('cart.calculate.recalculate') }}
          </OButton>
          <OButton
            size="sm"
            variant="secondary"
            :to="`/carts/${cart.id}`"
          >
            {{ t('cart.compare.stale.toCart') }}
          </OButton>
        </template>
      </OAlert>

      <OAlert
        v-if="!canEdit"
        tone="info"
      >
        {{ t('cart.compare.readOnly') }}
      </OAlert>

      <!-- mockup switch -->
      <div class="flex flex-wrap items-center gap-x-3 gap-y-2 rounded-component border border-dashed border-line-strong px-4 py-3">
        <span class="text-xs font-semibold text-muted">{{ t('cart.compare.outcome.label') }}</span>
        <div class="max-w-full overflow-x-auto">
          <OSegmented
            v-model="outcomeModel"
            :options="outcomeOptions"
            :label="t('cart.compare.outcome.label')"
          />
        </div>
        <OBadge
          tone="neutral"
          size="sm"
        >
          {{ t('cart.compare.outcome.demo') }}
        </OBadge>
      </div>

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
            v-for="need in calculation.needs"
            :key="need.id"
          >
            <OBadge
              :tone="calculation.uncovered.some(item => item.id === need.id) ? 'warn' : 'info'"
              :icon="need.custom ? 'alert' : 'package'"
            >
              {{ needChip(need) }}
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

      <!-- NO FEASIBLE OPTION -->
      <section
        v-if="outcome === 'none'"
        class="flex flex-col gap-4"
        aria-labelledby="compare-none-title"
      >
        <h2
          id="compare-none-title"
          class="sr-only"
        >
          {{ t('cart.compare.none.title') }}
        </h2>
        <OInfeasibleResult
          :reasons="calculation.reasons"
          :applied-constraints="appliedConstraints"
          @edit-constraints="goToConstraints"
        />
        <OCard
          v-if="canEdit && calculation.suggestions.length > 0"
          as="section"
          aria-labelledby="compare-suggest-title"
        >
          <h3
            id="compare-suggest-title"
            class="font-display text-base font-semibold text-ink"
          >
            {{ t('cart.compare.none.suggestTitle') }}
          </h3>
          <p class="text-sm text-muted">
            {{ t('cart.compare.none.suggestText') }}
          </p>
          <ul class="flex flex-col items-start gap-2">
            <li
              v-for="suggestion in calculation.suggestions"
              :key="suggestion.code"
              class="flex flex-col items-start gap-1"
            >
              <OButton
                variant="secondary"
                icon-left="package"
                @click="applySuggestion(suggestion)"
              >
                {{ suggestionLabel(suggestion) }}
              </OButton>
              <span class="text-xs text-muted">{{ t('cart.compare.none.suggestionHint') }}</span>
            </li>
          </ul>
        </OCard>
      </section>

      <!-- COMPLETE / PARTIAL -->
      <template v-else>
        <OAlert
          v-if="outcome === 'partial'"
          tone="warn"
          icon="circlealert"
          :title="t('cart.compare.partial.title')"
        >
          <p>{{ t('cart.compare.partial.text') }}</p>
          <template v-if="calculation.uncovered.length > 0">
            <h3 class="mt-3 text-xs font-semibold tracking-wide text-muted uppercase">
              {{ t('cart.compare.partial.uncovered') }}
            </h3>
            <ul class="mt-1.5 flex flex-col gap-1">
              <li
                v-for="need in calculation.uncovered"
                :key="need.id"
                class="wrap-break-word"
              >
                {{ needChip(need) }}<span v-if="need.custom"> · {{ t('cart.item.custom') }}</span>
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
              :to="`/carts/${cart.id}`"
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
              <OSegmented
                v-model="baselineId"
                :options="baselineOptions"
                :label="t('cart.compare.baseline.label')"
              />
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
              v-for="option in variants"
              :key="option.id"
              class="flex min-w-0 flex-col gap-2"
            >
              <p class="flex min-w-0 flex-wrap items-center gap-x-2 gap-y-1 text-sm text-muted">
                <OIcon
                  name="store"
                  :size="16"
                  class="shrink-0 text-action"
                />
                <span class="min-w-0 wrap-break-word">{{ t('cart.compare.suppliers', { names: supplierLine(option) }) }}</span>
                <OBadge
                  v-if="allMine(option)"
                  tone="info"
                  size="sm"
                >
                  {{ t('cart.constraints.suppliers.mineTag') }}
                </OBadge>
              </p>
              <OComparisonOption
                :option="option"
                :selected="selectedId === option.id"
                :selectable="canEdit && !stale"
                :difference="differenceFor(option)"
                class="flex-1"
                @select="selectedId = $event"
              />
              <p
                v-if="isPreliminary(option) && !confirmTotal(option).confirmed"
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
            <p v-if="outcome === 'complete' && variants.length > 1">
              {{ t('cart.compare.t06Note') }}
            </p>
            <p>{{ t('cart.compare.marketNote') }}</p>
          </div>
        </section>

        <!-- choose -->
        <OCard
          v-if="canEdit"
          as="section"
          variant="mint"
          class="max-md:hidden"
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
              ? t('cart.compare.next.selected', { name: selected.name, suppliers: suppliersText(selected.parts.length) })
              : t('cart.compare.next.none') }}
          </p>
          <p class="text-xs leading-relaxed text-muted">
            {{ t('cart.compare.next.note') }}
          </p>
          <div>
            <OButton
              :disabled="!selected || stale"
              icon-right="arrow"
              @click="openConfirm"
            >
              {{ prepareLabel }}
            </OButton>
          </div>
        </OCard>
      </template>
    </div>

    <OMobileAction v-if="!notFound && canEdit && hasResult && viewState === 'ready' && outcome !== 'none'">
      <OButton
        block
        :disabled="!selected || stale"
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
          {{ t('cart.compare.confirm.variant', { name: selected.name }) }}
        </p>
        <ul class="flex flex-col gap-2">
          <li
            v-for="part in selected.parts"
            :key="part.supplierId"
            class="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1 rounded-field bg-canvas px-3 py-2"
          >
            <span class="font-medium text-ink">{{ part.supplierName }}</span>
            <span class="text-xs text-muted">{{ t('cart.compare.confirm.lines', { count: part.lines.length }) }}</span>
          </li>
        </ul>
        <OAlert
          v-if="isPreliminary(selected)"
          tone="warn"
        >
          {{ t('cart.compare.confirm.preliminary') }}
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
          @click="confirmCheckout"
        >
          {{ t('cart.compare.confirm.action') }}
        </OButton>
      </template>
    </ODialog>
  </div>
</template>
