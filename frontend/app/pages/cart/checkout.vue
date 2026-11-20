<script setup lang="ts">
import { isApiError, toApiError } from '~/utils/api-client'
import type { CheckoutPlan, CheckoutPreview, PlanKind } from '~/utils/api-types-procurement'
import { defaultDeliveryDate, isDeliveryDateValid, minDeliveryDate, planByKind } from '~/utils/cart-view'

/**
 * Оформление заказа (D-33, F-CRT-04, F-REQ-01): the preview offers «Как в корзине» and, when the server
 * finds one, «Меньше доставок» (lines moved to the same product with the same sale unit at another
 * supplier). The user chooses a plan and the desired delivery date; checkout prepares one request text per
 * supplier and sends NOTHING. If the offers changed meanwhile the preview is rebuilt and the user is told.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
const cart = useCart()
const branches = useBranches()
const flow = useCheckoutFlow()
const { toast } = useToast()
const { handle } = useErrorHandling()

useHead({ title: () => t('checkout.meta.title') })
useTour('checkout', { ready: () => preview.value !== null && !blocked.value })

const preview = shallowRef<CheckoutPreview | null>(null)
const loading = ref(true)
const failed = ref(false)
const changedNotice = ref(false)
const selected = ref<PlanKind>('AS_IS')
const date = ref(defaultDeliveryDate())
const dateTouched = ref(false)

const dateError = computed(() =>
  dateTouched.value && !isDeliveryDateValid(date.value) ? t('checkout.date.invalid') : undefined)

const plans = computed<CheckoutPlan[]>(() => preview.value?.plans ?? [])
const blocked = computed(() => (preview.value?.blockedOfferIds.length ?? 0) > 0)
const chosen = computed(() => planByKind(preview.value, selected.value))
const unknownDeliveries = computed(() => chosen.value?.parts.filter(part => part.delivery.kind === 'UNKNOWN').length ?? 0)
const canSubmit = computed(() => chosen.value !== null && !blocked.value && isDeliveryDateValid(date.value) && cart.canEdit.value)

const backToCart = async (): Promise<void> => {
  await navigateTo('/cart')
}

const loadPreview = async (): Promise<void> => {
  const branchId = cart.branchId.value
  if (!branchId) {
    return
  }
  loading.value = true
  failed.value = false
  try {
    await cart.flush()
    await cart.load(true)
    const next = await flow.preview(branchId)
    preview.value = next
    if (!planByKind(next, selected.value)) {
      selected.value = 'AS_IS'
    }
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
    loading.value = false
  }
}

onMounted(async () => {
  try {
    await branches.load()
  }
  catch {
    // The preview below reports the failure.
  }
  await loadPreview()
})

const submit = async (): Promise<void> => {
  dateTouched.value = true
  const branchId = cart.branchId.value
  const current = preview.value
  if (!canSubmit.value || !branchId || !current) {
    return
  }
  try {
    const purchase = await flow.submit(branchId, { plan: selected.value, fingerprint: current.fingerprint, desiredDeliveryDate: date.value })
    cart.reset()
    void cart.load(true).catch(() => undefined)
    toast({ title: t('checkout.done.title'), description: t('checkout.done.text'), tone: 'success' })
    await navigateTo(`/purchases/${purchase.id}`)
  }
  catch (raised) {
    const error = toApiError(raised)
    if (error.code === 'OFFERS_CHANGED') {
      changedNotice.value = true
      await loadPreview()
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
      selected.value = 'AS_IS'
      await loadPreview()
      return
    }
    handle(error, { title: t('checkout.error.title') })
  }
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
          @click="loadPreview"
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
        v-if="changedNotice"
        tone="warn"
        :title="$t('checkout.changed.title')"
      >
        {{ $t('checkout.changed.text') }}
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

      <section
        class="flex flex-col gap-3"
        :aria-label="$t('checkout.plans')"
        data-tour="checkout-plans"
      >
        <OPlanCard
          v-for="plan in plans"
          :key="plan.kind"
          :plan="plan"
          :cart="cart.cart.value"
          :selected="selected === plan.kind"
          @select="selected = plan.kind"
        />
        <p
          v-if="plans.length === 1"
          class="text-sm text-muted"
        >
          {{ $t('checkout.plan.noFewer') }}
        </p>
      </section>

      <OCard
        as="section"
        aria-labelledby="checkout-date-title"
      >
        <h2
          id="checkout-date-title"
          class="font-display text-base font-semibold text-ink"
        >
          {{ $t('checkout.date.title') }}
        </h2>
        <OInput
          v-model="date"
          type="date"
          :min="minDeliveryDate()"
          :label="$t('checkout.date.label')"
          :hint="$t('checkout.date.hint')"
          :error="dateError"
          required
          class="max-w-xs"
          @blur="dateTouched = true"
        />
      </OCard>

      <OCartSummary
        v-if="chosen"
        :totals="chosen.totals"
        :deliveries-count="chosen.deliveriesCount"
        :unknown-deliveries="unknownDeliveries"
        :title="$t('checkout.summary')"
      >
        <template #action>
          <p class="text-xs text-muted">
            {{ $t('checkout.notSent') }}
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
