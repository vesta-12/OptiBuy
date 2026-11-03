<script setup lang="ts">
import { useDemoCart } from '~/mocks/cart'
import {
  REQUEST_STATUS_ORDER,
  needsRecalculation,
  startDraftFromPurchase,
  statusCounts,
  subOrderTotals,
  usePurchases,
  type DemoSubOrder,
} from '~/mocks/procurement'
import { useDemoSession } from '~/mocks/session'
import { useDemoViewState } from '~/mocks/state'
import { pluralForm } from '~/utils/catalog-view'
import { formatDate, formatDateTime } from '~/utils/format'

/**
 * Закупка (C-10, C-11, C-12; F-REQ-07, F-HIS-02, F-HIS-03). One task: see where every supplier
 * request stands and open the one that needs attention. Each supplier has its OWN status, and the
 * status is the user's mark — one confirmed supplier never makes the whole purchase confirmed.
 * Totals are those of the moment of calculation; when a supplier changed terms they are outdated.
 * MOCKUP: data comes from `~/mocks/procurement`.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
useHead({ title: () => t('purchasePages.detail.title') })

const route = useRoute()
const router = useRouter()
const { toast } = useToast()
const session = useDemoSession()
const viewState = useDemoViewState()
const cartApi = useDemoCart()
const purchasesApi = usePurchases()

const canEdit = computed(() => session.can('PURCHASES_EDIT'))
const purchase = computed(() => purchasesApi.byId(String(route.params.purchaseId)))

const counts = computed(() => (purchase.value ? statusCounts(purchase.value) : null))
const visibleStatuses = computed(() => REQUEST_STATUS_ORDER.filter(status => (counts.value?.[status] ?? 0) > 0))
const confirmedCount = computed(() => counts.value?.confirmed_by_user ?? 0)
const requestsTotal = computed(() => purchase.value?.subOrders.length ?? 0)
const recalc = computed(() => (purchase.value ? needsRecalculation(purchase.value) : false))
const parts = computed(() => purchase.value?.subOrders.map(sub => sub.part) ?? [])

const hasPrepared = computed(() => (counts.value?.prepared ?? 0) > 0)
const steps = computed(() => [
  { id: 'need', label: t('cart.steps.need') },
  { id: 'compare', label: t('cart.steps.compare') },
  { id: 'requests', label: t('cart.steps.requests') },
  { id: 'marks', label: t('cart.steps.marks') },
])

const dateText = (iso: string | null): string | null => (iso ? formatDate(`${iso}T12:00:00`) : null)

const summaryItems = computed(() => {
  const current = purchase.value
  if (!current) {
    return []
  }
  const variantName = [
    t('purchasePages.detail.summary.variantName', { name: current.variant.name }),
    current.variant.strategy ? t(`purchase.strategy.${current.variant.strategy}`) : null,
    current.variant.preliminary ? t('purchasePages.detail.summary.preliminary') : null,
  ].filter(Boolean).join(' · ')
  return [
    { term: t('purchasePages.detail.summary.branch'), value: `${current.branch.name} · ${current.branch.address}`, hint: t('purchasePages.detail.summary.branchHint') },
    { term: t('purchasePages.detail.summary.date'), value: dateText(current.desiredDeliveryDate), hint: t('purchasePages.detail.summary.dateHint') },
    { term: t('purchasePages.detail.summary.variant'), value: variantName },
    { term: t('purchasePages.detail.summary.calculated'), value: formatDateTime(current.calculatedAt), hint: t('purchasePages.detail.summary.calculatedHint') },
    { term: t('purchasePages.detail.summary.createdBy'), value: `${current.createdBy}, ${formatDateTime(current.createdAt)}` },
  ]
})

/* ---------------------------------------------------------------- per request */

const lastMarkAt = (sub: DemoSubOrder): string | null => {
  const marks = sub.events.filter(event => event.type.startsWith('marked_'))
  return marks.at(-1)?.at ?? null
}

const requestTotals = (sub: DemoSubOrder) => subOrderTotals(sub)
const linesText = (sub: DemoSubOrder): string =>
  t(`purchasePages.detail.requests.lines.${pluralForm(sub.part.lines.length)}`, { count: sub.part.lines.length })
const questionsText = (sub: DemoSubOrder): string =>
  t(`purchasePages.detail.requests.questions.${pluralForm(sub.openQuestions.length)}`, { count: sub.openQuestions.length })

/* ---------------------------------------------------------------- repeat / revise → NEW draft */

const repeat = () => {
  if (!purchase.value) {
    return
  }
  startDraftFromPurchase(cartApi, purchase.value, t('purchasePages.repeat.title', { title: purchase.value.title }))
  toast({ title: t('purchasePages.repeat.done'), description: t('purchasePages.repeat.doneHint'), tone: 'success' })
  router.push(`/carts/${cartApi.cart.value.id}`)
}

const revise = () => {
  if (!purchase.value) {
    return
  }
  startDraftFromPurchase(cartApi, purchase.value, t('purchasePages.revise.title', { title: purchase.value.title }))
  toast({ title: t('purchasePages.revise.done'), description: t('purchasePages.revise.doneHint'), tone: 'success' })
  router.push(`/carts/${cartApi.cart.value.id}`)
}

const retry = () => router.replace({ query: { ...route.query, state: undefined } })
</script>

<template>
  <div>
    <OPageHeader
      :title="purchase ? purchase.title : t('purchasePages.detail.notFound.title')"
      :eyebrow="purchase ? formatDate(purchase.createdAt) : undefined"
      :description="purchase ? t('purchasePages.detail.description') : undefined"
      :back="{ to: '/purchases', label: t('purchasePages.detail.back') }"
    >
      <template
        v-if="purchase && canEdit"
        #actions
      >
        <div class="flex flex-wrap items-center gap-2 max-md:hidden">
          <OButton
            variant="secondary"
            icon-left="repeat"
            @click="repeat"
          >
            {{ t('purchasePages.repeat.button') }}
          </OButton>
          <OButton
            v-if="recalc"
            icon-left="refresh"
            @click="revise"
          >
            {{ t('purchasePages.revise.button') }}
          </OButton>
        </div>
      </template>

      <OStepper
        v-if="purchase"
        :steps="steps"
        :current="hasPrepared ? 'requests' : 'marks'"
      />
    </OPageHeader>

    <!-- not found: a purchase of another cafe looks exactly like a missing one -->
    <OEmptyState
      v-if="!purchase"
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
        height="12rem"
      />
      <OSkeleton
        shape="block"
        height="9rem"
      />
    </div>

    <!-- error -->
    <OAlert
      v-else-if="viewState === 'error'"
      tone="error"
      :title="t('purchasePages.detail.error.title')"
    >
      {{ t('purchasePages.detail.error.text') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="retry"
        >
          {{ t('purchasePages.retry') }}
        </OButton>
      </template>
    </OAlert>

    <!-- empty: no request was prepared -->
    <OEmptyState
      v-else-if="viewState === 'empty' || purchase.subOrders.length === 0"
      kind="no-data"
      icon="clipboard"
      :title="t('purchasePages.detail.empty.title')"
      :description="t('purchasePages.detail.empty.text')"
    />

    <div
      v-else
      class="flex flex-col gap-6"
    >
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
        <template
          v-if="canEdit"
          #actions
        >
          <OButton
            size="sm"
            icon-left="refresh"
            @click="revise"
          >
            {{ t('purchasePages.revise.button') }}
          </OButton>
        </template>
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
              {{ t('purchasePages.detail.status.confirmedOf', { confirmed: confirmedCount, total: requestsTotal }) }}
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
                  :value="status"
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
                      {{ sub.part.supplierName }}
                    </h3>
                    <ODataStatus
                      kind="request"
                      :value="sub.status"
                    />
                  </template>

                  <div class="flex flex-col gap-2 text-sm">
                    <p class="flex flex-wrap items-baseline gap-x-2 text-muted">
                      {{ linesText(sub) }}
                      <span class="text-ink">
                        <template v-if="requestTotals(sub).total.confirmed">{{ t('purchasePages.detail.requests.total') }}:</template>
                        <template v-else>{{ t('money.knownTotal') }}:</template>
                      </span>
                      <OPrice
                        :value="requestTotals(sub).total.amount"
                        size="sm"
                        :unknown-label="t('money.unknownPrice')"
                      />
                    </p>
                    <p class="flex flex-wrap items-center gap-2">
                      <OBadge
                        v-if="!requestTotals(sub).total.confirmed"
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
                    <p
                      v-if="lastMarkAt(sub)"
                      class="flex items-start gap-1.5 text-xs leading-relaxed text-muted"
                    >
                      <OIcon
                        name="user"
                        :size="14"
                        class="mt-0.5 shrink-0"
                      />
                      {{ t('purchasePages.detail.requests.markedAt', { date: formatDateTime(lastMarkAt(sub)!) }) }}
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
                      :variant="sub.status === 'prepared' && canEdit ? 'primary' : 'secondary'"
                      icon-right="arrow"
                    >
                      {{ sub.status === 'prepared' && canEdit ? t('purchasePages.detail.requests.check') : t('purchasePages.detail.requests.open') }}
                    </OButton>
                  </template>
                </OCard>
              </li>
            </ul>
            <p class="text-xs leading-relaxed text-muted">
              {{ t('purchasePages.detail.requests.repeatHint') }}
            </p>
          </section>
        </div>

        <aside
          class="flex min-w-0 flex-col gap-4"
          :aria-label="t('purchasePages.detail.aside')"
        >
          <OBasketSummary
            :parts="parts"
            :purchase-status="recalc ? 'recalculation_required' : 'calculated'"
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

    <OMobileAction v-if="purchase && canEdit && viewState === 'ready' && purchase.subOrders.length > 0">
      <OButton
        v-if="recalc"
        block
        icon-left="refresh"
        @click="revise"
      >
        {{ t('purchasePages.revise.button') }}
      </OButton>
      <OButton
        v-else
        block
        variant="secondary"
        icon-left="repeat"
        @click="repeat"
      >
        {{ t('purchasePages.repeat.button') }}
      </OButton>
    </OMobileAction>
  </div>
</template>
