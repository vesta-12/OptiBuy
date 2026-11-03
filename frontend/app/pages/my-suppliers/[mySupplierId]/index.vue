<script setup lang="ts">
import { useForm, useSelector } from '@tanstack/vue-form'
import { z } from 'zod'
import { supplierById } from '~/mocks/catalog'
import {
  branchName,
  categoryName,
  contactIcon,
  contactInputMode,
  contactValueIssue,
  CONTACT_KINDS,
  formToTerms,
  personalContactHref,
  subOrdersFor,
  termsToForm,
  useDemoSupplierBook,
  type DeliveryCostRule,
  type MinimumOrderRule,
  type PersonalContact,
  type PersonalContactKind,
  type PrivateOffer,
} from '~/mocks/relationships'
import { useDemoSession } from '~/mocks/session'
import { useDemoViewState } from '~/mocks/state'
import { contactHref, formatPack, pluralForm } from '~/utils/catalog-view'
import { formatDate, formatMoney, type MoneyValue } from '~/utils/format'
import type { AvailabilityStatus } from '~/utils/status'

/**
 * One «my supplier» (C-05, T-05; F-REL-03…05): contacts, private terms, private price list and the
 * history of working together. Everything on this page is private to the cafe. Without
 * SUPPLIERS_MANAGE the page is read-only. MOCKUP: edits change the in-memory demo state only.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const { toast } = useToast()
const { can } = useDemoSession()
const viewState = useDemoViewState()
const { byId, update, remove } = useDemoSupplierBook()

const canManage = computed(() => can('SUPPLIERS_MANAGE'))
const record = computed(() => byId(String(route.params.mySupplierId ?? '')))
const profile = computed(() => (record.value?.kind === 'PLATFORM' ? supplierById(record.value.supplierId) : undefined))

useHead({
  title: () => (record.value ? `${record.value.name} · ${t('mySuppliers.title')}` : t('mySuppliers.detail.notFoundTitle')),
})

// An unknown id is a real 404 for crawlers and curl; the page itself explains it.
if (import.meta.server && !record.value) {
  const event = useRequestEvent()
  if (event) {
    setResponseStatus(event, 404)
  }
}

const mockToast = (description: string) => toast({ title: t('mySuppliers.mockToast'), description, tone: 'info' })
const money = (amount: number): string => formatMoney({ amount, currency: 'KZT' }) ?? ''

/* ---------------------------------------------------------------- tabs */

const TABS = ['contacts', 'terms', 'offers', 'history'] as const
type TabId = (typeof TABS)[number]

const queryTab = route.query.tab
const tab = ref<string>(typeof queryTab === 'string' && (TABS as readonly string[]).includes(queryTab) ? queryTab : 'contacts')
watch(tab, value => router.replace({ query: { ...route.query, tab: value } }))
const isTab = (id: TabId) => tab.value === id

// ?state=empty previews the empty private price list and history.
const emptyPreview = computed(() => viewState.value === 'empty')
const offers = computed<PrivateOffer[]>(() => (emptyPreview.value ? [] : (record.value?.offers ?? [])))
const history = computed(() => (emptyPreview.value || !record.value ? [] : subOrdersFor(record.value.supplierId)))

const tabItems = computed(() => [
  { value: 'contacts', label: t('mySuppliers.tabs.contacts'), icon: 'phone' as const },
  { value: 'terms', label: t('mySuppliers.tabs.terms'), icon: 'lock' as const },
  { value: 'offers', label: t('mySuppliers.tabs.offers'), icon: 'file' as const, count: offers.value.length },
  { value: 'history', label: t('mySuppliers.tabs.history'), icon: 'clock' as const, count: history.value.length },
])

const retry = () => router.replace({ query: { ...route.query, state: undefined } })

/* ---------------------------------------------------------------- confirm dialog */

type ConfirmTarget = { type: 'contact' | 'offer' | 'supplier', id: string, name: string }

const confirmOpen = ref(false)
const confirmTarget = ref<ConfirmTarget | null>(null)
const askConfirm = (target: ConfirmTarget) => {
  confirmTarget.value = target
  confirmOpen.value = true
}

const confirmAction = async () => {
  const target = confirmTarget.value
  const current = record.value
  if (!target || !current) {
    return
  }
  confirmOpen.value = false
  if (target.type === 'contact') {
    update(current.id, { personalContacts: current.personalContacts.filter(contact => contact.id !== target.id) })
    mockToast(t('mySuppliers.contacts.removedDemo'))
  }
  else if (target.type === 'offer') {
    update(current.id, { offers: current.offers.filter(offer => offer.id !== target.id) })
    mockToast(t('mySuppliers.offers.removedDemo'))
  }
  else {
    mockToast(t('mySuppliers.danger.removedDemo', { name: current.name }))
    await navigateTo('/my-suppliers')
    remove(current.id)
  }
}

/* ---------------------------------------------------------------- contacts */

type ChannelRow = { key: string, kind: PersonalContactKind, value: string, label: string | null, href: string | null }

const publicRows = computed<ChannelRow[]>(() => (record.value?.publicContacts ?? []).map(contact => ({
  key: `${contact.channel}-${contact.value}`,
  kind: contact.channel,
  value: contact.value,
  label: null,
  href: contactHref(contact),
})))

const personalRows = computed<ChannelRow[]>(() => (record.value?.personalContacts ?? []).map(contact => ({
  key: contact.id,
  kind: contact.kind,
  value: contact.value,
  label: contact.label,
  href: personalContactHref(contact),
})))

const opensInNewTab = (kind: PersonalContactKind) => kind === 'whatsapp' || kind === 'telegram'

const contactOpen = ref(false)
const editingContactId = ref<string | null>(null)

const contactSchema = z.object({
  kind: z.enum(['whatsapp', 'phone', 'email', 'telegram']),
  value: z.string(),
  label: z.string().max(60, t('mySuppliers.errors.labelMax')),
}).superRefine((contact, ctx) => {
  const issue = contactValueIssue(contact.kind, contact.value)
  if (issue) {
    ctx.addIssue({ code: 'custom', path: ['value'], message: t(`mySuppliers.errors.contact.${issue}`) })
  }
})

const contactForm = useForm({
  defaultValues: { kind: 'whatsapp' as PersonalContactKind, value: '', label: '' },
  validators: { onBlur: contactSchema, onSubmit: contactSchema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    const current = record.value
    if (!current) {
      return
    }
    const next: PersonalContact = {
      id: editingContactId.value ?? `pc-${Date.now().toString(36)}`,
      kind: value.kind,
      value: value.value.trim(),
      label: value.label.trim() || null,
    }
    const list = current.personalContacts
    update(current.id, {
      personalContacts: editingContactId.value
        ? list.map(contact => (contact.id === next.id ? next : contact))
        : [...list, next],
    })
    contactOpen.value = false
    mockToast(t('mySuppliers.contacts.savedDemo'))
  },
})
const contactKind = useSelector(contactForm.store, state => state.values.kind)

const openContactDialog = (contactId: string | null) => {
  const existing = record.value?.personalContacts.find(contact => contact.id === contactId)
  editingContactId.value = existing?.id ?? null
  contactForm.reset({ kind: existing?.kind ?? 'whatsapp', value: existing?.value ?? '', label: existing?.label ?? '' })
  contactOpen.value = true
}

const kindOptions = computed(() => CONTACT_KINDS.map(kind => ({ value: kind, label: t(`mySuppliers.contactKind.${kind}`) })))
const valuePlaceholder: Record<PersonalContactKind, string> = {
  whatsapp: '+7 700 000 00 00',
  phone: '+7 700 000 00 00',
  email: 'name@example.test',
  telegram: '@username',
}

/* ---------------------------------------------------------------- note */

const noteSchema = z.object({ note: z.string().max(500, t('mySuppliers.errors.noteMax')) })
const noteForm = useForm({
  defaultValues: { note: record.value?.note ?? '' },
  validators: { onBlur: noteSchema, onSubmit: noteSchema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    if (record.value) {
      update(record.value.id, { note: value.note.trim() || null })
      mockToast(t('mySuppliers.contacts.noteSavedDemo'))
    }
  },
})

/* ---------------------------------------------------------------- private terms */

const positive = (value: number | null): boolean => value !== null && value > 0

const termsSchema = z.object({
  discountNote: z.string().max(300, t('mySuppliers.errors.textMax', { max: 300 })),
  paymentTerms: z.string().max(300, t('mySuppliers.errors.textMax', { max: 300 })),
  overrideDelivery: z.boolean(),
  costKind: z.enum(['fixed', 'free', 'free_from', 'by_agreement', 'unknown']),
  costAmount: z.number().nullable(),
  freeFromThreshold: z.number().nullable(),
  freeFromOtherwise: z.number().nullable(),
  minKind: z.enum(['none', 'amount', 'unknown']),
  minAmount: z.number().nullable(),
  minIncludesDelivery: z.enum(['yes', 'no', 'unknown']),
  validUntil: z.string(),
  notes: z.string().max(500, t('mySuppliers.errors.textMax', { max: 500 })),
}).superRefine((values, ctx) => {
  if (!values.overrideDelivery) {
    return
  }
  const fail = (path: string, message: string) => ctx.addIssue({ code: 'custom', path: [path], message })
  if (values.costKind === 'fixed' && !positive(values.costAmount)) {
    fail('costAmount', t('mySuppliers.errors.costAmount'))
  }
  if (values.costKind === 'free_from') {
    if (!positive(values.freeFromThreshold)) {
      fail('freeFromThreshold', t('mySuppliers.errors.threshold'))
    }
    if (values.freeFromOtherwise !== null && values.freeFromOtherwise <= 0) {
      fail('freeFromOtherwise', t('mySuppliers.errors.costAmount'))
    }
  }
  if (values.minKind === 'amount' && !positive(values.minAmount)) {
    fail('minAmount', t('mySuppliers.errors.minAmount'))
  }
})

const termsForm = useForm({
  defaultValues: termsToForm(record.value?.privateTerms ?? null),
  validators: { onBlur: termsSchema, onSubmit: termsSchema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    if (record.value) {
      update(record.value.id, { privateTerms: formToTerms(value) })
      mockToast(t('mySuppliers.terms.savedDemo'))
    }
  },
})
const termsSubmitting = useSelector(termsForm.store, state => state.isSubmitting)
const overrideDelivery = useSelector(termsForm.store, state => state.values.overrideDelivery)
const costKind = useSelector(termsForm.store, state => state.values.costKind)
const minKind = useSelector(termsForm.store, state => state.values.minKind)

const costOptions = computed(() => (['fixed', 'free', 'free_from', 'by_agreement', 'unknown'] as const)
  .map(kind => ({ value: kind, label: t(`mySuppliers.terms.cost.${kind}`) })))
const minOptions = computed(() => (['none', 'amount', 'unknown'] as const)
  .map(kind => ({ value: kind, label: t(`mySuppliers.terms.min.${kind}`) })))
const triOptions = computed(() => (['yes', 'no', 'unknown'] as const)
  .map(kind => ({ value: kind, label: t(`mySuppliers.terms.includes.${kind}`) })))

const costText = (rule: DeliveryCostRule): string => {
  switch (rule.kind) {
    case 'fixed': return t('mySuppliers.terms.costValue.fixed', { amount: money(rule.amount) })
    case 'free': return t('mySuppliers.terms.costValue.free')
    case 'free_from': return rule.otherwise === null
      ? t('mySuppliers.terms.costValue.freeFromUnknown', { threshold: money(rule.threshold) })
      : t('mySuppliers.terms.costValue.freeFrom', { threshold: money(rule.threshold), otherwise: money(rule.otherwise) })
    case 'by_agreement': return t('mySuppliers.terms.costValue.by_agreement')
    default: return t('mySuppliers.terms.costValue.unknown')
  }
}

const minText = (rule: MinimumOrderRule): string => {
  if (rule.kind === 'none') {
    return t('mySuppliers.terms.minValue.none')
  }
  if (rule.kind === 'amount') {
    return t('mySuppliers.terms.minValue.amount', { amount: money(rule.amount), includes: t(`mySuppliers.terms.includesValue.${rule.includesDelivery}`) })
  }
  return t('mySuppliers.terms.minValue.unknown')
}

type SummaryItem = { term: string, value?: string | null, hint?: string }

// Read-only view of the private terms (roles without SUPPLIERS_MANAGE).
const termsSummary = computed<SummaryItem[]>(() => {
  const terms = record.value?.privateTerms ?? null
  const unknown = t('mySuppliers.terms.notSet')
  return [
    { term: t('mySuppliers.terms.discountNote'), value: terms?.discountNote ?? unknown },
    { term: t('mySuppliers.terms.paymentTerms'), value: terms?.paymentTerms ?? unknown },
    {
      term: t('mySuppliers.terms.deliveryCost'),
      value: terms?.delivery ? costText(terms.delivery.cost) : t('mySuppliers.terms.usesPublic'),
    },
    {
      term: t('mySuppliers.terms.minimumOrder'),
      value: terms?.delivery ? minText(terms.delivery.minimumOrder) : t('mySuppliers.terms.usesPublic'),
    },
    { term: t('mySuppliers.terms.validUntil'), value: terms?.validUntil ? formatDate(terms.validUntil) : unknown },
    { term: t('mySuppliers.terms.notes'), value: terms?.notes ?? unknown },
  ]
})

// Public conditions of a platform supplier, shown next to the override for comparison.
const publicTerms = computed<SummaryItem[]>(() => {
  const supplier = profile.value
  return [
    { term: t('mySuppliers.terms.public.zone'), value: supplier?.deliveryZone },
    { term: t('mySuppliers.terms.public.delivery'), value: supplier?.deliveryTerms },
    { term: t('mySuppliers.terms.public.minimum'), value: formatMoney(supplier?.minOrder) },
  ]
})

/* ---------------------------------------------------------------- private offers */

const unitPrice = (offer: PrivateOffer): MoneyValue | null => {
  const volume = offer.pack.count * offer.pack.size
  if (!offer.packPrice || !(volume > 0)) {
    return null
  }
  return { amount: Math.round(Number(offer.packPrice.amount) / volume), currency: offer.packPrice.currency }
}

const offerCountText = (count: number): string => t(`mySuppliers.offers.count.${pluralForm(count)}`, { count })

const editingOffer = ref<PrivateOffer | null>(null)
const offerOpen = ref(false)

const offerSchema = z.object({
  price: z.number().nullable().refine(value => value === null || value > 0, t('mySuppliers.errors.price')),
  availability: z.enum(['confirmed', 'unknown', 'absent']),
})

const offerForm = useForm({
  defaultValues: { price: null as number | null, availability: 'unknown' as AvailabilityStatus },
  validators: { onBlur: offerSchema, onSubmit: offerSchema },
  canSubmitWhenInvalid: true,
  onSubmit: ({ value }) => {
    const current = record.value
    const target = editingOffer.value
    if (!current || !target) {
      return
    }
    update(current.id, {
      offers: current.offers.map(offer => (offer.id === target.id
        ? {
            ...offer,
            packPrice: value.price === null ? null : { amount: value.price, currency: 'KZT' },
            availability: value.availability,
            updatedAt: new Date().toISOString(),
          }
        : offer)),
    })
    offerOpen.value = false
    mockToast(t('mySuppliers.offers.savedDemo'))
  },
})

const openOfferDialog = (offer: PrivateOffer) => {
  editingOffer.value = offer
  offerForm.reset({
    price: offer.packPrice ? Number(offer.packPrice.amount) : null,
    availability: offer.availability,
  })
  offerOpen.value = true
}

const availabilityOptions = computed(() => (['confirmed', 'unknown', 'absent'] as const)
  .map(value => ({ value, label: t(`status.availability.${value}`) })))
</script>

<template>
  <div>
    <!-- unknown id -->
    <template v-if="!record">
      <OPageHeader
        :title="t('mySuppliers.detail.notFoundTitle')"
        :back="{ to: '/my-suppliers', label: t('mySuppliers.back') }"
      />
      <OEmptyState
        kind="nothing-found"
        :title="t('mySuppliers.detail.notFoundTitle')"
        :description="t('mySuppliers.detail.notFoundText')"
      >
        <template #actions>
          <OButton to="/my-suppliers">
            {{ t('mySuppliers.back') }}
          </OButton>
        </template>
      </OEmptyState>
    </template>

    <template v-else>
      <OPageHeader
        :title="viewState === 'loading' || viewState === 'error' ? t('mySuppliers.detail.genericTitle') : record.name"
        :eyebrow="t('mySuppliers.title')"
        :back="{ to: '/my-suppliers', label: t('mySuppliers.back') }"
      >
        <div
          v-if="viewState !== 'loading' && viewState !== 'error'"
          class="flex flex-wrap gap-2"
        >
          <OBadge
            :tone="record.kind === 'PLATFORM' ? 'info' : 'neutral'"
            :icon="record.kind === 'PLATFORM' ? 'store' : 'bookmark'"
          >
            {{ t(`mySuppliers.kind.${record.kind}`) }}
          </OBadge>
          <OBadge
            v-if="record.privateTerms"
            tone="info"
            icon="lock"
          >
            {{ t('mySuppliers.card.privateTerms') }}
          </OBadge>
          <OBadge
            v-for="categoryId in record.categoryIds"
            :key="categoryId"
          >
            {{ categoryName(categoryId) }}
          </OBadge>
        </div>
      </OPageHeader>

      <div class="flex flex-col gap-6">
        <OAlert
          v-if="viewState === 'error'"
          tone="error"
          :title="t('mySuppliers.detail.errorTitle')"
        >
          {{ t('mySuppliers.detail.errorText') }}
          <template #actions>
            <OButton
              variant="secondary"
              size="sm"
              icon-left="refresh"
              @click="retry"
            >
              {{ t('mySuppliers.retry') }}
            </OButton>
          </template>
        </OAlert>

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
            width="60%"
            height="2.25rem"
          />
          <OSkeleton
            shape="block"
            height="7rem"
          />
          <OSkeleton
            shape="block"
            height="7rem"
          />
        </div>

        <template v-else>
          <OPrivacyNote variant="private-price">
            {{ t('mySuppliers.detail.privacyDetail') }}
          </OPrivacyNote>

          <OAlert
            v-if="!canManage"
            tone="info"
          >
            {{ t('mySuppliers.readOnly') }}
          </OAlert>

          <OTabs
            v-model="tab"
            :items="tabItems"
            :label="t('mySuppliers.tabs.label')"
          >
            <!-- ================================================ contacts -->
            <template #panel-contacts>
              <div class="flex flex-col gap-8">
                <section
                  class="flex flex-col gap-3"
                  aria-labelledby="contacts-public"
                >
                  <div>
                    <h2
                      id="contacts-public"
                      class="font-display text-base font-semibold text-ink"
                    >
                      {{ t('mySuppliers.contacts.publicHeading') }}
                    </h2>
                    <p class="mt-1 text-sm text-muted">
                      {{ record.kind === 'PLATFORM' ? t('mySuppliers.contacts.publicHint') : t('mySuppliers.contacts.publicNoneForPrivate') }}
                    </p>
                  </div>
                  <ul
                    v-if="publicRows.length"
                    class="flex flex-col gap-2"
                  >
                    <li
                      v-for="row in publicRows"
                      :key="row.key"
                      class="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 rounded-component border border-line bg-surface p-3"
                    >
                      <div class="flex min-w-0 items-center gap-3">
                        <OIcon
                          :name="contactIcon[row.kind]"
                          :size="18"
                          tone="mint"
                        />
                        <div class="min-w-0">
                          <p class="text-xs font-semibold text-muted">
                            {{ t(`mySuppliers.contactKind.${row.kind}`) }}
                          </p>
                          <p class="break-all text-ink">
                            {{ row.value }}
                          </p>
                        </div>
                      </div>
                      <OButton
                        v-if="row.href"
                        variant="tonal"
                        size="sm"
                        icon-right="external"
                        :href="row.href"
                        :target="opensInNewTab(row.kind) ? '_blank' : undefined"
                        :rel="opensInNewTab(row.kind) ? 'noopener noreferrer' : undefined"
                        :aria-label="t('mySuppliers.contacts.openFor', { kind: t(`mySuppliers.contactKind.${row.kind}`), name: record.name })"
                      >
                        {{ t('mySuppliers.contacts.open') }}
                      </OButton>
                    </li>
                  </ul>
                  <p
                    v-else-if="record.kind === 'PLATFORM'"
                    class="rounded-component bg-canvas p-3 text-sm text-muted"
                  >
                    {{ t('mySuppliers.contacts.publicNone') }}
                  </p>
                  <OButton
                    v-if="record.kind === 'PLATFORM'"
                    variant="ghost"
                    size="sm"
                    icon-right="arrow"
                    class="self-start"
                    :to="`/suppliers/${record.supplierId}`"
                  >
                    {{ t('mySuppliers.contacts.openProfile') }}
                  </OButton>
                </section>

                <section
                  class="flex flex-col gap-3"
                  aria-labelledby="contacts-personal"
                >
                  <div class="flex flex-wrap items-end justify-between gap-3">
                    <div class="min-w-0">
                      <h2
                        id="contacts-personal"
                        class="font-display text-base font-semibold text-ink"
                      >
                        {{ t('mySuppliers.contacts.personalHeading') }}
                      </h2>
                      <p class="mt-1 text-sm text-muted">
                        {{ t('mySuppliers.contacts.personalHint') }}
                      </p>
                    </div>
                    <OButton
                      v-if="canManage"
                      variant="secondary"
                      icon-left="plus"
                      @click="openContactDialog(null)"
                    >
                      {{ t('mySuppliers.contacts.add') }}
                    </OButton>
                  </div>
                  <ul
                    v-if="personalRows.length"
                    class="flex flex-col gap-2"
                  >
                    <li
                      v-for="row in personalRows"
                      :key="row.key"
                      class="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 rounded-component border border-line bg-surface p-3"
                    >
                      <div class="flex min-w-0 items-center gap-3">
                        <OIcon
                          :name="contactIcon[row.kind]"
                          :size="18"
                          tone="mint"
                        />
                        <div class="min-w-0">
                          <p class="text-xs font-semibold text-muted">
                            {{ t(`mySuppliers.contactKind.${row.kind}`) }}<template v-if="row.label">
                              · {{ row.label }}
                            </template>
                          </p>
                          <p class="break-all text-ink">
                            {{ row.value }}
                          </p>
                        </div>
                      </div>
                      <div class="flex flex-wrap items-center gap-1">
                        <OButton
                          v-if="row.href"
                          variant="tonal"
                          size="sm"
                          icon-right="external"
                          :href="row.href"
                          :target="opensInNewTab(row.kind) ? '_blank' : undefined"
                          :rel="opensInNewTab(row.kind) ? 'noopener noreferrer' : undefined"
                          :aria-label="t('mySuppliers.contacts.openFor', { kind: t(`mySuppliers.contactKind.${row.kind}`), name: row.label ?? record.name })"
                        >
                          {{ t('mySuppliers.contacts.open') }}
                        </OButton>
                        <template v-if="canManage">
                          <OButton
                            icon="settings"
                            variant="ghost"
                            size="sm"
                            :label="t('mySuppliers.contacts.editFor', { value: row.value })"
                            @click="openContactDialog(row.key)"
                          />
                          <OButton
                            icon="trash"
                            variant="ghost"
                            size="sm"
                            :label="t('mySuppliers.contacts.removeFor', { value: row.value })"
                            @click="askConfirm({ type: 'contact', id: row.key, name: row.value })"
                          />
                        </template>
                      </div>
                    </li>
                  </ul>
                  <p
                    v-else
                    class="rounded-component bg-canvas p-3 text-sm text-muted"
                  >
                    {{ t('mySuppliers.contacts.personalNone') }}
                  </p>
                </section>

                <section
                  class="flex flex-col gap-3"
                  aria-labelledby="contacts-note"
                >
                  <h2
                    id="contacts-note"
                    class="font-display text-base font-semibold text-ink"
                  >
                    {{ t('mySuppliers.contacts.noteHeading') }}
                  </h2>
                  <OForm
                    v-if="canManage"
                    :form="noteForm"
                  >
                    <OFormTextarea
                      name="note"
                      :label="t('mySuppliers.contacts.note')"
                      :hint="t('mySuppliers.contacts.noteHint')"
                      :rows="3"
                      :maxlength="500"
                      counter
                    />
                    <OFormSubmit class="self-start">
                      {{ t('mySuppliers.contacts.noteSave') }}
                    </OFormSubmit>
                  </OForm>
                  <p
                    v-else
                    class="text-sm wrap-break-word whitespace-pre-line"
                    :class="record.note ? 'text-ink' : 'text-muted'"
                  >
                    {{ record.note ?? t('mySuppliers.contacts.noteNone') }}
                  </p>
                </section>
              </div>
            </template>

            <!-- ================================================ private terms -->
            <template #panel-terms>
              <div class="flex flex-col gap-6">
                <p class="text-sm text-muted">
                  {{ t('mySuppliers.terms.intro') }}
                </p>

                <OForm
                  v-if="canManage"
                  id="my-terms-form"
                  :form="termsForm"
                  class="gap-6"
                >
                  <OCard as="section">
                    <h2 class="font-display text-base font-semibold text-ink">
                      {{ t('mySuppliers.terms.textHeading') }}
                    </h2>
                    <OAlert tone="info">
                      {{ t('mySuppliers.terms.textNotCalculated') }}
                    </OAlert>
                    <OFormTextarea
                      name="discountNote"
                      :label="t('mySuppliers.terms.discountNote')"
                      :hint="t('mySuppliers.terms.discountNoteHint')"
                      :rows="2"
                      :maxlength="300"
                      counter
                    />
                    <OFormTextarea
                      name="paymentTerms"
                      :label="t('mySuppliers.terms.paymentTerms')"
                      :hint="t('mySuppliers.terms.paymentTermsHint')"
                      :rows="2"
                      :maxlength="300"
                      counter
                    />
                  </OCard>

                  <OCard as="section">
                    <h2 class="font-display text-base font-semibold text-ink">
                      {{ t('mySuppliers.terms.deliveryHeading') }}
                    </h2>
                    <p class="text-sm text-muted">
                      {{ t('mySuppliers.terms.deliveryIntro') }}
                    </p>
                    <div
                      v-if="record.kind === 'PLATFORM'"
                      class="rounded-field bg-canvas p-4"
                    >
                      <h3 class="mb-3 text-sm font-semibold text-ink">
                        {{ t('mySuppliers.terms.publicHeading') }}
                      </h3>
                      <ODescriptionList
                        :items="publicTerms"
                        :unknown-text="t('mySuppliers.terms.notSpecified')"
                      />
                    </div>
                    <OFormSwitch
                      name="overrideDelivery"
                      :label="t('mySuppliers.terms.override')"
                      :description="t('mySuppliers.terms.overrideHint')"
                    />

                    <template v-if="overrideDelivery">
                      <div class="grid grid-cols-[minmax(0,1fr)] gap-4 @3xl:grid-cols-2">
                        <OFormSelect
                          name="costKind"
                          :label="t('mySuppliers.terms.deliveryCost')"
                          :options="costOptions"
                          :hint="costKind === 'free' ? t('mySuppliers.terms.freeHint') : undefined"
                        />
                        <OFormInput
                          v-if="costKind === 'fixed'"
                          name="costAmount"
                          type="number"
                          inputmode="numeric"
                          suffix="₸"
                          :min="0"
                          :label="t('mySuppliers.terms.costAmount')"
                        />
                        <template v-if="costKind === 'free_from'">
                          <OFormInput
                            name="freeFromThreshold"
                            type="number"
                            inputmode="numeric"
                            suffix="₸"
                            :min="0"
                            :label="t('mySuppliers.terms.threshold')"
                            :hint="t('mySuppliers.terms.thresholdHint')"
                          />
                          <OFormInput
                            name="freeFromOtherwise"
                            type="number"
                            inputmode="numeric"
                            suffix="₸"
                            :min="0"
                            :label="t('mySuppliers.terms.otherwise')"
                            :hint="t('mySuppliers.terms.otherwiseHint')"
                          />
                        </template>
                      </div>

                      <div class="grid grid-cols-[minmax(0,1fr)] gap-4 @3xl:grid-cols-2">
                        <OFormSelect
                          name="minKind"
                          :label="t('mySuppliers.terms.minimumOrder')"
                          :options="minOptions"
                        />
                        <OFormInput
                          v-if="minKind === 'amount'"
                          name="minAmount"
                          type="number"
                          inputmode="numeric"
                          suffix="₸"
                          :min="0"
                          :label="t('mySuppliers.terms.minAmount')"
                        />
                      </div>
                      <OFormRadioGroup
                        v-if="minKind === 'amount'"
                        name="minIncludesDelivery"
                        :label="t('mySuppliers.terms.includesDelivery')"
                        :options="triOptions"
                        orientation="horizontal"
                      />
                    </template>
                  </OCard>

                  <OCard as="section">
                    <h2 class="font-display text-base font-semibold text-ink">
                      {{ t('mySuppliers.terms.periodHeading') }}
                    </h2>
                    <OFormInput
                      name="validUntil"
                      type="date"
                      :label="t('mySuppliers.terms.validUntil')"
                      :hint="t('mySuppliers.terms.validUntilHint')"
                    />
                    <OFormTextarea
                      name="notes"
                      :label="t('mySuppliers.terms.notes')"
                      :hint="t('mySuppliers.terms.notesHint')"
                      :rows="3"
                      :maxlength="500"
                      counter
                    />
                  </OCard>

                  <div class="flex flex-wrap items-center gap-3 max-md:hidden">
                    <OFormSubmit>{{ t('mySuppliers.terms.save') }}</OFormSubmit>
                  </div>
                </OForm>

                <OCard
                  v-else
                  as="section"
                >
                  <h2 class="font-display text-base font-semibold text-ink">
                    {{ t('mySuppliers.terms.summaryHeading') }}
                  </h2>
                  <ODescriptionList :items="termsSummary" />
                </OCard>
              </div>
            </template>

            <!-- ================================================ private price list -->
            <template #panel-offers>
              <section
                class="flex flex-col gap-4"
                aria-labelledby="offers-heading"
              >
                <div class="flex flex-wrap items-end justify-between gap-3">
                  <div class="min-w-0 max-w-2xl">
                    <h2
                      id="offers-heading"
                      class="font-display text-base font-semibold text-ink"
                    >
                      {{ t('mySuppliers.offers.heading') }}
                    </h2>
                    <p class="mt-1 text-sm text-muted">
                      {{ t('mySuppliers.offers.intro') }}
                    </p>
                  </div>
                  <OButton
                    v-if="canManage"
                    icon-left="upload"
                    class="max-md:hidden"
                    :to="`/my-suppliers/${record.id}/import`"
                  >
                    {{ t('mySuppliers.offers.upload') }}
                  </OButton>
                </div>

                <OEmptyState
                  v-if="offers.length === 0"
                  icon="file"
                  :title="t('mySuppliers.offers.emptyTitle')"
                  :description="canManage ? t('mySuppliers.offers.emptyText') : t('mySuppliers.offers.emptyTextReadOnly')"
                >
                  <template
                    v-if="canManage"
                    #actions
                  >
                    <OButton
                      icon-left="upload"
                      :to="`/my-suppliers/${record.id}/import`"
                    >
                      {{ t('mySuppliers.offers.upload') }}
                    </OButton>
                  </template>
                </OEmptyState>

                <template v-else>
                  <p
                    class="text-sm text-muted"
                    role="status"
                  >
                    {{ offerCountText(offers.length) }}
                  </p>
                  <ul class="flex flex-col gap-3">
                    <li
                      v-for="offer in offers"
                      :key="offer.id"
                      class="rounded-component border border-line bg-surface p-4 shadow-soft"
                    >
                      <div class="grid grid-cols-[minmax(0,1fr)] gap-3 @3xl:grid-cols-[minmax(0,2fr)_minmax(0,1.2fr)_minmax(0,1.4fr)_auto] @3xl:items-center">
                        <div class="min-w-0">
                          <h3 class="font-semibold wrap-break-word text-ink">
                            {{ offer.title }}<template v-if="offer.brand">
                              · {{ offer.brand }}
                            </template>
                          </h3>
                          <p class="mt-0.5 text-xs text-muted">
                            {{ t('mySuppliers.offers.pack', { pack: formatPack(offer.pack) }) }}
                          </p>
                          <OBadge
                            v-if="offer.productId === null"
                            tone="neutral"
                            icon="question"
                            size="sm"
                            class="mt-2"
                          >
                            {{ t('mySuppliers.offers.unmatched') }}
                          </OBadge>
                        </div>
                        <div class="flex flex-col gap-1">
                          <OPrice
                            :value="offer.packPrice"
                            basis="pack"
                          />
                          <OPrice
                            v-if="unitPrice(offer)"
                            :value="unitPrice(offer)"
                            :basis="offer.pack.unit"
                            size="sm"
                          />
                        </div>
                        <div class="flex flex-col gap-1">
                          <ODataStatus
                            kind="availability"
                            :value="offer.availability"
                            size="sm"
                          />
                          <p class="text-xs text-muted">
                            {{ t('mySuppliers.offers.updatedAt', { date: formatDate(offer.updatedAt) }) }}
                          </p>
                        </div>
                        <div
                          v-if="canManage"
                          class="flex items-center gap-1"
                        >
                          <OButton
                            icon="settings"
                            variant="ghost"
                            size="sm"
                            :label="t('mySuppliers.offers.editFor', { name: offer.title })"
                            @click="openOfferDialog(offer)"
                          />
                          <OButton
                            icon="trash"
                            variant="ghost"
                            size="sm"
                            :label="t('mySuppliers.offers.removeFor', { name: offer.title })"
                            @click="askConfirm({ type: 'offer', id: offer.id, name: offer.title })"
                          />
                        </div>
                      </div>
                    </li>
                  </ul>
                </template>
              </section>
            </template>

            <!-- ================================================ history -->
            <template #panel-history>
              <section
                class="flex flex-col gap-4"
                aria-labelledby="history-heading"
              >
                <div class="max-w-2xl">
                  <h2
                    id="history-heading"
                    class="font-display text-base font-semibold text-ink"
                  >
                    {{ t('mySuppliers.history.heading') }}
                  </h2>
                  <p class="mt-1 text-sm text-muted">
                    {{ t('mySuppliers.history.intro') }}
                  </p>
                </div>

                <OEmptyState
                  v-if="history.length === 0"
                  icon="clock"
                  :title="t('mySuppliers.history.emptyTitle')"
                  :description="t('mySuppliers.history.emptyText')"
                >
                  <template #actions>
                    <OButton
                      variant="secondary"
                      to="/catalog"
                    >
                      {{ t('mySuppliers.history.toCatalog') }}
                    </OButton>
                  </template>
                </OEmptyState>

                <ul
                  v-else
                  class="flex flex-col gap-3"
                >
                  <li
                    v-for="order in history"
                    :key="order.id"
                    class="rounded-component border border-line bg-surface p-4 shadow-soft"
                  >
                    <div class="grid grid-cols-[minmax(0,1fr)] gap-3 @3xl:grid-cols-[minmax(0,2fr)_minmax(0,1.5fr)_minmax(0,1.2fr)] @3xl:items-center">
                      <div class="min-w-0">
                        <h3 class="font-semibold wrap-break-word text-ink">
                          <NuxtLink
                            v-if="order.purchaseId"
                            :to="`/purchases/${order.purchaseId}`"
                            class="text-action hover:underline"
                          >
                            {{ order.purchaseTitle }}
                          </NuxtLink>
                          <template v-else>
                            {{ order.purchaseTitle }}
                          </template>
                        </h3>
                        <p class="mt-0.5 text-xs text-muted">
                          {{ formatDate(order.date) }} · {{ branchName(order.branchId) }}
                        </p>
                        <OBadge
                          v-if="!order.purchaseId"
                          tone="neutral"
                          size="sm"
                          class="mt-2"
                        >
                          {{ t('mySuppliers.history.demoOnly') }}
                        </OBadge>
                      </div>
                      <div>
                        <ODataStatus
                          kind="request"
                          :value="order.status"
                          size="sm"
                        />
                      </div>
                      <div class="flex flex-col gap-1 @3xl:items-end">
                        <p class="text-xs text-muted">
                          {{ t('mySuppliers.history.knownTotal') }}
                        </p>
                        <OPrice
                          :value="order.total === null ? null : { amount: order.total, currency: 'KZT' }"
                          :unknown-label="t('mySuppliers.history.totalUnknown')"
                        />
                      </div>
                    </div>
                  </li>
                </ul>
              </section>
            </template>
          </OTabs>

          <!-- ================================================ danger zone -->
          <OCard
            v-if="canManage"
            as="section"
            variant="outline"
            aria-labelledby="danger-heading"
          >
            <h2
              id="danger-heading"
              class="font-display text-base font-semibold text-ink"
            >
              {{ t('mySuppliers.danger.heading') }}
            </h2>
            <p class="text-sm text-muted">
              {{ record.kind === 'PLATFORM' ? t('mySuppliers.danger.textPlatform') : t('mySuppliers.danger.textPrivate') }}
            </p>
            <OButton
              variant="danger"
              icon-left="trash"
              class="self-start"
              @click="askConfirm({ type: 'supplier', id: record.id, name: record.name })"
            >
              {{ t('mySuppliers.danger.action') }}
            </OButton>
          </OCard>
        </template>
      </div>

      <!-- phone: the main action of the open tab -->
      <template v-if="canManage && viewState !== 'loading' && viewState !== 'error'">
        <OMobileAction v-if="isTab('offers')">
          <OButton
            block
            icon-left="upload"
            :to="`/my-suppliers/${record.id}/import`"
          >
            {{ t('mySuppliers.offers.upload') }}
          </OButton>
        </OMobileAction>
        <OMobileAction v-else-if="isTab('terms')">
          <OButton
            type="submit"
            form="my-terms-form"
            block
            :loading="termsSubmitting"
          >
            {{ t('mySuppliers.terms.save') }}
          </OButton>
        </OMobileAction>
        <OMobileAction v-else-if="isTab('contacts')">
          <OButton
            block
            variant="secondary"
            icon-left="plus"
            @click="openContactDialog(null)"
          >
            {{ t('mySuppliers.contacts.add') }}
          </OButton>
        </OMobileAction>
      </template>

      <!-- add / edit a personal contact -->
      <ODialog
        v-model:open="contactOpen"
        :title="editingContactId ? t('mySuppliers.contacts.editTitle') : t('mySuppliers.contacts.addTitle')"
        :description="t('mySuppliers.contacts.dialogHint')"
      >
        <OForm :form="contactForm">
          <OFormSelect
            name="kind"
            :label="t('mySuppliers.new.contactKind')"
            :options="kindOptions"
          />
          <OFormInput
            name="value"
            :label="t('mySuppliers.new.contactValue')"
            :type="contactInputMode[contactKind]"
            :inputmode="contactInputMode[contactKind]"
            :placeholder="valuePlaceholder[contactKind]"
            autocomplete="off"
            autocapitalize="none"
            :spellcheck="false"
          />
          <OFormInput
            name="label"
            :label="t('mySuppliers.new.contactLabel')"
            :hint="t('mySuppliers.new.contactLabelHint')"
            :maxlength="60"
            autocomplete="off"
          />
          <div class="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
            <OButton
              variant="ghost"
              @click="contactOpen = false"
            >
              {{ t('mySuppliers.cancel') }}
            </OButton>
            <OFormSubmit>{{ t('mySuppliers.contacts.dialogSave') }}</OFormSubmit>
          </div>
        </OForm>
      </ODialog>

      <!-- edit a private offer -->
      <ODialog
        v-model:open="offerOpen"
        :title="t('mySuppliers.offers.editTitle')"
        :description="editingOffer ? `${editingOffer.title} · ${formatPack(editingOffer.pack)}` : undefined"
      >
        <OForm :form="offerForm">
          <OFormInput
            name="price"
            type="number"
            inputmode="decimal"
            suffix="₸"
            :min="0"
            :label="t('mySuppliers.offers.price')"
            :hint="t('mySuppliers.offers.priceHint')"
          />
          <OFormSelect
            name="availability"
            :label="t('mySuppliers.offers.availability')"
            :options="availabilityOptions"
            :hint="t('mySuppliers.offers.availabilityHint')"
          />
          <div class="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
            <OButton
              variant="ghost"
              @click="offerOpen = false"
            >
              {{ t('mySuppliers.cancel') }}
            </OButton>
            <OFormSubmit>{{ t('mySuppliers.offers.dialogSave') }}</OFormSubmit>
          </div>
        </OForm>
      </ODialog>

      <!-- confirm a destructive action -->
      <ODialog
        v-model:open="confirmOpen"
        size="sm"
        :title="t(`mySuppliers.confirm.${confirmTarget?.type ?? 'supplier'}.title`)"
        :description="t(`mySuppliers.confirm.${confirmTarget?.type ?? 'supplier'}.text`, { name: confirmTarget?.name ?? '' })"
      >
        <template #footer>
          <OButton
            variant="ghost"
            @click="confirmOpen = false"
          >
            {{ t('mySuppliers.cancel') }}
          </OButton>
          <OButton
            variant="danger"
            @click="confirmAction"
          >
            {{ t(`mySuppliers.confirm.${confirmTarget?.type ?? 'supplier'}.action`) }}
          </OButton>
        </template>
      </ODialog>
    </template>
  </div>
</template>
