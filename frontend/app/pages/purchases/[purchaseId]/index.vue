<script setup lang="ts">
import type { IconName } from '~/utils/icons'
import type { SubOrder, SubOrderEvent, SubOrderEventType, SubOrderLineV2 } from '~/utils/api-types-purchases'
import { toApiError } from '~/utils/api-client'
import { pluralForm } from '~/utils/catalog-view'
import { quantityText } from '~/utils/catalog-api'
import { formatDayMonth } from '~/utils/cart-view'
import { formatDate, formatDateTime, formatQuantity } from '~/utils/format'
import { lastMarkAt, lineTitle, REQUEST_STATUS_ORDER, toPurchaseLine, toSupplierPart, toViewStatus, confirmedOf } from '~/utils/purchase-model'
import { boughtQuantity, lineOverbuy } from '~/utils/purchase-view'

/**
 * Закупка (C-10, C-11, C-12; F-REQ-07, F-HIS-02, F-HIS-03, F-HIS-05). One task: see where every supplier
 * request stands and open the one that needs attention. Each supplier has its OWN status, and the
 * status is the user's mark — one confirmed supplier never makes the whole purchase confirmed.
 * Totals are those of the moment of calculation; when a supplier changed terms they are outdated.
 * Data: the real API (`GET …/purchases/{id}`); the purchase and its history are immutable.
 */
definePageMeta({ layout: 'cafe' })

const { t, locale } = useI18n()
useHead({ title: () => t('purchasePages.detail.title') })

const route = useRoute()
const session = useSession()
const { repeat, busy } = useRepeatPurchase()
const purchasesApi = usePurchasesApi()
const { toast } = useToast()
const { handle } = useErrorHandling()

const canEdit = computed(() => session.can('PURCHASES_EDIT'))
const purchaseId = computed(() => String(route.params.purchaseId))
const { data: purchase, error, pending, refresh } = usePurchase(() => purchaseId.value)

useTour('purchase', { ready: () => Boolean(purchase.value) && (purchase.value?.subOrders.length ?? 0) > 0 })

const apiError = computed(() => (error.value ? toApiError(error.value) : null))
// A purchase of another cafe looks exactly like a missing one (404).
const notFound = computed(() => apiError.value?.status === 404 || apiError.value?.status === 403)

const counts = computed(() => purchase.value?.statusCounts ?? null)
const progress = computed(() => (counts.value ? confirmedOf(counts.value) : { confirmed: 0, total: 0 }))
const visibleStatuses = computed(() => REQUEST_STATUS_ORDER.filter(status => (counts.value?.[status] ?? 0) > 0))
const recalc = computed(() => purchase.value?.needsRecalculation ?? false)
const parts = computed(() => purchase.value?.subOrders.map(toSupplierPart) ?? [])

const hasPrepared = computed(() => (counts.value?.PREPARED ?? 0) > 0)
const steps = computed(() => [
  { id: 'cart', label: t('cart.steps.cart') },
  { id: 'checkout', label: t('cart.steps.checkout') },
  { id: 'requests', label: t('cart.steps.requests') },
  { id: 'marks', label: t('cart.steps.marks') },
])

const dateText = (iso: string | null): string | null => (iso ? formatDate(`${iso}T12:00:00`) : null)

const addressText = (): string => {
  const address = purchase.value?.branch.address
  if (!address) {
    return ''
  }
  const unit = address.unit ? `, ${address.unit}` : ''
  return `${address.street}, ${address.building}${unit}`
}

const summaryItems = computed(() => {
  const current = purchase.value
  if (!current) {
    return []
  }
  return [
    { term: t('purchasePages.detail.summary.branch'), value: `${current.branch.name} · ${addressText()}`, hint: t('purchasePages.detail.summary.branchHint') },
    { term: t('purchasePages.detail.summary.date'), value: dateText(current.desiredDeliveryDate), hint: t('purchasePages.detail.summary.dateHint') },
    { term: t('purchasePages.detail.summary.plan'), value: t(`purchasePages.detail.summary.plans.${current.plan}`) },
    { term: t('purchasePages.detail.summary.createdBy'), value: `${current.createdBy.displayName}, ${formatDateTime(current.createdAt)}` },
  ]
})

/* ---------------------------------------------------------------- per request */

const linesText = (sub: SubOrder): string =>
  t(`purchasePages.detail.requests.lines.${pluralForm(sub.lines.length)}`, { count: sub.lines.length })
const questionsText = (sub: SubOrder): string =>
  t(`purchasePages.detail.requests.questions.${pluralForm(sub.openQuestions.length)}`, { count: sub.openQuestions.length })

const lineRows = (sub: SubOrder) => sub.lines.map((line) => {
  const view = toPurchaseLine(line)
  if (!view.legacy) {
    // D-33: «Название · бренд — 3 × Бутылка 1,5 л»; D-35 snapshots add the need, the overbuy and what the plan changed.
    const sale = line as SubOrderLineV2
    const overbuyText = sale.overbuy && sale.purchased
      ? (sale.need
          ? t('checkout.plan.overbuyLine', { purchased: quantityText(sale.purchased), need: quantityText(sale.need), extra: quantityText(sale.overbuy) })
          : t('checkout.plan.overbuyLineNoNeed', { purchased: quantityText(sale.purchased), extra: quantityText(sale.overbuy) }))
      : null
    return {
      id: line.id,
      name: lineTitle(view),
      packs: view.display ?? '',
      needed: sale.need ? t('purchasePages.request.lines.needed', { quantity: quantityText(sale.need) }) : null,
      overbuy: overbuyText,
      change: sale.change ? t(`checkout.change.${sale.change}`) : null,
    }
  }
  const overbuy = lineOverbuy(view)
  return {
    id: line.id,
    name: view.product,
    packs: t('purchase.option.packs', { packs: view.packs, pack: view.packLabel, quantity: formatQuantity(boughtQuantity(view), view.unit) }),
    needed: t('purchasePages.request.lines.needed', { quantity: formatQuantity(view.needed, view.unit) }),
    overbuy: overbuy ? t('purchase.overbuy.label', { quantity: formatQuantity(overbuy.quantity, overbuy.unit) }) : null,
    change: null,
  }
})

/* ---------------------------------------------------------------- timeline of all requests */

const eventIcons: Record<SubOrderEventType, IconName> = {
  CREATED: 'clipboard',
  TEXT_EDITED: 'copy',
  MARKED_SENT: 'check',
  MARKED_CONFIRMED: 'checkcircle',
  MARKED_CHANGED: 'refresh',
  MARKED_DECLINED: 'x',
}

type TimelineEntry = { event: SubOrderEvent, supplier: string, subOrderId: string }

const timeline = computed<TimelineEntry[]>(() =>
  (purchase.value?.subOrders ?? [])
    .flatMap(sub => sub.events.map(event => ({ event, supplier: sub.supplier.name, subOrderId: sub.id })))
    .sort((a, b) => b.event.at.localeCompare(a.event.at)))

// Promises are returned: <OButton> shows its loading state until they settle.
const doRepeat = async (): Promise<void> => {
  if (purchase.value) {
    await repeat(purchase.value.id)
  }
}

/* ---------------------------------------------------------------- saved carts (D-33) */

const saveOpen = ref(false)
const saveMode = computed(() => (purchase.value?.saved ? 'rename' : 'save'))
const initialTitle = computed(() =>
  purchase.value?.saved?.title ?? t('purchasePages.saved.defaultTitle', { date: formatDayMonth(purchase.value?.createdAt ?? new Date().toISOString(), locale.value) }))

const saveTitle = async (title: string): Promise<void> => {
  if (!purchase.value) {
    return
  }
  try {
    purchase.value = await purchasesApi.save(purchase.value.id, title)
    toast({ title: saveMode.value === 'rename' ? t('purchasePages.saved.renamed') : t('purchasePages.saved.savedDone'), tone: 'success' })
  }
  catch (raised) {
    handle(raised)
  }
}
const removeSaved = async (): Promise<void> => {
  if (!purchase.value) {
    return
  }
  try {
    purchase.value = await purchasesApi.unsave(purchase.value.id)
    toast({ title: t('purchasePages.saved.removed'), tone: 'success' })
  }
  catch (raised) {
    handle(raised)
  }
}
</script>

<template>
  <div>
    <OPageHeader
      :title="purchase ? t('purchasePages.detail.heading', { date: formatDate(purchase.createdAt) }) : t('purchasePages.detail.notFound.title')"
      :eyebrow="purchase ? purchase.branch.name : undefined"
      :description="purchase ? t('purchasePages.detail.description') : undefined"
      :back="{ to: '/purchases', label: t('purchasePages.detail.back') }"
    >
      <template
        v-if="purchase && canEdit"
        #actions
      >
        <div class="flex flex-wrap items-center gap-2">
          <!-- on a phone «Повторить» lives in the sticky mobile bar; save / rename stay reachable here -->
          <OButton
            class="max-md:hidden"
            variant="secondary"
            icon-left="repeat"
            :disabled="busy"
            @click="doRepeat"
          >
            {{ t('purchasePages.repeat.button') }}
          </OButton>
          <OButton
            v-if="!purchase.saved"
            variant="secondary"
            icon-left="bookmark"
            @click="saveOpen = true"
          >
            {{ t('purchasePages.saved.save') }}
          </OButton>
          <template v-else>
            <OBadge
              tone="info"
              icon="bookmark"
            >
              {{ t('purchasePages.saved.badgeNamed', { title: purchase.saved.title }) }}
            </OBadge>
            <OButton
              variant="ghost"
              @click="saveOpen = true"
            >
              {{ t('purchasePages.saved.rename') }}
            </OButton>
            <OButton
              variant="ghost"
              @click="removeSaved"
            >
              {{ t('purchasePages.saved.remove') }}
            </OButton>
          </template>
        </div>
      </template>

      <OStepper
        v-if="purchase"
        :steps="steps"
        :current="hasPrepared ? 'requests' : 'marks'"
      />
    </OPageHeader>

    <!-- loading -->
    <div
      v-if="pending && !purchase && !apiError"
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
        height="12rem"
      />
      <OSkeleton
        shape="block"
        height="9rem"
      />
    </div>

    <!-- not found -->
    <OEmptyState
      v-else-if="notFound"
      kind="nothing-found"
      :title="t('purchasePages.detail.notFound.title')"
      :description="t('purchasePages.detail.notFound.text')"
    >
      <template #actions>
        <OButton to="/purchases">
          {{ t('purchasePages.detail.notFound.action') }}
        </OButton>
      </template>
    </OEmptyState>

    <!-- error -->
    <OAlert
      v-else-if="apiError || !purchase"
      tone="error"
      :title="t('purchasePages.detail.error.title')"
    >
      {{ t('purchasePages.detail.error.text') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="refresh()"
        >
          {{ t('purchasePages.retry') }}
        </OButton>
      </template>
    </OAlert>

    <!-- empty: no request was prepared -->
    <OEmptyState
      v-else-if="purchase.subOrders.length === 0"
      kind="no-data"
      icon="clipboard"
      :title="t('purchasePages.detail.empty.title')"
      :description="t('purchasePages.detail.empty.text')"
    />

    <div
      v-else
      class="flex flex-col gap-6"
    >
      <!-- D-40: right after checkout (the flag is set by the checkout page); the card keeps its own once-per-14-days rule -->
      <OCheckoutRating
        v-if="route.query.checkout === 'done'"
        :purchase-id="purchase.id"
      />

      <OAlert
        v-if="!canEdit"
        tone="info"
      >
        {{ t('purchasePages.detail.readOnly') }}
      </OAlert>

      <OAlert
        v-if="recalc"
        tone="warn"
        icon="refresh"
        :title="t('purchasePages.detail.recalc.title')"
      >
        {{ t('purchasePages.detail.recalc.text') }}
      </OAlert>

      <div class="grid grid-cols-[minmax(0,1fr)] gap-6 @3xl:grid-cols-[minmax(0,1fr)_minmax(0,22rem)] @3xl:items-start">
        <div class="flex min-w-0 flex-col gap-6">
          <!-- status counts -->
          <OCard
            as="section"
            aria-labelledby="purchase-status-title"
          >
            <h2
              id="purchase-status-title"
              class="font-display text-lg font-semibold text-ink"
            >
              {{ t('purchasePages.detail.status.title') }}
            </h2>
            <p class="text-sm font-semibold text-ink">
              {{ t('purchasePages.detail.status.confirmedOf', { confirmed: progress.confirmed, total: progress.total }) }}
            </p>
            <ul class="flex flex-wrap gap-x-6 gap-y-3">
              <li
                v-for="status in visibleStatuses"
                :key="status"
                class="flex items-center gap-2"
              >
                <span class="font-display text-xl font-semibold text-ink tabular-nums">{{ counts?.[status] }}</span>
                <ODataStatus
                  kind="request"
                  :value="toViewStatus(status)"
                />
              </li>
            </ul>
            <p class="text-xs leading-relaxed text-muted">
              {{ t('purchasePages.detail.status.note') }}
            </p>
          </OCard>

          <!-- requests -->
          <section
            class="flex flex-col gap-4"
            data-tour="requests"
            aria-labelledby="purchase-requests-title"
          >
            <div>
              <h2
                id="purchase-requests-title"
                class="font-display text-lg font-semibold text-ink"
              >
                {{ t('purchasePages.detail.requests.title') }}
              </h2>
              <p class="mt-1 text-sm text-muted">
                {{ t('purchasePages.detail.requests.hint') }}
              </p>
            </div>
            <ul class="flex flex-col gap-4">
              <li
                v-for="sub in purchase.subOrders"
                :key="sub.id"
              >
                <OCard
                  as="article"
                  :aria-labelledby="`req-${sub.id}`"
                >
                  <template #header>
                    <h3
                      :id="`req-${sub.id}`"
                      class="font-display text-base font-semibold wrap-break-word text-ink"
                    >
                      {{ sub.supplier.name }}
                    </h3>
                    <ODataStatus
                      kind="request"
                      :value="toViewStatus(sub.status)"
                    />
                  </template>

                  <div class="flex flex-col gap-2 text-sm">
                    <p class="flex flex-wrap items-baseline gap-x-2 text-muted">
                      {{ linesText(sub) }}
                      <span class="text-ink">
                        <template v-if="sub.total">{{ t('purchasePages.detail.requests.total') }}:</template>
                        <template v-else>{{ t('money.knownTotal') }}:</template>
                      </span>
                      <OPrice
                        :value="toMoneyValue(sub.total ?? sub.goodsTotal)"
                        size="sm"
                        :unknown-label="t('money.unknownPrice')"
                      />
                    </p>
                    <OFulfillment :sub="sub" />
                    <ul class="flex flex-col gap-1.5">
                      <li
                        v-for="row in lineRows(sub)"
                        :key="row.id"
                        class="rounded-field bg-canvas px-3 py-2"
                      >
                        <p class="font-medium wrap-break-word text-ink">
                          {{ row.name }}
                        </p>
                        <p class="text-xs text-muted">
                          {{ row.packs }}<template v-if="row.needed">
                            · {{ row.needed }}
                          </template>
                        </p>
                        <p
                          v-if="row.change"
                          class="mt-1"
                        >
                          <OBadge
                            tone="info"
                            size="sm"
                          >
                            {{ row.change }}
                          </OBadge>
                        </p>
                        <p
                          v-if="row.overbuy"
                          class="mt-1"
                        >
                          <OBadge
                            tone="warn"
                            icon="package"
                            size="sm"
                          >
                            {{ row.overbuy }}
                          </OBadge>
                        </p>
                      </li>
                    </ul>
                    <p class="flex flex-wrap items-center gap-2">
                      <OBadge
                        v-if="!sub.total"
                        tone="warn"
                        icon="circlealert"
                        size="sm"
                      >
                        {{ t('money.unconfirmedTotal') }}
                      </OBadge>
                      <OBadge
                        v-if="sub.openQuestions.length > 0"
                        tone="warn"
                        icon="question"
                        size="sm"
                      >
                        {{ questionsText(sub) }}
                      </OBadge>
                      <OBadge
                        v-if="sub.termsChanged"
                        tone="warn"
                        icon="refresh"
                        size="sm"
                      >
                        {{ t('purchasePages.detail.requests.termsChanged') }}
                      </OBadge>
                    </p>
                    <ul
                      v-if="sub.openQuestions.length > 0"
                      class="list-disc pl-5 text-xs leading-relaxed text-muted"
                    >
                      <li
                        v-for="question in sub.openQuestions"
                        :key="question"
                      >
                        {{ question }}
                      </li>
                    </ul>
                    <p
                      v-if="lastMarkAt(sub.events)"
                      class="flex items-start gap-1.5 text-xs leading-relaxed text-muted"
                    >
                      <OIcon
                        name="user"
                        :size="14"
                        class="mt-0.5 shrink-0"
                      />
                      {{ t('purchasePages.detail.requests.markedAt', { date: formatDateTime(lastMarkAt(sub.events)!) }) }}
                    </p>
                    <p
                      v-else
                      class="text-xs leading-relaxed text-muted"
                    >
                      {{ t('purchasePages.detail.requests.notSent') }}
                    </p>
                  </div>

                  <template #footer>
                    <OButton
                      :to="`/purchases/${purchase.id}/requests/${sub.id}`"
                      :variant="sub.status === 'PREPARED' && canEdit ? 'primary' : 'secondary'"
                      icon-right="arrow"
                    >
                      {{ sub.status === 'PREPARED' && canEdit ? t('purchasePages.detail.requests.check') : t('purchasePages.detail.requests.open') }}
                    </OButton>
                  </template>
                </OCard>
              </li>
            </ul>
            <p class="text-xs leading-relaxed text-muted">
              {{ t('purchasePages.detail.requests.repeatHint') }}
            </p>
          </section>

          <!-- timeline of the purchase: every entry is the user's own mark or edit -->
          <OCard
            as="section"
            aria-labelledby="purchase-timeline-title"
          >
            <h2
              id="purchase-timeline-title"
              class="font-display text-lg font-semibold text-ink"
            >
              {{ t('purchasePages.detail.timeline.title') }}
            </h2>
            <ol class="flex flex-col gap-4">
              <li
                v-for="entry in timeline"
                :key="entry.event.id"
                class="flex gap-3"
              >
                <span
                  class="mt-0.5 grid size-8 shrink-0 place-items-center rounded-control bg-mint text-action"
                  aria-hidden="true"
                >
                  <OIcon
                    :name="eventIcons[entry.event.type]"
                    :size="16"
                  />
                </span>
                <div class="flex min-w-0 flex-1 flex-col gap-0.5">
                  <p class="text-sm font-semibold wrap-break-word text-ink">
                    {{ entry.supplier }}: {{ t(`purchasePages.request.timeline.type.${entry.event.type.toLowerCase()}`) }}
                  </p>
                  <p class="text-xs text-muted">
                    <time :datetime="entry.event.at">{{ formatDateTime(entry.event.at) }}</time>
                    · {{ entry.event.by.displayName }}
                    <template v-if="entry.event.markedByUser && entry.event.type.startsWith('MARKED_')">
                      · {{ t('purchasePages.request.timeline.byUser') }}
                    </template>
                  </p>
                </div>
              </li>
            </ol>
            <p class="text-xs leading-relaxed text-muted">
              {{ t('purchasePages.request.timeline.note') }}
            </p>
          </OCard>
        </div>

        <aside
          class="flex min-w-0 flex-col gap-4"
          :aria-label="t('purchasePages.detail.aside')"
        >
          <OBasketSummary
            :parts="parts"
            :purchase-status="recalc ? 'recalculation_required' : 'calculated'"
            :snapshot="purchase.plan !== 'LEGACY'"
            :title="t('purchasePages.detail.totals')"
          />
          <OCard
            as="section"
            aria-labelledby="purchase-summary-title"
          >
            <h2
              id="purchase-summary-title"
              class="font-display text-base font-semibold text-ink"
            >
              {{ t('purchasePages.detail.summary.title') }}
            </h2>
            <ODescriptionList
              layout="stacked"
              :items="summaryItems"
              :unknown-text="t('purchasePages.detail.summary.unknown')"
            />
            <OPrivacyNote variant="request" />
          </OCard>
        </aside>
      </div>
    </div>

    <OSaveCartDialog
      v-model:open="saveOpen"
      :mode="saveMode"
      :initial-title="initialTitle"
      :submit="saveTitle"
    />

    <OMobileAction v-if="purchase && canEdit && purchase.subOrders.length > 0">
      <OButton
        block
        variant="secondary"
        icon-left="repeat"
        :disabled="busy"
        @click="doRepeat"
      >
        {{ t('purchasePages.repeat.button') }}
      </OButton>
    </OMobileAction>
  </div>
</template>
