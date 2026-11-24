<script setup lang="ts">
import { useClipboard } from '@vueuse/core'
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import type { IconName } from '~/utils/icons'
import type { Availability } from '~/utils/api-types-catalog'
import type { MarkType, SubOrderEvent, SubOrderEventType } from '~/utils/api-types-purchases'
import { toApiError } from '~/utils/api-client'
import { formatDate, formatMoney, formatQuantity, type MoneyValue } from '~/utils/format'
import {
  allowedMarks,
  buildTermsChange,
  contactLinks,
  currentTerms,
  isEmptyTerms,
  isLegacyLine,
  markKey,
  toMinimumView,
  lineTitle,
  toPurchaseLine,
  toSupplierPart,
  toTermsView,
  toViewStatus,
  type AvailabilityChoice,
  type ChannelKind,
  type DeliveryKind,
  type MinimumKind,
} from '~/utils/purchase-model'
import { formatQuantityNumber, isValidQuantity, isWeightUnit, quantityRule } from '~/utils/quantity'
import { lineOverbuy, summarizeParts, type DeliveryCost, type PurchaseLine } from '~/utils/purchase-view'

/**
 * Запрос поставщику (C-10, C-11; T-02, T-04; F-REQ-03…06). One task: send the request to ONE
 * supplier yourself and mark what happened. The text holds only this supplier's lines — never
 * competitors' prices. Opening WhatsApp, a call or a mail draft does NOT change the status:
 * only the user's own marks do, and each mark is labelled «отмечено вами». When the supplier changes
 * terms, the old ones stay in the history, the new ones are entered, and the purchase needs a
 * recalculation; the public price list of the supplier is untouched.
 * Data: the real API; the channel links are built here from `contacts` and nothing is sent anywhere.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
useHead({ title: () => t('purchasePages.request.title') })

const route = useRoute()
const session = useSession()
const { toast } = useToast()
const { handle } = useErrorHandling()
const { copy } = useClipboard({ legacy: true })

const canEdit = computed(() => session.can('PURCHASES_EDIT'))
const purchaseId = computed(() => String(route.params.purchaseId))
const subId = computed(() => String(route.params.subOrderId))
const { data: purchase, error, pending, refresh, actions, apply } = usePurchase(() => purchaseId.value)

const apiError = computed(() => (error.value ? toApiError(error.value) : null))
const sub = computed(() => purchase.value?.subOrders.find(item => item.id === subId.value) ?? null)
const notFound = computed(() => apiError.value?.status === 404 || apiError.value?.status === 403 || (!!purchase.value && !sub.value))

const terms = computed(() => (sub.value && purchase.value ? currentTerms(sub.value, purchase.value.desiredDeliveryDate) : null))
const nowPart = computed(() => terms.value?.part ?? null)
const nowDate = computed(() => terms.value?.date ?? null)
const allowed = computed<MarkType[]>(() => (sub.value ? allowedMarks(sub.value.status) : []))
const viewStatus = computed(() => (sub.value ? toViewStatus(sub.value.status) : 'prepared'))
const userMarked = computed(() => sub.value !== null && sub.value.status !== 'PREPARED')

const dateText = (iso: string | null): string => (iso ? formatDate(`${iso}T12:00:00`) : t('purchasePages.request.terms.dateUnknown'))
const priceText = (value: MoneyValue | null): string => formatMoney(value) ?? t('money.unknownPrice')
const deliveryText = (delivery: DeliveryCost): string => {
  if (delivery.status === 'known') {
    return formatMoney(delivery.amount) ?? t('money.unknownDelivery')
  }
  if (delivery.status === 'pickup') {
    return t('purchase.delivery.pickup')
  }
  return delivery.status === 'free_confirmed' ? t('purchase.delivery.free') : t('money.unknownDelivery')
}

/* ---------------------------------------------------------------- request text */

const textDraft = ref('')
watch(() => sub.value?.requestText, (value) => {
  textDraft.value = value ?? ''
}, { immediate: true })

const subject = computed(() => t('purchasePages.request.subject', { cafe: session.activeMembership.value?.organizationName ?? '' }))
const links = computed(() => (sub.value ? contactLinks(sub.value.contacts, textDraft.value, subject.value) : []))
const hasChannels = computed(() => links.value.length > 0)

const channelIcons: Record<ChannelKind, IconName> = { whatsapp: 'external', phone: 'phone', email: 'mail', telegram: 'external' }

const saving = ref(false)

/** A refusal after which the purchase was re-read: tell the user why nothing changed. */
const explainRefusal = (reason: 'conflict' | 'invalid_transition'): void => {
  toast({
    title: t(reason === 'conflict' ? 'purchasePages.request.conflict.title' : 'purchasePages.request.marks.invalid'),
    description: t(reason === 'conflict' ? 'purchasePages.request.conflict.text' : 'purchasePages.request.marks.invalidHint'),
    tone: 'warn',
  })
}

const commitText = async (): Promise<void> => {
  const current = sub.value
  if (!current || !canEdit.value || saving.value || textDraft.value === current.requestText) {
    return
  }
  if (textDraft.value.trim() === '') {
    textDraft.value = current.requestText
    return
  }
  saving.value = true
  try {
    const result = await actions.editText(current, textDraft.value)
    if (result.ok) {
      apply(result.subOrder)
      toast({ title: t('purchasePages.request.text.saved'), tone: 'info' })
    }
    else {
      explainRefusal(result.reason)
    }
  }
  catch (raised) {
    handle(raised)
  }
  finally {
    saving.value = false
  }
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
const resetText = async (): Promise<void> => {
  const current = sub.value
  resetOpen.value = false
  if (!current) {
    return
  }
  try {
    const result = await actions.resetText(current)
    if (result.ok) {
      apply(result.subOrder)
      toast({ title: t('purchasePages.request.text.resetDone'), tone: 'info' })
    }
    else {
      explainRefusal(result.reason)
    }
  }
  catch (raised) {
    handle(raised)
  }
}

/** «Сбросить»: an edited text is restored from the server after a confirmation, an unsaved draft is just dropped. */
const startReset = (): void => {
  if (sub.value?.requestTextEdited) {
    resetOpen.value = true
  }
  else if (sub.value) {
    textDraft.value = sub.value.requestText
  }
}
const canReset = computed(() => !!sub.value && (sub.value.requestTextEdited || textDraft.value !== sub.value.requestText))

/* ---------------------------------------------------------------- lines */

type LineRow = { line: PurchaseLine, now: PurchaseLine, changed: boolean, availability: Availability | null }

const rows = computed<LineRow[]>(() => {
  if (!sub.value || !nowPart.value) {
    return []
  }
  return sub.value.lines.map((raw, index) => {
    const line = toPurchaseLine(raw)
    const now = nowPart.value!.lines[index] ?? line
    return {
      line,
      now,
      changed: formatMoney(now.packPrice) !== formatMoney(line.packPrice) || now.packs !== line.packs,
      availability: terms.value?.availability.get(raw.id) ?? null,
    }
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

const calcPart = computed(() => (sub.value ? toSupplierPart(sub.value) : null))

const termsBlocks = computed(() => {
  if (!sub.value || !nowPart.value || !calcPart.value || !purchase.value) {
    return []
  }
  const blocks = [{ key: 'calc', part: calcPart.value, date: purchase.value.desiredDeliveryDate }]
  if (sub.value.termsChanged) {
    blocks.push({ key: 'now', part: nowPart.value, date: nowDate.value })
  }
  return blocks.map(block => ({ ...block, totals: summarizeParts([block.part]) }))
})

const minimum = computed(() => (sub.value ? toMinimumView(sub.value.minimumOrder) : null))
const minimumText = computed(() => {
  if (!minimum.value) {
    return null
  }
  if (sub.value?.minimumOrder.rule.kind === 'NONE') {
    return t('purchasePages.request.terms.minNone')
  }
  return formatMoney(minimum.value.amount) ?? t('purchasePages.request.terms.minUnknown')
})

/* ---------------------------------------------------------------- marks (the user's own, C-11) */

const markType = ref<MarkType | null>(null)
const markComment = ref('')
const markBusy = ref(false)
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
  if (type === 'CHANGED') {
    termsOpen.value = true
    return
  }
  markComment.value = ''
  markType.value = type
}

const markLabel = (type: MarkType): string => {
  if (type === 'CONFIRMED' && sub.value?.status === 'CHANGED_BY_USER') {
    return t('purchasePages.request.marks.action.confirmedNew')
  }
  if (type === 'CHANGED' && sub.value?.status !== 'AWAITING_CONFIRMATION') {
    return t('purchasePages.request.marks.action.changedAgain')
  }
  return t(`purchasePages.request.marks.action.${markKey(type)}`)
}

const markIcons: Record<MarkType, IconName> = { SENT: 'check', CONFIRMED: 'checkcircle', CHANGED: 'refresh', DECLINED: 'x' }
const markVariants = { SENT: 'primary', CONFIRMED: 'tonal', CHANGED: 'secondary', DECLINED: 'danger' } as const

/** Sends one mark; the answer is the whole new request. A refusal re-reads the purchase and says why. */
const sendMark = async (type: MarkType, extra: { comment?: string, newTerms?: ReturnType<typeof buildTermsChange> }): Promise<boolean> => {
  const current = sub.value
  if (!current || markBusy.value) {
    return false
  }
  markBusy.value = true
  try {
    const result = await actions.mark(current, type, extra)
    if (!result.ok) {
      explainRefusal(result.reason)
      return false
    }
    apply(result.subOrder)
    trackFunnel('REQUEST_MARKED')
    toast({ title: t(`purchasePages.request.marks.done.${markKey(type)}`), description: t('purchasePages.request.marks.doneHint'), tone: 'success' })
    return true
  }
  catch (raised) {
    handle(raised)
    return false
  }
  finally {
    markBusy.value = false
  }
}

const submitMark = async (): Promise<void> => {
  const type = markType.value
  if (!type) {
    return
  }
  await sendMark(type, { comment: markComment.value })
  markType.value = null
}

/* ---------------------------------------------------------------- changed terms form (T-04) */

const lineCount = computed(() => sub.value?.lines.length ?? 0)
const priceKey = (index: number): string => `price${index}`
const packsKey = (index: number): string => `packs${index}`
const availabilityKey = (index: number): string => `availability${index}`

const deliveryKindOptions = computed(() => [
  { value: 'same', label: t('purchasePages.request.terms.form.delivery.same') },
  { value: 'amount', label: t('purchasePages.request.terms.form.delivery.amount') },
  { value: 'free', label: t('purchasePages.request.terms.form.delivery.free') },
  { value: 'unknown', label: t('purchasePages.request.terms.form.delivery.unknown') },
])
const availabilityOptions = computed(() => [
  { value: 'same', label: t('purchasePages.request.terms.form.availability.same') },
  { value: 'CONFIRMED', label: t('purchasePages.request.terms.form.availability.CONFIRMED') },
  { value: 'UNKNOWN', label: t('purchasePages.request.terms.form.availability.UNKNOWN') },
  { value: 'ABSENT', label: t('purchasePages.request.terms.form.availability.ABSENT') },
])
const minimumKindOptions = computed(() => [
  { value: 'same', label: t('purchasePages.request.terms.form.minimum.same') },
  { value: 'amount', label: t('purchasePages.request.terms.form.minimum.amount') },
  { value: 'none', label: t('purchasePages.request.terms.form.minimum.none') },
  { value: 'unknown', label: t('purchasePages.request.terms.form.minimum.unknown') },
])

const toFormValues = (values: Record<string, unknown>) => ({
  lines: (sub.value?.lines ?? []).map((line, index) => ({
    lineId: line.id,
    price: typeof values[priceKey(index)] === 'number' ? values[priceKey(index)] as number : null,
    packs: typeof values[packsKey(index)] === 'number' ? values[packsKey(index)] as number : null,
    // D-33 lines send `quantity` / `unitPrice`; legacy ones keep `packs` / `price`
    sale: !isLegacyLine(line),
    availability: String(values[availabilityKey(index)] ?? 'same') as AvailabilityChoice,
  })),
  deliveryKind: String(values.deliveryKind ?? 'same') as DeliveryKind,
  deliveryAmount: typeof values.deliveryAmount === 'number' ? values.deliveryAmount : null,
  deliveryDate: String(values.deliveryDate ?? ''),
  minimumKind: String(values.minimumKind ?? 'same') as MinimumKind,
  minimumAmount: typeof values.minimumAmount === 'number' ? values.minimumAmount : null,
})

// The fields depend on the number of lines of THIS request, so the schema is built from the loaded request.
const positive = (message: string) => z.number().nullable().refine(value => value === null || value > 0, message)

// D-33 lines: the quantity follows the sale unit (whole packs, or the step and minimum of a weighed offer).
const quantityShape = (index: number) => {
  const unit = rows.value[index]?.line.saleUnit
  if (!unit) {
    return positive(t('purchasePages.request.terms.form.errors.packs'))
  }
  const rule = quantityRule(unit)
  const message = unit.kind === 'PACK'
    ? t('purchasePages.request.terms.form.errors.packs')
    : t('purchasePages.request.terms.form.errors.quantity', { step: formatQuantityNumber(rule.step), min: formatQuantityNumber(rule.min), unit: unit.label })
  return z.number().nullable().refine(value => value === null || isValidQuantity(value, unit), message)
}

const termsSchema = computed(() => {
  const shape: Record<string, z.ZodType> = {}
  for (let index = 0; index < lineCount.value; index += 1) {
    shape[priceKey(index)] = positive(t('purchasePages.request.terms.form.errors.price'))
    shape[packsKey(index)] = quantityShape(index)
    shape[availabilityKey(index)] = z.string()
  }
  return z.object({
    ...shape,
    deliveryKind: z.enum(['same', 'amount', 'free', 'unknown']),
    deliveryAmount: z.number().nullable(),
    deliveryDate: z.string(),
    minimumKind: z.enum(['same', 'amount', 'none', 'unknown']),
    minimumAmount: z.number().nullable(),
    comment: z.string().max(500, t('purchasePages.request.terms.form.errors.comment')),
  }).superRefine((value, ctx) => {
    if (value.deliveryKind === 'amount' && (value.deliveryAmount === null || value.deliveryAmount <= 0)) {
      ctx.addIssue({ code: 'custom', path: ['deliveryAmount'], message: t('purchasePages.request.terms.form.errors.deliveryAmount') })
    }
    if (value.minimumKind === 'amount' && (value.minimumAmount === null || value.minimumAmount <= 0)) {
      ctx.addIssue({ code: 'custom', path: ['minimumAmount'], message: t('purchasePages.request.terms.form.errors.minimumAmount') })
    }
    if (isEmptyTerms(buildTermsChange(toFormValues(value as Record<string, unknown>)))) {
      ctx.addIssue({ code: 'custom', path: ['deliveryKind'], message: t('purchasePages.request.terms.form.errors.nothing') })
    }
  })
})

const termsDefaults = (): Record<string, unknown> => {
  const defaults: Record<string, unknown> = {
    deliveryKind: 'same',
    deliveryAmount: null,
    deliveryDate: '',
    minimumKind: 'same',
    minimumAmount: null,
    comment: '',
  }
  for (let index = 0; index < lineCount.value; index += 1) {
    defaults[priceKey(index)] = null
    defaults[packsKey(index)] = null
    defaults[availabilityKey(index)] = 'same'
  }
  return defaults
}

// The request is loaded after the form is created: the schema is read at validation time, from the loaded request.
const lazyTermsSchema = {
  '~standard': {
    version: 1 as const,
    vendor: 'optibuy',
    validate: (value: unknown) => termsSchema.value['~standard'].validate(value),
  },
}

const termsForm = useForm({
  defaultValues: termsDefaults(),
  validators: {
    onBlur: lazyTermsSchema,
    onSubmit: lazyTermsSchema,
  },
  // Pressing the button on an incomplete form is how the user sees every remaining error.
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => {
    const newTerms = buildTermsChange(toFormValues(value))
    const done = await sendMark('CHANGED', { comment: String(value.comment ?? ''), newTerms })
    termsOpen.value = false
    if (done) {
      toast({ title: t('purchasePages.request.terms.form.saved'), description: t('purchasePages.request.terms.form.savedHint'), tone: 'success' })
    }
  },
})
const termsDeliveryKind = useSelector(termsForm.store, state => state.values.deliveryKind as string)
const termsMinimumKind = useSelector(termsForm.store, state => state.values.minimumKind as string)

// Fresh defaults on every opening: the fields follow the lines of the loaded request.
watch(termsOpen, () => {
  termsForm.reset(termsDefaults())
})

/* ---------------------------------------------------------------- timeline */

const eventIcons: Record<SubOrderEventType, IconName> = {
  CREATED: 'clipboard',
  TEXT_EDITED: 'copy',
  MARKED_SENT: 'check',
  MARKED_CONFIRMED: 'checkcircle',
  MARKED_CHANGED: 'refresh',
  MARKED_DECLINED: 'x',
}

const isMark = (event: SubOrderEvent): boolean => event.type.startsWith('MARKED_')
const timeline = computed(() => (sub.value ? sub.value.events.toReversed() : []))

type TermsChangeRow = { id: string, label: string, before: string | null, after: string }

const availabilityText = (value: Availability): string => t(`purchasePages.request.terms.form.availability.${value}`)

const termsChanges = (event: SubOrderEvent): TermsChangeRow[] => {
  const changes: TermsChangeRow[] = []
  const lines = sub.value?.lines ?? []
  const next = toTermsView(event.newTerms, lines)
  if (!next) {
    return changes
  }
  const previous = toTermsView(event.previousTerms, lines)
  if (next.delivery) {
    changes.push({
      id: 'delivery',
      label: t('purchasePages.request.timeline.delivery'),
      before: previous?.delivery ? deliveryText(previous.delivery) : null,
      after: deliveryText(next.delivery),
    })
  }
  const isSaleLine = (lineId: string): boolean => {
    const line = lines.find(item => item.id === lineId)
    return !!line && !isLegacyLine(line)
  }
  next.prices?.forEach((price) => {
    const before = previous?.prices?.find(item => item.lineId === price.lineId)
    changes.push({
      id: `price-${price.lineId}`,
      label: t(isSaleLine(price.lineId) ? 'purchasePages.request.timeline.unitPrice' : 'purchasePages.request.timeline.price', { product: price.product }),
      before: before ? priceText(before.packPrice) : null,
      after: priceText(price.packPrice),
    })
  })
  next.quantities?.forEach((item) => {
    const before = previous?.quantities?.find(entry => entry.lineId === item.lineId)
    changes.push({
      id: `quantity-${item.lineId}`,
      label: t('purchasePages.request.timeline.quantity', { product: item.product }),
      before: before ? formatQuantityNumber(before.quantity) : null,
      after: formatQuantityNumber(item.quantity),
    })
  })
  next.packs?.forEach((item) => {
    const before = previous?.packs?.find(entry => entry.lineId === item.lineId)
    changes.push({
      id: `packs-${item.lineId}`,
      label: t('purchasePages.request.timeline.packs', { product: item.product }),
      before: before ? String(before.packs) : null,
      after: String(item.packs),
    })
  })
  next.availability?.forEach((item) => {
    const before = previous?.availability?.find(entry => entry.lineId === item.lineId)
    changes.push({
      id: `availability-${item.lineId}`,
      label: t('purchasePages.request.timeline.availability', { product: item.product }),
      before: before ? availabilityText(before.availability) : null,
      after: availabilityText(item.availability),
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
  if (next.minimum) {
    changes.push({
      id: 'minimum',
      label: t('purchasePages.request.timeline.minimum'),
      before: null,
      after: next.minimum.none ? t('purchasePages.request.terms.minNone') : (formatMoney(next.minimum.amount) ?? t('purchasePages.request.terms.minUnknown')),
    })
  }
  return changes
}

/* ---------------------------------------------------------------- misc */

const goToMarks = () => {
  const section = document.getElementById('request-marks')
  section?.scrollIntoView({ block: 'start' })
  section?.focus()
}

/** The one primary action on a phone: the next step of this request. */
const mobileAction = computed(() => {
  if (!sub.value || !canEdit.value) {
    return null
  }
  if (sub.value.status === 'PREPARED') {
    return { label: t('purchasePages.request.text.copy'), icon: 'copy' as IconName, run: copyText }
  }
  return allowed.value.length > 0 ? { label: t('purchasePages.request.marks.toMarks'), icon: 'check' as IconName, run: goToMarks } : null
})

const steps = computed(() => [
  { id: 'cart', label: t('cart.steps.cart') },
  { id: 'checkout', label: t('cart.steps.checkout') },
  { id: 'requests', label: t('cart.steps.requests') },
  { id: 'marks', label: t('cart.steps.marks') },
])
</script>

<template>
  <div>
    <OPageHeader
      :title="sub ? t('purchasePages.request.heading', { supplier: sub.supplier.name }) : t('purchasePages.request.notFound.title')"
      :eyebrow="purchase ? formatDate(purchase.createdAt) : undefined"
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
            :value="viewStatus"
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
          :current="sub.status === 'PREPARED' ? 'requests' : 'marks'"
        />
      </div>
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

    <!-- not found: a request of another cafe looks exactly like a missing one -->
    <OEmptyState
      v-else-if="notFound"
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

    <!-- error -->
    <OAlert
      v-else-if="apiError || !purchase || !sub"
      tone="error"
      :title="t('purchasePages.request.error.title')"
    >
      {{ t('purchasePages.request.error.text') }}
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
                  {{ t('purchasePages.request.lines.hint', { supplier: sub.supplier.name }) }}
                </p>
              </div>
            </template>
            <OFulfillment :sub="sub" />
            <ul class="flex flex-col gap-3">
              <li
                v-for="row in rows"
                :key="row.line.id"
                class="flex flex-col gap-1.5 rounded-field bg-canvas p-3"
              >
                <p class="font-medium wrap-break-word text-ink">
                  {{ lineTitle(row.line) }}
                </p>
                <p
                  v-if="row.now.display"
                  class="text-xs text-muted"
                >
                  {{ row.now.display }}
                </p>
                <p
                  v-else
                  class="text-xs text-muted"
                >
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
                      :basis="row.line.legacy ? 'pack' : 'total'"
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
                  v-for="link in links"
                  :key="link.href"
                  :href="link.href"
                  target="_blank"
                  rel="noopener noreferrer"
                  variant="secondary"
                  :icon-left="channelIcons[link.kind]"
                  :data-channel="link.kind"
                >
                  {{ t(`purchase.request.${link.kind}`) }}<span class="sr-only"> {{ t('purchase.request.newTab') }}</span>
                </OButton>
              </template>
              <OButton
                v-if="canEdit"
                variant="ghost"
                :disabled="!canReset"
                @click="startReset"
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
                  {{ t(`purchasePages.request.marks.hint.${viewStatus}`) }}
                </p>
              </div>
              <ODataStatus
                kind="request"
                :value="viewStatus"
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
                :disabled="markBusy"
                :data-mark="markKey(type)"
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
              <template v-if="minimum?.met === 'no'">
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
                    {{ t(`purchasePages.request.timeline.type.${event.type.toLowerCase()}`) }}
                  </p>
                  <p class="text-xs text-muted">
                    <time :datetime="event.at">{{ formatDateTime(event.at) }}</time>
                    · {{ event.by.displayName }}
                    <template v-if="isMark(event) && event.markedByUser">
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
                    v-if="event.type === 'MARKED_CHANGED' && termsChanges(event).length > 0"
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
      :title="markType ? t(`purchasePages.request.markDialog.${markKey(markType)}.title`) : ''"
      :description="markType ? t(`purchasePages.request.markDialog.${markKey(markType)}.text`, { supplier: sub?.supplier.name ?? '' }) : undefined"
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
          :variant="markType === 'DECLINED' ? 'danger' : 'primary'"
          :icon-left="markType ? markIcons[markType] : undefined"
          :disabled="markBusy"
          @click="submitMark"
        >
          {{ markType ? t(`purchasePages.request.markDialog.${markKey(markType)}.confirm`) : '' }}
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
          v-if="sub && sub.lines.length > 0"
          class="flex min-w-0 flex-col gap-4"
        >
          <legend class="mb-2 text-sm font-semibold text-ink">
            {{ t('purchasePages.request.terms.form.lines') }}
          </legend>
          <div
            v-for="(row, index) in rows"
            :key="row.line.id"
            class="flex flex-col gap-3 rounded-field bg-canvas p-3"
          >
            <p class="text-sm font-semibold wrap-break-word text-ink">
              {{ lineTitle(row.line) }} · {{ row.line.packLabel }}
            </p>
            <OFormInput
              :name="priceKey(index)"
              type="number"
              :min="0"
              inputmode="decimal"
              suffix="₸"
              :label="row.line.legacy
                ? t('purchasePages.request.terms.form.price', { product: lineTitle(row.line), pack: row.line.packLabel })
                : t('purchasePages.request.terms.form.unitPrice', { product: lineTitle(row.line), unit: row.line.saleUnit?.label ?? row.line.packLabel })"
              :hint="t('purchasePages.request.terms.form.priceHint', { price: priceText(row.now.packPrice) })"
            />
            <OFormInput
              v-if="row.line.saleUnit && isWeightUnit(row.line.saleUnit)"
              :name="packsKey(index)"
              type="number"
              :min="quantityRule(row.line.saleUnit).min"
              :step="quantityRule(row.line.saleUnit).step"
              inputmode="decimal"
              :label="t('purchasePages.request.terms.form.quantity', { unit: row.line.saleUnit.label })"
              :hint="t('purchasePages.request.terms.form.quantityHint', { quantity: formatQuantityNumber(row.now.packs), step: formatQuantityNumber(quantityRule(row.line.saleUnit).step), min: formatQuantityNumber(quantityRule(row.line.saleUnit).min), unit: row.line.saleUnit.label })"
            />
            <OFormInput
              v-else
              :name="packsKey(index)"
              type="number"
              :min="1"
              inputmode="numeric"
              :label="t('purchasePages.request.terms.form.packs')"
              :hint="t('purchasePages.request.terms.form.packsHint', { packs: row.now.packs })"
            />
            <OFormSelect
              :name="availabilityKey(index)"
              :options="availabilityOptions"
              :label="t('purchasePages.request.terms.form.availability.label')"
            />
          </div>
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
        <OFormSelect
          name="minimumKind"
          :options="minimumKindOptions"
          :label="t('purchasePages.request.terms.form.minimum.label')"
          :hint="t('purchasePages.request.terms.form.minimum.hint', { minimum: minimumText ?? '' })"
        />
        <OFormInput
          v-if="termsMinimumKind === 'amount'"
          name="minimumAmount"
          type="number"
          :min="0"
          inputmode="decimal"
          suffix="₸"
          :label="t('purchasePages.request.terms.form.minimum.amountLabel')"
          required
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
