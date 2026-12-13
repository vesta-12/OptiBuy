<script setup lang="ts">
import { isApiError, toApiError } from '~/utils/api-client'
import type { CheckoutPreview, PlanKind } from '~/utils/api-types-procurement'
import { defaultDeliveryDate, isDeliveryDateValid, planByKind } from '~/utils/cart-view'
import { buildOptions, isChoosable, pickPlan, PLAN_KINDS, staleReason } from '~/utils/checkout-view'
import { buildAddressBody, mapAddressError, noAddresses, type AddressErrorTarget } from '~/utils/delivery-address'

/**
 * Оформление заказа (D-35, F-CRT-04, F-REQ-01): the server's optimizer calculates four plans — «Как в корзине»,
 * «Дешевле всего», «Меньше поставщиков», «Только мои поставщики» — from the need of the cart and the conditions set here
 * (alternatives, overbuy, delivery date). The calculation runs when the page opens with the defaults and afterwards ONLY
 * on «Пересчитать»: a change of the conditions or of the cart makes it stale and checkout stays disabled until it is
 * recalculated. Checkout prepares one request text per supplier and sends NOTHING.
 * D-38/D-39: «Адрес доставки» — the branch address by default, replaceable for all suppliers or for one; a supplier with
 * pickup has none. The addresses live here only, go into the request when they differ from the branch's and do not
 * make the calculation stale (they are not part of it).
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
const cart = useCart()
const branches = useBranches()
const flow = useCheckoutFlow()
const { toast } = useToast()
const { handle } = useErrorHandling()

useHead({ title: () => t('checkout.meta.title') })

const preview = shallowRef<CheckoutPreview | null>(null)
const loading = ref(true)
const calculating = ref(false)
const failed = ref(false)
/** The server refused the checkout (offers or plan changed): the calculation is stale although nothing here changed. */
const refused = ref(false)
const selected = ref<PlanKind | null>(null)
const alternatives = ref(false)
const overbuy = ref(false)
const date = ref(defaultDeliveryDate())
const dateTouched = ref(false)

// D-39: addresses other than the branch's (page state only) and the server's field messages for them.
const addresses = ref(noAddresses())
const errorsAll = ref<Record<string, string>>({})
const errorsBySupplier = ref<Record<string, Record<string, string>>>({})
const addressSection = useTemplateRef<{ openAll: () => void, openSupplier: (supplierId: string) => void }>('addressSection')

const dateError = computed(() =>
  dateTouched.value && !isDeliveryDateValid(date.value) ? t('checkout.date.invalid') : undefined)

const options = computed(() => buildOptions({ allowAlternatives: alternatives.value, allowOverbuy: overbuy.value }, date.value))
const stale = computed(() => staleReason({
  preview: preview.value,
  options: options.value,
  cartUpdatedAt: cart.cart.value?.updatedAt ?? null,
  forced: refused.value,
}))

const plans = computed(() => preview.value?.plans ?? [])
// D-44: the server leaves out the plans that cost more than the cart
const dearerHidden = computed(() => plans.value.length > 0 && plans.value.length < PLAN_KINDS.length)
const blocked = computed(() => (preview.value?.blockedOfferIds.length ?? 0) > 0)
// after `preview` and `blocked`: the tour's watcher runs at once and reads them
useTour('checkout', { ready: () => preview.value !== null && !blocked.value })
const chosen = computed(() => (selected.value ? planByKind(preview.value, selected.value) : null))
const noneFeasible = computed(() => plans.value.length > 0 && plans.value.every(plan => !plan.feasible))
const branchAddress = computed(() => {
  const id = cart.cart.value?.branch.id ?? cart.branchId.value
  return (branches.items.value.find(branch => branch.id === id) ?? branches.current.value)?.address ?? null
})
const addressParts = computed(() => (chosen.value?.parts ?? []).map(part => ({
  supplierId: part.supplier.id,
  name: part.supplier.name,
  pickup: part.delivery.kind === 'PICKUP',
})))
const unknownDeliveries = computed(() => chosen.value?.parts.filter(part => part.delivery.kind === 'UNKNOWN').length ?? 0)
const canSubmit = computed(() =>
  isChoosable(chosen.value) && stale.value === null && !calculating.value && !blocked.value
  && isDeliveryDateValid(date.value) && cart.canEdit.value)

/** D-40: choosing a plan is a funnel step (a new choice, not a re-click on the chosen one). */
const choosePlan = (kind: PlanKind): void => {
  if (selected.value !== kind) {
    trackFunnel('PLAN_CHOSEN')
  }
  selected.value = kind
}

const backToCart = async (): Promise<void> => {
  await navigateTo('/cart')
}

/** Calculates with the current conditions. Called on open and by the user («Пересчитать»), never by a timer or a change. */
const calculate = async (): Promise<void> => {
  const branchId = cart.branchId.value
  if (!branchId) {
    return
  }
  dateTouched.value = true
  if (!isDeliveryDateValid(date.value)) {
    return
  }
  calculating.value = true
  failed.value = false
  try {
    await cart.flush()
    await cart.load(true)
    const startedAt = performance.now()
    const next = await flow.preview(branchId, options.value)
    trackTiming('CHECKOUT_PREVIEW', performance.now() - startedAt)
    preview.value = next
    refused.value = false
    selected.value = pickPlan(next, selected.value)
  }
  catch (error) {
    if (isApiError(error) && error.code === 'CART_EMPTY') {
      await backToCart()
      return
    }
    failed.value = true
    handle(error, { title: t('checkout.error.title') })
  }
  finally {
    calculating.value = false
    loading.value = false
  }
}

onMounted(async () => {
  try {
    await branches.load()
  }
  catch {
    // The calculation below reports the failure.
  }
  await calculate()
})

const submit = async (): Promise<void> => {
  dateTouched.value = true
  const branchId = cart.branchId.value
  const current = preview.value
  const plan = selected.value
  if (!canSubmit.value || !branchId || !current || !plan) {
    return
  }
  try {
    errorsAll.value = {}
    errorsBySupplier.value = {}
    const purchase = await flow.submit(branchId, {
      plan,
      options: current.options,
      fingerprint: current.fingerprint,
      desiredDeliveryDate: date.value,
      ...(branchAddress.value ? buildAddressBody(addresses.value, branchAddress.value, addressParts.value) : {}),
    })
    cart.reset()
    void cart.load(true).catch(() => undefined)
    trackFunnel('CHECKOUT_DONE')
    toast({ title: t('checkout.done.title'), description: t('checkout.done.text'), tone: 'success' })
    // `checkout=done` lets the purchase page offer the rating card once (D-40); it carries no personal data.
    await navigateTo({ path: `/purchases/${purchase.id}`, query: { checkout: 'done' } })
  }
  catch (raised) {
    const error = toApiError(raised)
    if (error.code === 'OFFERS_CHANGED') {
      // Nothing is recalculated behind the user's back: the banner asks for «Пересчитать».
      refused.value = true
      return
    }
    if (error.code === 'CART_HAS_UNAVAILABLE_LINES') {
      toast({ title: t('checkout.errors.unavailable'), tone: 'warn' })
      await cart.load(true).catch(() => undefined)
      await backToCart()
      return
    }
    if (error.code === 'CART_EMPTY') {
      toast({ title: t('checkout.errors.empty'), tone: 'warn' })
      await backToCart()
      return
    }
    if (error.code === 'PLAN_NOT_AVAILABLE') {
      toast({ title: t('checkout.errors.planGone'), tone: 'warn' })
      refused.value = true
      return
    }
    if (showAddressErrors(error)) {
      return
    }
    handle(error, { title: t('checkout.error.title') })
  }
}

/** D-39: a 400 on `deliveryAddress.*` / `supplierDeliveryAddresses[i].address.*` goes back to the form it belongs to. */
const showAddressErrors = (error: ReturnType<typeof toApiError>): boolean => {
  if (error.code !== 'VALIDATION_FAILED') {
    return false
  }
  const sentIds = branchAddress.value
    ? (buildAddressBody(addresses.value, branchAddress.value, addressParts.value).supplierDeliveryAddresses ?? []).map(item => item.supplierId)
    : []
  const all: Record<string, string> = {}
  const own: Record<string, Record<string, string>> = {}
  let first: AddressErrorTarget | null = null
  for (const item of error.problem?.errors ?? []) {
    const mapped = mapAddressError(item.field, sentIds)
    if (!mapped) {
      continue
    }
    first ??= mapped.target
    if (mapped.target.scope === 'ALL') {
      all[mapped.field] = item.message
    }
    else {
      own[mapped.target.supplierId] = { ...own[mapped.target.supplierId], [mapped.field]: item.message }
    }
  }
  if (!first) {
    return false
  }
  errorsAll.value = all
  errorsBySupplier.value = own
  toast({ title: t('checkout.address.invalid'), tone: 'warn' })
  if (first.scope === 'ALL') {
    addressSection.value?.openAll()
  }
  else {
    addressSection.value?.openSupplier(first.supplierId)
  }
  return true
}
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('checkout.title')"
      :description="$t('checkout.lead')"
      :back="{ to: '/cart', label: $t('checkout.back') }"
    />

    <div
      v-if="loading && !preview"
      class="flex flex-col gap-4"
      aria-busy="true"
    >
      <p
        class="sr-only"
        role="status"
      >
        {{ $t('common.loading') }}
      </p>
      <OSkeleton
        shape="block"
        height="12rem"
      />
      <OSkeleton
        shape="block"
        height="12rem"
      />
    </div>

    <OAlert
      v-else-if="failed && !preview"
      tone="error"
      :title="$t('checkout.error.title')"
    >
      {{ $t('checkout.error.text') }}
      <template #actions>
        <OButton
          size="sm"
          variant="secondary"
          icon-left="refresh"
          @click="calculate"
        >
          {{ $t('purchasePages.retry') }}
        </OButton>
      </template>
    </OAlert>

    <div
      v-else-if="preview"
      class="@container flex flex-col gap-6"
    >
      <OAlert
        v-if="stale"
        tone="warn"
        :title="$t('checkout.stale.title')"
        data-testid="stale-banner"
      >
        {{ $t(`checkout.stale.${stale}`) }}
        <template #actions>
          <OButton
            size="sm"
            icon-left="refresh"
            :disabled="Boolean(dateError)"
            @click="calculate"
          >
            {{ $t('checkout.conditions.recalculate') }}
          </OButton>
        </template>
      </OAlert>

      <OAlert
        v-if="blocked"
        tone="error"
        :title="$t('cart.unavailable.title')"
      >
        {{ $t('cart.unavailable.blocks') }}
        <template #actions>
          <OButton
            size="sm"
            variant="secondary"
            to="/cart"
          >
            {{ $t('checkout.back') }}
          </OButton>
        </template>
      </OAlert>

      <OCheckoutConditions
        v-model:alternatives="alternatives"
        v-model:overbuy="overbuy"
        v-model:date="date"
        :date-error="dateError"
        :stale="stale !== null"
        :recalculate="calculate"
        @blur="dateTouched = true"
      />

      <section
        class="flex flex-col gap-3"
        :aria-label="$t('checkout.plans')"
        :aria-busy="calculating"
        data-tour="checkout-plans"
      >
        <p
          v-if="calculating"
          class="text-sm text-muted"
          role="status"
        >
          {{ $t('checkout.calculating') }}
        </p>
        <OAlert
          v-if="noneFeasible"
          tone="error"
          :title="$t('checkout.noneFeasible.title')"
        >
          {{ $t('checkout.noneFeasible.text') }}
        </OAlert>
        <div class="grid items-start gap-3 @3xl:grid-cols-2">
          <OPlanCard
            v-for="plan in plans"
            :key="plan.kind"
            :plan="plan"
            :cart="cart.cart.value"
            :selected="selected === plan.kind"
            :recommended="preview.recommended === plan.kind"
            :disabled="stale !== null || calculating"
            @select="choosePlan(plan.kind)"
          />
        </div>
        <p
          v-if="dearerHidden"
          class="text-sm text-muted"
        >
          {{ $t('checkout.dearerHidden') }}
        </p>
      </section>

      <OCheckoutAddress
        v-if="chosen && chosen.feasible && branchAddress"
        ref="addressSection"
        v-model:addresses="addresses"
        :branch-address="branchAddress"
        :parts="addressParts"
        :errors-all="errorsAll"
        :errors-by-supplier="errorsBySupplier"
      />

      <OCartSummary
        v-if="chosen && chosen.feasible"
        :totals="chosen.totals"
        :deliveries-count="chosen.deliveriesCount"
        :unknown-deliveries="unknownDeliveries"
        :title="$t('checkout.summary')"
      >
        <template #action>
          <p
            v-if="!chosen.confirmed"
            class="text-xs text-ink"
          >
            {{ $t('checkout.plan.unconfirmed') }}
          </p>
          <p class="text-xs text-muted">
            {{ $t('checkout.notSent') }}
          </p>
          <p
            v-if="stale"
            class="text-xs font-semibold text-warn"
          >
            {{ $t('checkout.stale.disabled') }}
          </p>
          <OButton
            block
            size="lg"
            icon-left="check"
            :disabled="!canSubmit"
            data-tour="checkout-submit"
            @click="submit"
          >
            {{ $t('checkout.submit') }}
          </OButton>
        </template>
      </OCartSummary>
    </div>
  </div>
</template>
