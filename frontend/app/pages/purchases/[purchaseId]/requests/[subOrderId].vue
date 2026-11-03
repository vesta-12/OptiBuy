<script setup lang="ts">
import { useClipboard } from '@vueuse/core'
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import { useDemoCart } from '~/mocks/cart'
import {
  ALLOWED_MARKS,
  DEMO_CAFE_NAME,
  currentDeliveryDate,
  currentPart,
  startDraftFromPurchase,
  usePurchases,
  type MarkType,
  type SubOrderEvent,
  type SubOrderEventType,
  type TermsView,
} from '~/mocks/procurement'
import { useDemoSession } from '~/mocks/session'
import { useDemoViewState } from '~/mocks/state'
import type { IconName } from '~/utils/icons'
import { formatDate, formatDateTime, formatMoney, formatQuantity, type MoneyValue } from '~/utils/format'
import { boughtQuantity, channelLinks, lineCost, lineOverbuy, summarizeParts, type DeliveryCost, type PurchaseLine } from '~/utils/purchase-view'

/**
 * Запрос поставщику (C-10, C-11; T-02, T-04; F-REQ-03…06). One task: send the request to ONE
 * supplier yourself and mark what happened. The text holds only this supplier's lines — never
 * competitors' prices. Opening WhatsApp, a call or a mail draft does NOT change the status:
 * only the user's own marks do, and each mark is labelled «отмечено вами». When the supplier changes
 * terms, the old ones stay in the history, the new ones are entered, and the purchase needs a
 * recalculation; the public price list of the supplier is untouched.
 * MOCKUP: data and marks live in `~/mocks/procurement` (in-memory); nothing is sent anywhere.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
useHead({ title: () => t('purchasePages.request.title') })

const route = useRoute()
const router = useRouter()
const { toast } = useToast()
const session = useDemoSession()
const viewState = useDemoViewState()
const cartApi = useDemoCart()
const purchasesApi = usePurchases()
const { copy } = useClipboard({ legacy: true })

const canEdit = computed(() => session.can('PURCHASES_EDIT'))
const purchaseId = computed(() => String(route.params.purchaseId))
const subId = computed(() => String(route.params.subOrderId))
const purchase = computed(() => purchasesApi.byId(purchaseId.value))
const sub = computed(() => purchase.value?.subOrders.find(item => item.id === subId.value))

const nowPart = computed(() => (sub.value ? currentPart(sub.value) : null))
const nowDate = computed(() => (purchase.value && sub.value ? currentDeliveryDate(purchase.value, sub.value) : null))
const allowed = computed<MarkType[]>(() => (sub.value ? ALLOWED_MARKS[sub.value.status] : []))
const userMarked = computed(() => sub.value !== undefined && sub.value.status !== 'prepared')

const dateText = (iso: string | null): string => (iso ? formatDate(`${iso}T12:00:00`) : t('purchasePages.request.terms.dateUnknown'))
const priceText = (value: MoneyValue | null): string => formatMoney(value) ?? t('money.unknownPrice')
const deliveryText = (delivery: DeliveryCost): string => {
  if (delivery.status === 'known') {
    return formatMoney(delivery.amount) ?? t('money.unknownDelivery')
  }
  return delivery.status === 'free_confirmed' ? t('purchase.delivery.free') : t('money.unknownDelivery')
}

/* ---------------------------------------------------------------- request text */

const textDraft = ref(sub.value?.requestText ?? '')
watch(() => sub.value?.requestText, (value) => {
  textDraft.value = value ?? ''
})

const subject = computed(() => t('purchasePages.request.subject', { cafe: DEMO_CAFE_NAME }))
const links = computed(() => (sub.value ? channelLinks(sub.value.channels, textDraft.value, subject.value) : {}))
const hasChannels = computed(() => Object.keys(links.value).length > 0)

const commitText = () => {
  if (!sub.value || !canEdit.value || textDraft.value === sub.value.requestText) {
    return
  }
  purchasesApi.setRequestText(purchaseId.value, subId.value, textDraft.value, session.me.value.displayName)
  toast({ title: t('purchasePages.request.text.saved'), tone: 'info' })
}

const copyText = async () => {
  try {
    await copy(textDraft.value)
    toast({ title: t('common.copied'), description: t('purchasePages.request.text.copiedHint'), tone: 'success' })
  }
  catch {
    toast({ title: t('purchase.request.copyFailed'), description: t('purchase.request.copyFailedHint'), tone: 'error' })
  }
}

const resetOpen = ref(false)
const resetText = () => {
  purchasesApi.resetRequestText(purchaseId.value, subId.value)
  resetOpen.value = false
  toast({ title: t('purchasePages.request.text.resetDone'), tone: 'info' })
}

/* ---------------------------------------------------------------- lines */

type LineRow = { line: PurchaseLine, now: PurchaseLine, changed: boolean }

const rows = computed<LineRow[]>(() => {
  if (!sub.value || !nowPart.value) {
    return []
  }
  return sub.value.part.lines.map((line, index) => {
    const now = nowPart.value!.lines[index] ?? line
    return { line, now, changed: formatMoney(now.packPrice) !== formatMoney(line.packPrice) }
  })
})

const overbuyText = (line: PurchaseLine): string | null => {
  const item = lineOverbuy(line)
  if (!item) {
    return null
  }
  const cost = formatMoney(item.cost)
  return cost
    ? t('purchase.overbuy.withCost', { quantity: formatQuantity(item.quantity, item.unit), cost })
    : t('purchase.overbuy.label', { quantity: formatQuantity(item.quantity, item.unit) })
}

/* ---------------------------------------------------------------- terms: calculation vs now (T-04) */

const termsBlocks = computed(() => {
  if (!sub.value || !nowPart.value || !purchase.value) {
    return []
  }
  const blocks = [{ key: 'calc', part: sub.value.part, date: purchase.value.desiredDeliveryDate }]
  if (sub.value.termsChanged) {
    blocks.push({ key: 'now', part: nowPart.value, date: nowDate.value })
  }
  return blocks.map(block => ({ ...block, totals: summarizeParts([block.part]) }))
})

const minimumText = computed(() => {
  const minimum = sub.value?.minimumOrder
  if (!minimum) {
    return null
  }
  return formatMoney(minimum.amount) ?? t('purchasePages.request.terms.minUnknown')
})

/* ---------------------------------------------------------------- marks (the user's own, C-11) */

const markType = ref<MarkType | null>(null)
const markComment = ref('')
const markOpen = computed({
  get: () => markType.value !== null,
  set: (open) => {
    if (!open) {
      markType.value = null
    }
  },
})

const termsOpen = ref(false)

const startMark = (type: MarkType) => {
  if (type === 'changed') {
    termsOpen.value = true
    return
  }
  markComment.value = ''
  markType.value = type
}

const markLabel = (type: MarkType): string => {
  if (type === 'confirmed' && sub.value?.status === 'changed_by_user') {
    return t('purchasePages.request.marks.action.confirmedNew')
  }
  if (type === 'changed' && sub.value?.status !== 'awaiting_confirmation') {
    return t('purchasePages.request.marks.action.changedAgain')
  }
  return t(`purchasePages.request.marks.action.${type}`)
}

const markIcons: Record<MarkType, IconName> = { sent: 'check', confirmed: 'checkcircle', changed: 'refresh', declined: 'x' }
const markVariants = { sent: 'primary', confirmed: 'tonal', changed: 'secondary', declined: 'danger' } as const

const submitMark = () => {
  const type = markType.value
  if (!type) {
    return
  }
  const result = purchasesApi.mark(purchaseId.value, subId.value, { type, comment: markComment.value, by: session.me.value.displayName })
  markType.value = null
  if (!result.ok) {
    toast({ title: t('purchasePages.request.marks.invalid'), tone: 'error' })
    return
  }
  toast({ title: t(`purchasePages.request.marks.done.${type}`), description: t('purchasePages.request.marks.doneHint'), tone: 'success' })
}

/* ---------------------------------------------------------------- changed terms form (T-04) */

const kzt = (amount: number): MoneyValue => ({ amount: String(amount), currency: 'KZT' })
const lineCount = sub.value?.part.lines.length ?? 0
const priceKey = (index: number): string => `price${index}`

const deliveryKindOptions = computed(() => [
  { value: 'same', label: t('purchasePages.request.terms.form.delivery.same') },
  { value: 'amount', label: t('purchasePages.request.terms.form.delivery.amount') },
  { value: 'free', label: t('purchasePages.request.terms.form.delivery.free') },
  { value: 'unknown', label: t('purchasePages.request.terms.form.delivery.unknown') },
])

const priceShape = Object.fromEntries(Array.from({ length: lineCount }, (_, index) => [
  priceKey(index),
  z.number().nullable().refine(value => value === null || value > 0, t('purchasePages.request.terms.form.errors.price')),
]))

const termsSchema = z.object({
  ...priceShape,
  deliveryKind: z.enum(['same', 'amount', 'free', 'unknown']),
  deliveryAmount: z.number().nullable(),
  deliveryDate: z.string(),
  comment: z.string().max(500, t('purchasePages.request.terms.form.errors.comment')),
}).superRefine((value, ctx) => {
  const values = value as Record<string, unknown>
  if (value.deliveryKind === 'amount' && (value.deliveryAmount === null || value.deliveryAmount <= 0)) {
    ctx.addIssue({ code: 'custom', path: ['deliveryAmount'], message: t('purchasePages.request.terms.form.errors.deliveryAmount') })
  }
  const anyPrice = Array.from({ length: lineCount }, (_, index) => values[priceKey(index)]).some(price => typeof price === 'number')
  if (!anyPrice && value.deliveryKind === 'same' && value.deliveryDate === '') {
    ctx.addIssue({ code: 'custom', path: ['deliveryKind'], message: t('purchasePages.request.terms.form.errors.nothing') })
  }
})

const termsDefaults: Record<string, unknown> = {
  ...Object.fromEntries(Array.from({ length: lineCount }, (_, index) => [priceKey(index), null])),
  deliveryKind: 'same',
  deliveryAmount: null,
  deliveryDate: '',
  comment: '',
}

const termsForm = useForm({
  defaultValues: termsDefaults,
  validators: { onBlur: termsSchema, onSubmit: termsSchema },
  // Pressing the button on an incomplete form is how the user sees every remaining error.
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    if (!sub.value) {
      return
    }
    const newTerms: TermsView = {}
    const prices = sub.value.part.lines.flatMap((line, index) => {
      const price = value[priceKey(index)]
      return typeof price === 'number' ? [{ lineId: line.id, product: line.product, packPrice: kzt(price) }] : []
    })
    if (prices.length > 0) {
      newTerms.prices = prices
    }
    const kind = value.deliveryKind as string
    if (kind === 'amount' && typeof value.deliveryAmount === 'number') {
      newTerms.delivery = { status: 'known', amount: kzt(value.deliveryAmount) }
    }
    else if (kind === 'free') {
      newTerms.delivery = { status: 'free_confirmed' }
    }
    else if (kind === 'unknown') {
      newTerms.delivery = { status: 'needs_clarification' }
    }
    if (typeof value.deliveryDate === 'string' && value.deliveryDate !== '') {
      newTerms.deliveryDate = value.deliveryDate
    }
    const result = purchasesApi.mark(purchaseId.value, subId.value, {
      type: 'changed',
      comment: String(value.comment ?? ''),
      newTerms,
      by: session.me.value.displayName,
    })
    termsOpen.value = false
    if (!result.ok) {
      toast({ title: t('purchasePages.request.marks.invalid'), tone: 'error' })
      return
    }
    toast({ title: t('purchasePages.request.terms.form.saved'), description: t('purchasePages.request.terms.form.savedHint'), tone: 'success' })
  },
})
const termsDeliveryKind = useSelector(termsForm.store, state => state.values.deliveryKind as string)

watch(termsOpen, (open) => {
  if (!open) {
    termsForm.reset()
  }
})

/* ---------------------------------------------------------------- timeline */

const eventIcons: Record<SubOrderEventType, IconName> = {
  created: 'clipboard',
  text_edited: 'copy',
  marked_sent: 'check',
  marked_confirmed: 'checkcircle',
  marked_changed: 'refresh',
  marked_declined: 'x',
}

const isMark = (event: SubOrderEvent): boolean => event.type.startsWith('marked_')
const timeline = computed(() => (sub.value ? sub.value.events.toReversed() : []))

type TermsChange = { id: string, label: string, before: string | null, after: string }

const termsChanges = (event: SubOrderEvent): TermsChange[] => {
  const changes: TermsChange[] = []
  const next = event.newTerms
  if (!next) {
    return changes
  }
  const previous = event.previousTerms
  if (next.delivery) {
    changes.push({
      id: 'delivery',
      label: t('purchasePages.request.timeline.delivery'),
      before: previous?.delivery ? deliveryText(previous.delivery) : null,
      after: deliveryText(next.delivery),
    })
  }
  next.prices?.forEach((price) => {
    const before = previous?.prices?.find(item => item.lineId === price.lineId)
    changes.push({
      id: `price-${price.lineId}`,
      label: t('purchasePages.request.timeline.price', { product: price.product }),
      before: before ? priceText(before.packPrice) : null,
      after: priceText(price.packPrice),
    })
  })
  if ('deliveryDate' in next) {
    changes.push({
      id: 'date',
      label: t('purchasePages.request.timeline.date'),
      before: previous && 'deliveryDate' in previous ? dateText(previous.deliveryDate ?? null) : null,
      after: dateText(next.deliveryDate ?? null),
    })
  }
  return changes
}

/* ---------------------------------------------------------------- misc */

const revise = () => {
  if (!purchase.value) {
    return
  }
  startDraftFromPurchase(cartApi, purchase.value, t('purchasePages.revise.title', { title: purchase.value.title }))
  toast({ title: t('purchasePages.revise.done'), description: t('purchasePages.revise.doneHint'), tone: 'success' })
  router.push(`/carts/${cartApi.cart.value.id}`)
}

const goToMarks = () => {
  const section = document.getElementById('request-marks')
  section?.scrollIntoView({ block: 'start' })
  section?.focus()
}

/** The one primary action on a phone: the next step of this request. */
const mobileAction = computed(() => {
  if (!sub.value || !canEdit.value || viewState.value !== 'ready') {
    return null
  }
  if (sub.value.status === 'prepared') {
    return { label: t('purchasePages.request.text.copy'), icon: 'copy' as IconName, run: copyText }
  }
  return allowed.value.length > 0 ? { label: t('purchasePages.request.marks.toMarks'), icon: 'check' as IconName, run: goToMarks } : null
})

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
      :title="sub ? t('purchasePages.request.heading', { supplier: sub.part.supplierName }) : t('purchasePages.request.notFound.title')"
      :eyebrow="purchase?.title"
      :description="sub ? t('purchasePages.request.description') : undefined"
      :back="{ to: purchase ? `/purchases/${purchase.id}` : '/purchases', label: purchase ? t('purchasePages.request.back') : t('purchasePages.detail.back') }"
    >
      <div
        v-if="sub"
        class="flex flex-col gap-4"
      >
        <p class="flex flex-wrap items-center gap-x-3 gap-y-2 text-sm">
          <ODataStatus
            kind="request"
            :value="sub.status"
          />
          <span
            v-if="userMarked"
            class="inline-flex items-center gap-1.5 text-muted"
          >
            <OIcon
              name="user"
              :size="14"
              class="shrink-0"
            />
            {{ t('purchasePages.request.markedByYou') }}
          </span>
        </p>
        <OStepper
          :steps="steps"
          :current="sub.status === 'prepared' ? 'requests' : 'marks'"
        />
      </div>
    </OPageHeader>

    <OEmptyState
      v-if="!purchase || !sub"
      kind="nothing-found"
      :title="t('purchasePages.request.notFound.title')"
      :description="t('purchasePages.request.notFound.text')"
    >
      <template #actions>
        <OButton :to="purchase ? `/purchases/${purchase.id}` : '/purchases'">
          {{ purchase ? t('purchasePages.request.back') : t('purchasePages.detail.notFound.action') }}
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
        height="10rem"
      />
      <OSkeleton
        shape="block"
        height="14rem"
      />
      <OSkeleton
        shape="block"
        height="8rem"
      />
    </div>

    <!-- error -->
    <OAlert
      v-else-if="viewState === 'error'"
      tone="error"
      :title="t('purchasePages.request.error.title')"
    >
      {{ t('purchasePages.request.error.text') }}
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

    <!-- empty -->
    <OEmptyState
      v-else-if="viewState === 'empty'"
      kind="no-data"
      icon="clipboard"
      :title="t('purchasePages.request.empty.title')"
      :description="t('purchasePages.request.empty.text')"
    />

    <div
      v-else
      class="flex flex-col gap-6"
    >
      <OAlert
        v-if="!canEdit"
        tone="info"
      >
        {{ t('purchasePages.request.readOnly') }}
      </OAlert>

      <OAlert
        v-if="sub.termsChanged"
        tone="warn"
        icon="refresh"
        :title="t('purchasePages.request.recalc.title')"
      >
        {{ t('purchasePages.request.recalc.text') }}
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
          <!-- lines of THIS supplier only -->
          <OCard
            as="section"
            aria-labelledby="request-lines-title"
          >
            <template #header>
              <div class="min-w-0">
                <h2
                  id="request-lines-title"
                  class="font-display text-lg font-semibold text-ink"
                >
                  {{ t('purchasePages.request.lines.title') }}
                </h2>
                <p class="mt-1 text-sm text-muted">
                  {{ t('purchasePages.request.lines.hint', { supplier: sub.part.supplierName }) }}
                </p>
              </div>
            </template>
            <ul class="flex flex-col gap-3">
              <li
                v-for="row in rows"
                :key="row.line.id"
                class="flex flex-col gap-1.5 rounded-field bg-canvas p-3"
              >
                <p class="font-medium wrap-break-word text-ink">
                  {{ row.line.product }}
                </p>
                <p class="text-xs text-muted">
                  {{ t('purchase.option.packs', { packs: row.line.packs, pack: row.line.packLabel, quantity: formatQuantity(boughtQuantity(row.line), row.line.unit) }) }}
                  · {{ t('purchasePages.request.lines.needed', { quantity: formatQuantity(row.line.needed, row.line.unit) }) }}
                </p>
                <p
                  v-if="overbuyText(row.line)"
                >
                  <OBadge
                    tone="warn"
                    icon="package"
                    size="sm"
                  >
                    {{ overbuyText(row.line) }}
                  </OBadge>
                </p>
                <p class="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1 text-sm">
                  <span class="flex flex-wrap items-baseline gap-x-2">
                    <OPrice
                      :value="row.now.packPrice"
                      basis="pack"
                      size="sm"
                    />
                    <span
                      v-if="row.changed"
                      class="text-xs text-muted"
                    >{{ t('purchasePages.request.lines.was', { price: priceText(row.line.packPrice) }) }}</span>
                  </span>
                  <span class="text-xs text-muted">
                    {{ t('purchase.option.lineCost') }}:
                    <span
                      v-if="formatMoney(lineCost(row.now))"
                      class="font-semibold text-ink tabular-nums"
                    >{{ formatMoney(lineCost(row.now)) }}</span>
                    <template v-else>{{ t('common.unknown') }}</template>
                  </span>
                </p>
              </li>
            </ul>
            <OPrivacyNote variant="request">
              {{ t('purchasePages.request.lines.privacy') }}
            </OPrivacyNote>
          </OCard>

          <!-- what is still unknown (T-02) -->
          <OAlert
            v-if="sub.openQuestions.length > 0"
            tone="warn"
            :title="t('purchasePages.request.questions.title')"
          >
            <p>{{ t('purchasePages.request.questions.text') }}</p>
            <ul class="mt-2 flex list-disc flex-col gap-1 pl-5">
              <li
                v-for="question in sub.openQuestions"
                :key="question"
              >
                {{ question }}
              </li>
            </ul>
          </OAlert>

          <!-- text + channels -->
          <OCard
            as="section"
            aria-labelledby="request-text-title"
          >
            <template #header>
              <div class="min-w-0">
                <h2
                  id="request-text-title"
                  class="font-display text-lg font-semibold text-ink"
                >
                  {{ t('purchasePages.request.text.title') }}
                </h2>
                <p class="mt-1 text-sm text-muted">
                  {{ t('purchasePages.request.text.hint') }}
                </p>
              </div>
              <OBadge
                v-if="sub.requestTextEdited"
                tone="info"
                icon="check"
              >
                {{ t('purchasePages.request.text.edited') }}
              </OBadge>
            </template>

            <OTextarea
              v-model="textDraft"
              :label="t('purchase.request.textLabel')"
              :rows="11"
              :readonly="!canEdit"
              @blur="commitText"
            />

            <div class="flex flex-wrap items-center gap-2">
              <OButton
                variant="secondary"
                icon-left="copy"
                :disabled="textDraft.trim() === ''"
                @click="copyText"
              >
                {{ t('purchasePages.request.text.copy') }}
              </OButton>
              <template v-if="canEdit">
                <OButton
                  v-if="links.whatsapp"
                  :href="links.whatsapp"
                  target="_blank"
                  rel="noopener noreferrer"
                  variant="secondary"
                  icon-left="external"
                >
                  {{ t('purchase.request.whatsapp') }}<span class="sr-only"> {{ t('purchase.request.newTab') }}</span>
                </OButton>
                <OButton
                  v-if="links.phone"
                  :href="links.phone"
                  target="_blank"
                  rel="noopener noreferrer"
                  variant="secondary"
                  icon-left="phone"
                >
                  {{ t('purchase.request.phone') }}<span class="sr-only"> {{ t('purchase.request.newTab') }}</span>
                </OButton>
                <OButton
                  v-if="links.email"
                  :href="links.email"
                  target="_blank"
                  rel="noopener noreferrer"
                  variant="secondary"
                  icon-left="mail"
                >
                  {{ t('purchase.request.email') }}<span class="sr-only"> {{ t('purchase.request.newTab') }}</span>
                </OButton>
              </template>
              <OButton
                v-if="canEdit"
                variant="ghost"
                :disabled="textDraft === sub.generatedText"
                @click="sub.requestTextEdited ? (resetOpen = true) : (textDraft = sub.generatedText)"
              >
                {{ t('purchasePages.request.text.reset') }}
              </OButton>
            </div>

            <p class="text-xs leading-relaxed text-muted">
              <template v-if="hasChannels && canEdit">
                {{ t('purchasePages.request.text.channelHint') }}
              </template>
              <template v-else-if="!hasChannels">
                {{ t('purchase.request.noChannels') }}
              </template>
              {{ ' ' }}{{ t('purchase.request.noAutoSend') }}
            </p>
          </OCard>

          <!-- marks -->
          <OCard
            id="request-marks"
            as="section"
            tabindex="-1"
            variant="mint"
            aria-labelledby="request-marks-title"
          >
            <template #header>
              <div class="min-w-0">
                <h2
                  id="request-marks-title"
                  class="font-display text-lg font-semibold text-ink"
                >
                  {{ t('purchasePages.request.marks.title') }}
                </h2>
                <p class="mt-1 text-sm text-ink">
                  {{ t(`purchasePages.request.marks.hint.${sub.status}`) }}
                </p>
              </div>
              <ODataStatus
                kind="request"
                :value="sub.status"
              />
            </template>

            <div
              v-if="canEdit && allowed.length > 0"
              role="group"
              :aria-label="t('purchasePages.request.marks.title')"
              class="flex flex-wrap gap-2"
            >
              <OButton
                v-for="type in allowed"
                :key="type"
                :variant="markVariants[type]"
                :icon-left="markIcons[type]"
                @click="startMark(type)"
              >
                {{ markLabel(type) }}
              </OButton>
            </div>
            <p
              v-else-if="canEdit"
              class="text-sm text-muted"
            >
              {{ t('purchasePages.request.marks.final') }}
            </p>

            <p class="flex items-start gap-1.5 text-xs leading-relaxed text-muted">
              <OIcon
                name="user"
                :size="14"
                class="mt-0.5 shrink-0"
              />
              {{ t('purchasePages.request.marks.note') }}
            </p>
          </OCard>
        </div>

        <aside
          class="flex min-w-0 flex-col gap-6"
          :aria-label="t('purchasePages.request.aside')"
        >
          <!-- terms -->
          <OCard
            as="section"
            aria-labelledby="request-terms-title"
          >
            <h2
              id="request-terms-title"
              class="font-display text-lg font-semibold text-ink"
            >
              {{ t('purchasePages.request.terms.title') }}
            </h2>
            <ul class="flex flex-col gap-4">
              <li
                v-for="block in termsBlocks"
                :key="block.key"
                class="flex flex-col gap-2"
              >
                <h3
                  v-if="termsBlocks.length > 1"
                  class="text-xs font-semibold tracking-wide text-muted uppercase"
                >
                  {{ t(`purchasePages.request.terms.${block.key}`) }}
                </h3>
                <dl class="flex flex-col divide-y divide-line text-sm">
                  <div class="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1 py-2 first:pt-0">
                    <dt class="text-muted">
                      {{ t('purchasePages.request.terms.goods') }}
                    </dt>
                    <dd>
                      <OPrice
                        :value="block.totals.goods"
                        size="sm"
                      />
                    </dd>
                  </div>
                  <div class="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1 py-2">
                    <dt class="text-muted">
                      {{ t('purchasePages.request.terms.delivery') }}
                    </dt>
                    <dd class="text-right">
                      <ODataStatus
                        v-if="block.part.delivery.status !== 'known'"
                        kind="delivery"
                        :value="block.part.delivery.status"
                        size="sm"
                      />
                      <OPrice
                        v-else
                        :value="block.part.delivery.amount"
                        size="sm"
                      />
                    </dd>
                  </div>
                  <div class="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1 py-2">
                    <dt class="text-muted">
                      {{ t('purchasePages.request.terms.date') }}
                    </dt>
                    <dd class="text-ink">
                      {{ dateText(block.date) }}
                    </dd>
                  </div>
                  <div class="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1 pt-2">
                    <dt class="text-muted">
                      {{ block.totals.total.confirmed ? t('purchasePages.request.terms.total') : t('money.knownTotal') }}
                    </dt>
                    <dd class="flex flex-wrap items-center justify-end gap-2">
                      <OPrice
                        :value="block.totals.total.amount"
                        size="sm"
                      />
                      <OBadge
                        v-if="!block.totals.total.confirmed"
                        tone="warn"
                        icon="circlealert"
                        size="sm"
                      >
                        {{ t('money.unconfirmedTotal') }}
                      </OBadge>
                    </dd>
                  </div>
                </dl>
              </li>
            </ul>
            <p class="text-xs leading-relaxed text-muted">
              {{ t('purchasePages.request.terms.minimum', { amount: minimumText ?? '' }) }}
              <template v-if="sub.minimumOrder.met === 'no'">
                {{ ' ' }}{{ t('purchasePages.request.terms.minNotMet') }}
              </template>
            </p>
            <p
              v-if="sub.termsChanged"
              class="text-xs leading-relaxed text-muted"
            >
              {{ t('purchasePages.request.terms.publicPrice') }}
            </p>
          </OCard>

          <!-- timeline -->
          <OCard
            as="section"
            aria-labelledby="request-timeline-title"
          >
            <h2
              id="request-timeline-title"
              class="font-display text-lg font-semibold text-ink"
            >
              {{ t('purchasePages.request.timeline.title') }}
            </h2>
            <ol class="flex flex-col gap-4">
              <li
                v-for="event in timeline"
                :key="event.id"
                class="flex gap-3"
              >
                <span
                  class="mt-0.5 grid size-8 shrink-0 place-items-center rounded-control bg-mint text-action"
                  aria-hidden="true"
                >
                  <OIcon
                    :name="eventIcons[event.type]"
                    :size="16"
                  />
                </span>
                <div class="flex min-w-0 flex-1 flex-col gap-1">
                  <p class="text-sm font-semibold text-ink">
                    {{ t(`purchasePages.request.timeline.type.${event.type}`) }}
                  </p>
                  <p class="text-xs text-muted">
                    <time :datetime="event.at">{{ formatDateTime(event.at) }}</time>
                    · {{ event.by }}
                    <template v-if="isMark(event)">
                      · {{ t('purchasePages.request.timeline.byUser') }}
                    </template>
                  </p>
                  <p
                    v-if="event.comment"
                    class="rounded-field bg-canvas px-3 py-2 text-sm wrap-break-word text-ink"
                  >
                    {{ event.comment }}
                  </p>
                  <ul
                    v-if="event.type === 'marked_changed' && termsChanges(event).length > 0"
                    class="flex flex-col gap-1.5 rounded-field bg-warn-bg px-3 py-2 text-sm"
                  >
                    <li
                      v-for="change in termsChanges(event)"
                      :key="change.id"
                      class="flex flex-col gap-0.5"
                    >
                      <span class="text-xs text-muted">{{ change.label }}</span>
                      <span class="text-ink">
                        <template v-if="change.before">
                          <span class="text-muted line-through">{{ change.before }}</span>
                          <span class="sr-only">{{ t('purchasePages.request.timeline.became') }}</span>
                          <OIcon
                            name="arrow"
                            :size="14"
                            class="mx-1 inline text-muted"
                          />
                        </template>
                        <span class="font-semibold">{{ change.after }}</span>
                      </span>
                    </li>
                  </ul>
                </div>
              </li>
            </ol>
            <p class="text-xs leading-relaxed text-muted">
              {{ t('purchasePages.request.timeline.note') }}
            </p>
          </OCard>
        </aside>
      </div>
    </div>

    <OMobileAction v-if="mobileAction">
      <OButton
        block
        :icon-left="mobileAction.icon"
        @click="mobileAction.run"
      >
        {{ mobileAction.label }}
      </OButton>
    </OMobileAction>

    <!-- mark: sent / confirmed / declined -->
    <ODialog
      v-model:open="markOpen"
      :title="markType ? t(`purchasePages.request.markDialog.${markType}.title`) : ''"
      :description="markType ? t(`purchasePages.request.markDialog.${markType}.text`, { supplier: sub?.part.supplierName ?? '' }) : undefined"
    >
      <div class="pb-1">
        <OTextarea
          v-model="markComment"
          :label="t('purchasePages.request.markDialog.comment')"
          :hint="t('purchasePages.request.markDialog.commentHint')"
          :rows="3"
          :maxlength="500"
        />
      </div>
      <template #footer>
        <OButton
          variant="ghost"
          @click="markType = null"
        >
          {{ t('cart.cancel') }}
        </OButton>
        <OButton
          :variant="markType === 'declined' ? 'danger' : 'primary'"
          :icon-left="markType ? markIcons[markType] : undefined"
          @click="submitMark"
        >
          {{ markType ? t(`purchasePages.request.markDialog.${markType}.confirm`) : '' }}
        </OButton>
      </template>
    </ODialog>

    <!-- reset edited text -->
    <ODialog
      v-model:open="resetOpen"
      :title="t('purchasePages.request.text.resetTitle')"
      :description="t('purchasePages.request.text.resetText')"
      size="sm"
    >
      <template #footer>
        <OButton
          variant="ghost"
          @click="resetOpen = false"
        >
          {{ t('cart.cancel') }}
        </OButton>
        <OButton
          variant="danger"
          @click="resetText"
        >
          {{ t('purchasePages.request.text.resetConfirm') }}
        </OButton>
      </template>
    </ODialog>

    <!-- mark: changed terms (T-04) -->
    <OSheet
      v-model:open="termsOpen"
      :title="t('purchasePages.request.terms.form.title')"
      :description="t('purchasePages.request.terms.form.description')"
    >
      <OForm :form="termsForm">
        <fieldset
          v-if="sub && sub.part.lines.length > 0"
          class="flex min-w-0 flex-col gap-4"
        >
          <legend class="mb-2 text-sm font-semibold text-ink">
            {{ t('purchasePages.request.terms.form.prices') }}
          </legend>
          <OFormInput
            v-for="(line, index) in sub.part.lines"
            :key="line.id"
            :name="priceKey(index)"
            type="number"
            :min="0"
            inputmode="decimal"
            suffix="₸"
            :label="t('purchasePages.request.terms.form.price', { product: line.product, pack: line.packLabel })"
            :hint="t('purchasePages.request.terms.form.priceHint', { price: priceText(nowPart?.lines[index]?.packPrice ?? null) })"
          />
        </fieldset>

        <OFormSelect
          name="deliveryKind"
          :options="deliveryKindOptions"
          :label="t('purchasePages.request.terms.form.delivery.label')"
          :hint="t('purchasePages.request.terms.form.delivery.hint', { delivery: nowPart ? deliveryText(nowPart.delivery) : '' })"
        />
        <OFormInput
          v-if="termsDeliveryKind === 'amount'"
          name="deliveryAmount"
          type="number"
          :min="0"
          inputmode="decimal"
          suffix="₸"
          :label="t('purchasePages.request.terms.form.deliveryAmount')"
          required
        />
        <OFormInput
          name="deliveryDate"
          type="date"
          :label="t('purchasePages.request.terms.form.date')"
          :hint="t('purchasePages.request.terms.form.dateHint', { date: dateText(nowDate) })"
        />
        <OFormTextarea
          name="comment"
          :label="t('purchasePages.request.terms.form.comment')"
          :hint="t('purchasePages.request.terms.form.commentHint')"
          :rows="3"
        />

        <OPrivacyNote variant="request">
          {{ t('purchasePages.request.terms.form.note') }}
        </OPrivacyNote>

        <div class="flex flex-col-reverse gap-2 pb-1 sm:flex-row sm:justify-end">
          <OButton
            variant="ghost"
            @click="termsOpen = false"
          >
            {{ t('cart.cancel') }}
          </OButton>
          <OFormSubmit>{{ t('purchasePages.request.terms.form.submit') }}</OFormSubmit>
        </div>
      </OForm>
    </OSheet>
  </div>
</template>
