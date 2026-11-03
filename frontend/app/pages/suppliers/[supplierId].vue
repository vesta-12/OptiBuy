<script setup lang="ts">
import { offersForSupplier, productById, supplierById, unitPriceOf } from '~/mocks/catalog'
import {
  coverageBadge,
  deliveryForBranch,
  deliveryTermsFor,
  documentsFor,
  useDemoMySuppliers,
  type DeliveryCostRule,
  type MinimumOrder,
  type Tri,
  type Weekday,
} from '~/mocks/discovery'
import { useDemoSession } from '~/mocks/session'
import { useDemoViewState } from '~/mocks/state'
import { contactHref, formatPack, type SupplierContactChannel } from '~/utils/catalog-view'
import { formatDate, formatMoney } from '~/utils/format'
import type { IconName } from '~/utils/icons'

/**
 * Supplier profile (F-CAT-06; C-09). Helps decide whether to contact this supplier — it does NOT
 * rate it. Every fact is shown as known or as explicitly «не указано»: an empty field is never
 * «условий нет», «доставка бесплатна» or «качество подтверждено». «Профиль подтверждён» means the
 * right to manage the profile, not quality. «Предоставлено поставщиком» ≠ «Проверено».
 * Opening WhatsApp/phone/e-mail here sends nothing. `?state=empty` previews a profile without
 * assortment and documents.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
const route = useRoute()
const { toast } = useToast()
const { can, currentBranch } = useDemoSession()
const { isMine, add } = useDemoMySuppliers()
const viewState = useDemoViewState()

const supplier = computed(() => supplierById(String(route.params.supplierId)))
const branchZone = computed(() => currentBranch.value?.zone ?? null)

useHead({ title: () => supplier.value?.name ?? t('catalogPages.supplier.notFound.title') })

const mine = computed(() => (supplier.value ? isMine(supplier.value.id) : false))
const canAdd = computed(() => can('SUPPLIERS_MANAGE') && !mine.value)

/* ------------------------------------------------------------ contacts */

const channelIcons: Record<SupplierContactChannel, IconName> = {
  whatsapp: 'external',
  phone: 'phone',
  email: 'mail',
}

// A contact whose stored value cannot form a link is not offered at all.
const contacts = computed(() => (supplier.value?.contacts ?? []).flatMap((contact) => {
  const href = contactHref(contact)
  return href ? [{ ...contact, href, icon: channelIcons[contact.channel] }] : []
}))

/* ------------------------------------------------------------ delivery terms */

const terms = computed(() => (supplier.value ? deliveryTermsFor(supplier.value.id) : null))
const delivery = computed(() => (supplier.value ? deliveryForBranch(supplier.value.id, branchZone.value) : { coverage: 'UNKNOWN' as Tri, terms: null }))
const coverage = computed(() => coverageBadge(delivery.value.coverage, branchZone.value))

const WORKDAYS: Weekday[] = ['MON', 'TUE', 'WED', 'THU', 'FRI']

const costText = (rule: DeliveryCostRule): string | null => {
  switch (rule.kind) {
    case 'FIXED':
      return t('catalogPages.supplier.delivery.cost.fixed', { amount: formatMoney(rule.cost) })
    case 'FREE':
      return t('catalogPages.supplier.delivery.cost.free')
    case 'FREE_FROM':
      return rule.otherwise
        ? t('catalogPages.supplier.delivery.cost.freeFrom', { threshold: formatMoney(rule.threshold), otherwise: formatMoney(rule.otherwise) })
        : t('catalogPages.supplier.delivery.cost.freeFromUnknown', { threshold: formatMoney(rule.threshold) })
    case 'BY_AGREEMENT':
      return t('catalogPages.supplier.delivery.cost.byAgreement')
    default:
      return null
  }
}

const triText = (value: Tri): string => t(`catalogPages.supplier.delivery.includes.${value}`)

const minimumText = (minimum: MinimumOrder): { value: string | null, hint?: string } => {
  if (minimum.kind === 'NONE') {
    return { value: t('catalogPages.supplier.delivery.minimum.none') }
  }
  if (minimum.kind === 'AMOUNT') {
    return {
      value: t('catalogPages.supplier.delivery.minimum.amount', { amount: formatMoney(minimum.amount) }),
      hint: t('catalogPages.supplier.delivery.minimum.includesDelivery', { value: triText(minimum.includesDelivery) }),
    }
  }
  return { value: null }
}

const daysText = (days: Weekday[] | null): string | null => {
  if (!days || days.length === 0) {
    return null
  }
  if (days.length === WORKDAYS.length && WORKDAYS.every(day => days.includes(day))) {
    return t('catalogPages.supplier.delivery.workdays')
  }
  return days.map(day => t(`catalogPages.weekdays.${day}`)).join(', ')
}

const deliveryItems = computed(() => {
  const current = terms.value
  if (!current) {
    return []
  }
  const minimum = minimumText(current.minimumOrder)
  const zone = delivery.value.terms
  return [
    // Cost, lead time and days are the terms of the branch's zone: no zone match, no terms.
    ...(zone
      ? [
          { term: t('catalogPages.supplier.delivery.cost.label'), value: costText(zone.cost) },
          { term: t('catalogPages.supplier.delivery.lead.label'), value: zone.leadTimeDays === null ? null : t('catalogPages.supplier.delivery.lead.value', { days: zone.leadTimeDays }) },
          { term: t('catalogPages.supplier.delivery.days'), value: daysText(zone.deliveryDays) },
          { term: t('catalogPages.supplier.delivery.cutoff.label'), value: zone.cutoffTime ? t('catalogPages.supplier.delivery.cutoff.value', { time: zone.cutoffTime }) : null },
        ]
      : []),
    { term: t('catalogPages.supplier.delivery.minimum.label'), value: minimum.value, hint: minimum.value ? minimum.hint : undefined },
  ]
})

const zoneNames = computed(() => terms.value?.zones.map(zone => zone.zoneName).join(', ') ?? '')

const termsSourceLine = computed(() => {
  const current = terms.value
  if (!current) {
    return ''
  }
  return [
    t('status.source', { source: current.source }),
    current.updatedAt ? t('status.updatedAt', { date: formatDate(current.updatedAt) }) : t('catalogPages.supplier.delivery.dateUnknown'),
  ].join(', ')
})

/* ------------------------------------------------------------ assortment and documents */

const assortment = computed(() => {
  const current = supplier.value
  if (!current || viewState.value === 'empty') {
    return []
  }
  return offersForSupplier(current.id).flatMap((offer) => {
    const product = productById(offer.productId)
    return product ? [{ offer, product, unitPrice: unitPriceOf(offer) }] : []
  })
})

const documents = computed(() => (supplier.value && viewState.value !== 'empty' ? documentsFor(supplier.value.id) : []))

const openDocument = () => {
  toast({ title: t('catalogPages.supplier.documents.mockTitle'), description: t('catalogPages.supplier.documents.mockDescription'), tone: 'info' })
}

/* ------------------------------------------------------------ data about the data */

const sourceLine = computed(() => {
  const current = supplier.value
  if (!current) {
    return ''
  }
  return [
    current.source ? t('status.source', { source: current.source }) : '',
    current.updatedAt ? t('status.updatedAt', { date: formatDate(current.updatedAt) }) : t('catalogPages.supplier.data.dateUnknown'),
  ].filter(Boolean).join(', ')
})

const addToMine = () => {
  const current = supplier.value
  if (!current) {
    return
  }
  add(current.id)
  toast({
    title: t('catalogPages.supplier.add.toastTitle', { name: current.name }),
    description: t('catalogPages.supplier.add.toastDescription'),
    tone: 'success',
    action: { label: t('catalogPages.supplier.add.toastAction'), onClick: () => navigateTo('/my-suppliers') },
  })
}

const retry = () => navigateTo({ path: route.path, query: {} })
</script>

<template>
  <div>
    <!-- unknown supplier -->
    <template v-if="!supplier">
      <OPageHeader
        :title="$t('catalogPages.supplier.notFound.title')"
        :back="{ to: '/suppliers', label: $t('catalogPages.supplier.back') }"
      />
      <OCard padding="lg">
        <OEmptyState
          kind="nothing-found"
          icon="store"
          :title="$t('catalogPages.supplier.notFound.heading')"
          :description="$t('catalogPages.supplier.notFound.description')"
        >
          <template #actions>
            <OButton
              to="/suppliers"
              icon-left="store"
            >
              {{ $t('catalogPages.supplier.notFound.cta') }}
            </OButton>
          </template>
        </OEmptyState>
      </OCard>
    </template>

    <template v-else>
      <OPageHeader
        :title="supplier.name"
        :eyebrow="$t('catalogPages.supplier.eyebrow')"
        :description="supplier.description"
        :back="{ to: '/suppliers', label: $t('catalogPages.supplier.back') }"
      >
        <template
          v-if="canAdd || mine"
          #actions
        >
          <div
            v-if="canAdd"
            class="hidden @3xl:block"
          >
            <OButton
              icon-left="bookmark"
              @click="addToMine"
            >
              {{ $t('catalogPages.supplier.add.cta') }}
            </OButton>
          </div>
          <OBadge
            v-else
            tone="info"
            icon="bookmark"
          >
            {{ $t('catalog.supplier.mine') }}
          </OBadge>
        </template>

        <ul class="flex flex-wrap items-center gap-2">
          <li v-if="supplier.verification === 'verified'">
            <OTooltip :text="$t('catalogPages.supplier.verifiedTooltip')">
              <button
                type="button"
                class="rounded-control"
              >
                <OBadge
                  tone="success"
                  icon="shield"
                >
                  {{ $t('catalogPages.supplier.verified') }}
                </OBadge>
              </button>
            </OTooltip>
          </li>
          <li v-else>
            <OBadge
              tone="warn"
              icon="info"
            >
              {{ $t('catalogPages.supplier.foundInSources') }}
            </OBadge>
          </li>
          <li>
            <OBadge icon="info">
              {{ $t('catalogPages.common.demo') }}
            </OBadge>
          </li>
        </ul>
      </OPageHeader>

      <!-- error -->
      <OAlert
        v-if="viewState === 'error'"
        tone="error"
        :title="$t('catalogPages.supplier.error.title')"
      >
        {{ $t('catalogPages.supplier.error.description') }}
        <template #actions>
          <OButton
            size="sm"
            variant="secondary"
            icon-left="refresh"
            @click="retry"
          >
            {{ $t('catalogPages.catalog.error.retry') }}
          </OButton>
        </template>
      </OAlert>

      <!-- loading -->
      <div
        v-else-if="viewState === 'loading'"
        class="flex flex-col gap-6"
        aria-busy="true"
      >
        <p
          class="sr-only"
          role="status"
        >
          {{ $t('common.loading') }}
        </p>
        <div class="grid gap-6 @3xl:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]">
          <OSkeleton
            shape="block"
            height="16rem"
          />
          <OSkeleton
            shape="block"
            height="16rem"
          />
        </div>
        <OSkeleton
          shape="block"
          height="12rem"
        />
      </div>

      <div
        v-else
        class="flex flex-col gap-8"
      >
        <div class="grid gap-6 @3xl:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]">
          <!-- delivery terms for the current branch -->
          <OCard
            as="section"
            aria-labelledby="supplier-delivery-title"
          >
            <div>
              <h2
                id="supplier-delivery-title"
                class="text-lg font-semibold text-ink"
              >
                {{ $t('catalogPages.supplier.delivery.title') }}
              </h2>
              <p
                v-if="currentBranch"
                class="mt-1 text-sm text-muted"
              >
                {{ $t('catalogPages.supplier.delivery.forBranch', { branch: currentBranch.name, zone: branchZone ?? $t('home.branch.noZone') }) }}
              </p>
            </div>
            <div class="flex flex-col items-start gap-1.5">
              <OBadge
                :tone="coverage.tone"
                :icon="coverage.icon"
              >
                {{ $t(`catalogPages.coverage.${coverage.key}`) }}
              </OBadge>
              <p
                v-if="delivery.coverage !== 'YES'"
                class="text-sm text-muted"
              >
                {{ zoneNames
                  ? $t('catalogPages.supplier.delivery.zones', { zones: zoneNames })
                  : $t('catalogPages.supplier.delivery.zonesUnknown') }}
              </p>
            </div>
            <ODescriptionList
              :items="deliveryItems"
              :unknown-text="$t('catalogPages.common.notSpecified')"
            />
            <p
              v-if="terms?.notes"
              class="text-sm leading-relaxed text-ink"
            >
              {{ terms.notes }}
            </p>
            <template #footer>
              <p class="text-xs text-muted">
                {{ termsSourceLine }}
              </p>
            </template>
          </OCard>

          <!-- contacts -->
          <OCard
            as="section"
            aria-labelledby="supplier-contacts-title"
          >
            <h2
              id="supplier-contacts-title"
              class="text-lg font-semibold text-ink"
            >
              {{ $t('catalog.supplier.contacts') }}
            </h2>
            <ul
              v-if="contacts.length"
              class="flex flex-col items-start gap-2"
            >
              <li
                v-for="contact in contacts"
                :key="`${contact.channel}-${contact.value}`"
              >
                <OButton
                  variant="tonal"
                  :icon-left="contact.icon"
                  :href="contact.href"
                  :target="contact.channel === 'whatsapp' ? '_blank' : undefined"
                  :rel="contact.channel === 'whatsapp' ? 'noopener noreferrer' : undefined"
                  :aria-label="$t('catalog.supplier.contactFor', { channel: $t(`catalog.supplier.channel.${contact.channel}`), name: supplier.name })"
                >
                  {{ $t(`catalog.supplier.channel.${contact.channel}`) }} · {{ contact.value }}
                </OButton>
              </li>
            </ul>
            <p
              v-else
              class="text-sm text-muted"
            >
              {{ $t('catalog.supplier.contactsNone') }}
            </p>
            <p class="flex items-start gap-2 text-xs leading-relaxed text-muted">
              <OIcon
                name="info"
                :size="14"
                class="mt-px shrink-0"
              />
              {{ $t('catalogPages.supplier.contactsNote') }}
            </p>
          </OCard>
        </div>

        <!-- assortment -->
        <section
          aria-labelledby="supplier-assortment-title"
          class="flex flex-col gap-3"
        >
          <div>
            <h2
              id="supplier-assortment-title"
              class="text-lg font-semibold text-ink"
            >
              {{ $t('catalogPages.supplier.assortment.title') }}
            </h2>
            <p class="mt-1 text-sm text-muted">
              {{ $t('catalogPages.supplier.assortment.lead') }}
            </p>
          </div>
          <OCard
            v-if="assortment.length"
            padding="sm"
          >
            <ul class="divide-y divide-line">
              <li
                v-for="row in assortment"
                :key="row.offer.id"
                class="grid gap-2 py-3 first:pt-0 last:pb-0 @3xl:grid-cols-[minmax(0,2fr)_minmax(0,1.5fr)_minmax(0,1.5fr)] @3xl:items-center @3xl:gap-4"
              >
                <div class="min-w-0">
                  <NuxtLink
                    :to="`/catalog/${row.product.id}`"
                    class="text-sm font-semibold wrap-break-word text-ink no-underline hover:underline"
                  >
                    {{ row.product.name }}
                  </NuxtLink>
                  <p class="mt-0.5 text-xs text-muted">
                    {{ row.product.brand }} · {{ $t('catalogPages.product.offers.pack', { pack: formatPack(row.offer.pack) }) }}
                  </p>
                  <OBadge
                    v-if="row.offer.private"
                    tone="info"
                    icon="lock"
                    size="sm"
                    class="mt-1.5"
                  >
                    {{ $t('catalogPages.product.offers.tag.private') }}
                  </OBadge>
                </div>
                <div class="flex flex-col gap-0.5">
                  <OPrice
                    :value="row.offer.packPrice"
                    basis="pack"
                    size="sm"
                  />
                  <OPrice
                    :value="row.unitPrice"
                    :basis="row.product.unit"
                    size="sm"
                  />
                </div>
                <div class="flex flex-col items-start gap-1">
                  <ODataStatus
                    kind="price"
                    :value="row.offer.priceStatus"
                    size="sm"
                  />
                  <ODataStatus
                    kind="availability"
                    :value="row.offer.availability"
                    size="sm"
                  />
                </div>
              </li>
            </ul>
          </OCard>
          <OCard
            v-else
            padding="md"
          >
            <p class="text-sm text-muted">
              {{ $t('catalogPages.supplier.assortment.empty') }}
            </p>
          </OCard>
        </section>

        <!-- documents -->
        <section
          aria-labelledby="supplier-documents-title"
          class="flex flex-col gap-3"
        >
          <div>
            <h2
              id="supplier-documents-title"
              class="text-lg font-semibold text-ink"
            >
              {{ $t('catalogPages.supplier.documents.title') }}
            </h2>
            <p class="mt-1 text-sm text-muted">
              {{ $t('catalogPages.supplier.documents.lead') }}
            </p>
          </div>
          <ul
            v-if="documents.length"
            class="grid grid-cols-1 gap-4 @3xl:grid-cols-2 @6xl:grid-cols-3"
          >
            <li
              v-for="document in documents"
              :key="document.id"
              class="min-w-0"
            >
              <ODocumentItem
                :document="document"
                heading-tag="h3"
                @open="openDocument"
              />
            </li>
          </ul>
          <OCard
            v-else
            padding="md"
          >
            <p class="text-sm text-muted">
              {{ $t('catalogPages.supplier.documents.empty') }}
            </p>
          </OCard>
        </section>

        <!-- where the data comes from -->
        <OCard
          as="section"
          variant="mint"
          aria-labelledby="supplier-data-title"
        >
          <h2
            id="supplier-data-title"
            class="text-lg font-semibold text-ink"
          >
            {{ $t('catalogPages.supplier.data.title') }}
          </h2>
          <p class="text-sm text-ink">
            {{ supplier.origin === 'claimed' ? $t('catalog.supplier.originClaimed') : $t('catalog.supplier.originFound') }}
          </p>
          <p class="text-sm text-muted">
            {{ sourceLine }}
          </p>
          <p class="text-sm leading-relaxed text-ink">
            {{ supplier.verification === 'verified' ? $t('catalogPages.supplier.data.verified') : $t('catalogPages.supplier.data.unverified') }}
          </p>
          <p class="text-sm leading-relaxed text-muted">
            {{ $t('catalogPages.supplier.data.mine') }}
          </p>
          <template
            v-if="mine"
            #footer
          >
            <OButton
              v-if="can('SUPPLIERS_READ')"
              to="/my-suppliers"
              variant="secondary"
              size="sm"
              icon-right="arrow"
            >
              {{ $t('catalogPages.supplier.add.open') }}
            </OButton>
          </template>
        </OCard>
      </div>

      <OMobileAction v-if="canAdd && viewState !== 'error'">
        <OButton
          block
          icon-left="bookmark"
          @click="addToMine"
        >
          {{ $t('catalogPages.supplier.add.cta') }}
        </OButton>
      </OMobileAction>
    </template>
  </div>
</template>
