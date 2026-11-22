<script setup lang="ts">
import type { DeliveryCostRule, MinimumOrder, Money, ZoneTerms } from '~/utils/api-types-catalog'
import { contactLink } from '~/utils/catalog-api'
import { formatDate, formatMoney } from '~/utils/format'
import type { IconName } from '~/utils/icons'

/**
 * Supplier profile (F-CAT-06; C-09, C-05, S-01) on the real API: contacts only those specified,
 * delivery terms where UNKNOWN is «не указано» (never «бесплатно»), the supplier's offers and documents.
 * A provided document is «Предоставлено поставщиком», not «Проверено». No rating, no «Надёжный».
 * Opening a contact channel does not send or change anything.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
const route = useRoute()
const supplierId = computed(() => String(route.params.supplierId))
const { profile, offers, documents } = useSupplierProfile(() => supplierId.value)
const marks = useSupplierMarks()
const mark = computed(() => marks.markFor(supplierId.value))
const canMark = computed(() => marks.canEdit.value && marks.marks.value !== null)

const detail = computed(() => profile.data.value)
const notFound = computed(() => profile.error.value?.status === 404)
const offerItems = computed(() => offers.data.value?.items ?? [])
const documentItems = computed(() => documents.data.value ?? [])

useHead({ title: () => detail.value?.supplier.name ?? t('catalogPages.supplier.meta.title') })

const contactIcons: Record<string, IconName> = {
  WHATSAPP: 'external', PHONE: 'phone', EMAIL: 'mail', TELEGRAM: 'external', WEBSITE: 'link', INSTAGRAM: 'external',
}

const contacts = computed(() => (detail.value?.contacts ?? []).flatMap((contact) => {
  const href = contactLink(contact)
  return href ? [{ ...contact, href }] : []
}))

const money = (value: Money | null | undefined): string | null => formatMoney(value ?? null)

const costText = (rule: DeliveryCostRule): string => {
  switch (rule.kind) {
    case 'FIXED':
      return t('catalogPages.supplier.cost.FIXED', { cost: money(rule.cost) ?? '' })
    case 'FREE':
      return t('catalogPages.supplier.cost.FREE')
    case 'FREE_FROM':
      return rule.otherwise
        ? t('catalogPages.supplier.cost.FREE_FROM_OTHERWISE', { threshold: money(rule.threshold) ?? '', otherwise: money(rule.otherwise) ?? '' })
        : t('catalogPages.supplier.cost.FREE_FROM', { threshold: money(rule.threshold) ?? '' })
    case 'BY_AGREEMENT':
      return t('catalogPages.supplier.cost.BY_AGREEMENT')
    default:
      return t('catalogPages.common.notSpecified')
  }
}

const minimumText = (minimum: MinimumOrder): string => {
  if (minimum.kind === 'NONE') {
    return t('catalogPages.supplier.minimum.NONE')
  }
  if (minimum.kind === 'AMOUNT') {
    return t(`catalogPages.supplier.minimum.AMOUNT_${minimum.includesDelivery}`, { amount: money(minimum.amount) ?? '' })
  }
  return t('catalogPages.common.notSpecified')
}

const termsLine = (zone: ZoneTerms): string[] => [
  zone.leadTimeDays !== null ? t('catalogPages.supplier.lead', { days: zone.leadTimeDays }) : '',
  zone.deliveryDays && zone.deliveryDays.length > 0
    ? t('catalogPages.supplier.days', { days: zone.deliveryDays.map(day => t(`catalogPages.weekdays.${day}`)).join(', ') })
    : '',
  zone.cutoffTime ? t('catalogPages.supplier.cutoff', { time: zone.cutoffTime }) : '',
].filter(Boolean)

const sourceText = (source: { kind: string, label: string | null }): string => {
  if (source.label) {
    return source.label
  }
  const key = `catalogPages.source.${source.kind}`
  return t(key) === key ? '' : t(key)
}
</script>

<template>
  <div>
    <template v-if="notFound">
      <OPageHeader
        :title="$t('catalogPages.supplier.notFound.title')"
        :back="{ to: '/suppliers', label: $t('catalogPages.supplier.back') }"
      />
      <OCard padding="lg">
        <OEmptyState
          kind="nothing-found"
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
        :title="detail?.supplier.name ?? $t('common.loading')"
        :eyebrow="$t('catalogPages.supplier.eyebrow')"
        :back="{ to: '/suppliers', label: $t('catalogPages.supplier.back') }"
      >
        <template
          v-if="detail && canMark"
          #actions
        >
          <OSupplierMarkActions
            :name="detail.supplier.name"
            :mark="mark"
            :busy="marks.isBusy(supplierId)"
            size="md"
            @mark="marks.mark(supplierId, $event)"
            @clear="marks.clear(supplierId)"
          />
        </template>
      </OPageHeader>

      <OAlert
        v-if="mark === 'BLOCKED' && detail"
        tone="warn"
        :title="$t('supplierMarks.blockedNotice.title')"
        class="mb-6"
      >
        {{ $t('supplierMarks.blockedNotice.text') }}
      </OAlert>

      <OAlert
        v-if="profile.error.value"
        tone="error"
        :title="$t('catalogPages.supplier.error.title')"
      >
        {{ $t('catalogPages.supplier.error.description') }}
        <template #actions>
          <OButton
            size="sm"
            variant="secondary"
            icon-left="refresh"
            @click="profile.refresh()"
          >
            {{ $t('catalogPages.catalog.error.retry') }}
          </OButton>
        </template>
      </OAlert>

      <div
        v-else-if="profile.pending.value || !detail"
        class="flex flex-col gap-6"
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
          height="10rem"
        />
        <OSkeleton
          shape="block"
          height="14rem"
        />
      </div>

      <div
        v-else
        class="flex flex-col gap-8"
      >
        <OCard
          as="section"
          aria-labelledby="supplier-about-title"
        >
          <h2
            id="supplier-about-title"
            class="text-lg font-semibold text-ink"
          >
            {{ $t('catalogPages.supplier.about') }}
          </h2>
          <div class="flex flex-wrap gap-1.5">
            <OBadge
              v-if="mark === 'MINE' || (!marks.marks.value && detail.supplier.isMySupplier)"
              tone="info"
              icon="bookmark"
            >
              {{ $t('catalog.supplier.mine') }}
            </OBadge>
            <OBadge
              v-if="detail.supplier.isPrivateRecord"
              tone="info"
              icon="lock"
            >
              {{ $t('catalogPages.suppliers.privateRecord') }}
            </OBadge>
            <OBadge
              :tone="detail.supplier.verificationStatus === 'VERIFIED' ? 'success' : 'neutral'"
              :icon="detail.supplier.verificationStatus === 'VERIFIED' ? 'shield' : 'question'"
            >
              {{ $t(`catalogPages.suppliers.verification.${detail.supplier.verificationStatus}`) }}
            </OBadge>
          </div>
          <p
            v-if="detail.supplier.verificationStatus === 'VERIFIED'"
            class="text-xs text-muted"
          >
            {{ $t('catalogPages.supplier.verifiedNote') }}
          </p>
          <p
            v-if="detail.description"
            class="text-sm leading-relaxed text-pretty text-ink"
          >
            {{ detail.description }}
          </p>
          <dl class="grid gap-2 text-sm">
            <div class="flex items-baseline justify-between gap-4">
              <dt class="text-muted">
                {{ $t('catalogPages.supplier.legalName') }}
              </dt>
              <dd class="text-right text-ink">
                {{ detail.legalName ?? $t('catalogPages.common.notSpecified') }}
              </dd>
            </div>
            <div class="flex items-baseline justify-between gap-4">
              <dt class="text-muted">
                {{ $t('catalogPages.supplier.bin') }}
              </dt>
              <dd class="text-right text-ink tabular-nums">
                {{ detail.bin ?? $t('catalogPages.common.notSpecified') }}
              </dd>
            </div>
            <div class="flex items-baseline justify-between gap-4">
              <dt class="text-muted">
                {{ $t('catalogPages.supplier.categories') }}
              </dt>
              <dd class="text-right text-ink">
                {{ detail.categories.length > 0 ? detail.categories.map(c => c.name).join(' · ') : $t('catalogPages.common.notSpecified') }}
              </dd>
            </div>
          </dl>
          <p class="text-xs text-muted">
            <template v-if="sourceText(detail.source)">
              {{ $t('status.source', { source: sourceText(detail.source) }) }}<template v-if="detail.updatedAt">
                ,
              </template>
            </template>
            <template v-if="detail.updatedAt">
              {{ $t('status.updatedAt', { date: formatDate(detail.updatedAt) }) }}
            </template>
          </p>
        </OCard>

        <OCard
          as="section"
          aria-labelledby="supplier-contacts-title"
        >
          <h2
            id="supplier-contacts-title"
            class="text-lg font-semibold text-ink"
          >
            {{ $t('catalogPages.supplier.contacts') }}
          </h2>
          <ul
            v-if="contacts.length > 0"
            class="flex flex-wrap gap-2"
          >
            <li
              v-for="contact in contacts"
              :key="`${contact.kind}-${contact.value}`"
            >
              <OButton
                variant="tonal"
                size="sm"
                :icon-left="contactIcons[contact.kind]"
                :href="contact.href"
                target="_blank"
                rel="noopener noreferrer"
              >
                {{ contact.label ? `${$t(`catalogPages.supplier.channel.${contact.kind}`)} · ${contact.label}` : $t(`catalogPages.supplier.channel.${contact.kind}`) }}
              </OButton>
            </li>
          </ul>
          <p
            v-else
            class="text-sm text-muted"
          >
            {{ $t('catalogPages.supplier.contactsNone') }}
          </p>
          <p class="text-xs text-muted">
            {{ $t('catalogPages.supplier.contactsNote') }}
          </p>
        </OCard>

        <OCard
          as="section"
          aria-labelledby="supplier-address-title"
          data-test="supplier-address-card"
        >
          <h2
            id="supplier-address-title"
            class="text-lg font-semibold text-ink"
          >
            {{ $t('catalogPages.supplier.address.title') }}
          </h2>
          <template v-if="detail.address">
            <p class="flex items-start gap-2 text-sm text-ink">
              <OIcon
                name="pin"
                :size="16"
                class="mt-0.5 shrink-0 text-muted"
                aria-hidden="true"
              />
              <span class="min-w-0 break-words">{{ detail.address.line }}</span>
            </p>
            <p
              v-if="detail.address.comment"
              class="text-sm break-words text-muted"
            >
              {{ detail.address.comment }}
            </p>
            <OSupplierMap
              :line="detail.address.line"
              :location="detail.address.location"
              :title="detail.supplier.name"
            />
          </template>
          <p
            v-else
            class="text-sm text-muted"
          >
            {{ $t('catalogPages.supplier.address.none') }}
          </p>
        </OCard>

        <OCard
          as="section"
          aria-labelledby="supplier-delivery-title"
        >
          <h2
            id="supplier-delivery-title"
            class="text-lg font-semibold text-ink"
          >
            {{ $t('catalogPages.supplier.delivery') }}
          </h2>
          <div
            v-if="detail.deliveryTerms.forBranch"
            class="flex flex-wrap items-center gap-2 text-sm"
          >
            <span class="text-muted">{{ $t('catalogPages.supplier.forBranch') }}</span>
            <OZoneCoverage :value="detail.deliveryTerms.forBranch.coverage" />
            <span
              v-if="detail.deliveryTerms.forBranch.terms"
              class="text-ink"
            >{{ costText(detail.deliveryTerms.forBranch.terms.cost) }}</span>
          </div>
          <div
            v-else
            class="flex flex-wrap items-center gap-2 text-sm"
          >
            <OZoneCoverage :value="null" />
          </div>
          <dl class="grid gap-2 text-sm">
            <div class="flex items-baseline justify-between gap-4">
              <dt class="text-muted">
                {{ $t('catalogPages.supplier.minimumOrder') }}
              </dt>
              <dd class="text-right text-ink">
                {{ minimumText(detail.deliveryTerms.minimumOrder) }}
              </dd>
            </div>
          </dl>
          <div
            v-if="detail.deliveryTerms.pickup.available"
            class="rounded-component bg-mint p-3 text-sm"
            data-test="pickup-terms"
          >
            <p class="flex items-center gap-1.5 font-semibold text-ink">
              <OIcon
                name="store"
                :size="16"
                aria-hidden="true"
              />
              {{ $t('catalogPages.supplier.pickup.yes') }}
            </p>
            <p
              v-if="detail.deliveryTerms.pickup.note"
              class="text-ink"
            >
              {{ detail.deliveryTerms.pickup.note }}
            </p>
          </div>
          <ul
            v-if="detail.deliveryTerms.zones.length > 0"
            class="flex flex-col gap-3"
          >
            <li
              v-for="zone in detail.deliveryTerms.zones"
              :key="zone.zoneId"
              class="rounded-component bg-mint p-3 text-sm"
            >
              <p class="font-semibold text-ink">
                {{ zone.zoneName }}
              </p>
              <p class="text-ink">
                {{ costText(zone.cost) }}
              </p>
              <p
                v-if="termsLine(zone).length > 0"
                class="text-xs text-muted"
              >
                {{ termsLine(zone).join(' · ') }}
              </p>
            </li>
          </ul>
          <p
            v-else
            class="text-sm text-muted"
          >
            {{ $t('catalogPages.supplier.zonesNone') }}
          </p>
          <p
            v-if="detail.deliveryTerms.notes"
            class="text-sm text-ink"
          >
            {{ detail.deliveryTerms.notes }}
          </p>
          <p
            v-if="detail.deliveryTerms.updatedAt"
            class="text-xs text-muted"
          >
            {{ $t('status.updatedAt', { date: formatDate(detail.deliveryTerms.updatedAt) }) }}
          </p>
        </OCard>

        <OCard
          v-if="detail.dataFacts"
          as="section"
          aria-labelledby="supplier-facts-title"
        >
          <h2
            id="supplier-facts-title"
            class="text-lg font-semibold text-ink"
          >
            {{ $t('catalogPages.supplier.facts.title') }}
          </h2>
          <dl class="grid gap-2 text-sm">
            <div class="flex items-baseline justify-between gap-4">
              <dt class="text-muted">
                {{ $t('catalogPages.supplier.facts.priceList') }}
              </dt>
              <dd class="text-right text-ink">
                {{ detail.dataFacts.priceListUpdatedAt ? formatDate(detail.dataFacts.priceListUpdatedAt) : $t('catalogPages.common.notSpecified') }}
              </dd>
            </div>
            <div class="flex items-baseline justify-between gap-4">
              <dt class="text-muted">
                {{ $t('catalogPages.supplier.facts.knownPrice') }}
              </dt>
              <dd class="text-right text-ink tabular-nums">
                {{ detail.dataFacts.offersWithKnownPrice }} / {{ detail.dataFacts.offersTotal }}
              </dd>
            </div>
            <div class="flex items-baseline justify-between gap-4">
              <dt class="text-muted">
                {{ $t('catalogPages.supplier.facts.needsUpdate') }}
              </dt>
              <dd class="text-right text-ink tabular-nums">
                {{ detail.dataFacts.offersNeedingUpdate }}
              </dd>
            </div>
          </dl>
        </OCard>

        <section
          aria-labelledby="supplier-offers-title"
          class="flex flex-col gap-4"
        >
          <h2
            id="supplier-offers-title"
            class="text-lg font-semibold text-ink"
          >
            {{ $t('catalogPages.supplier.offers') }}
          </h2>
          <OSkeleton
            v-if="offers.pending.value"
            shape="block"
            height="8rem"
          />
          <OAlert
            v-else-if="offers.error.value"
            tone="error"
            :title="$t('catalogPages.supplier.error.title')"
          >
            <template #actions>
              <OButton
                size="sm"
                variant="secondary"
                icon-left="refresh"
                @click="offers.refresh()"
              >
                {{ $t('catalogPages.catalog.error.retry') }}
              </OButton>
            </template>
          </OAlert>
          <OCard
            v-else-if="offerItems.length === 0"
            padding="lg"
          >
            <OEmptyState
              kind="no-data"
              icon="package"
              :title="$t('catalogPages.supplier.offersEmpty.title')"
              :description="$t('catalogPages.supplier.offersEmpty.description')"
            />
          </OCard>
          <ul
            v-else
            class="grid gap-4 md:grid-cols-2 xl:grid-cols-3"
          >
            <li
              v-for="offer in offerItems"
              :key="offer.id"
            >
              <OCatalogOffer
                :offer="offer"
                by="title"
                class="h-full"
              />
            </li>
          </ul>
        </section>

        <section
          aria-labelledby="supplier-documents-title"
          class="flex flex-col gap-4"
        >
          <h2
            id="supplier-documents-title"
            class="text-lg font-semibold text-ink"
          >
            {{ $t('catalogPages.supplier.documents') }}
          </h2>
          <OSkeleton
            v-if="documents.pending.value"
            shape="block"
            height="6rem"
          />
          <OAlert
            v-else-if="documents.error.value"
            tone="error"
            :title="$t('catalogPages.supplier.error.title')"
          >
            <template #actions>
              <OButton
                size="sm"
                variant="secondary"
                icon-left="refresh"
                @click="documents.refresh()"
              >
                {{ $t('catalogPages.catalog.error.retry') }}
              </OButton>
            </template>
          </OAlert>
          <OCard
            v-else-if="documentItems.length === 0"
            padding="lg"
          >
            <OEmptyState
              kind="no-data"
              icon="file"
              :title="$t('catalogPages.supplier.documentsEmpty.title')"
              :description="$t('catalogPages.supplier.documentsEmpty.description')"
            />
          </OCard>
          <ul
            v-else
            class="flex flex-col gap-3"
          >
            <li
              v-for="document in documentItems"
              :key="document.id"
            >
              <OCard
                as="article"
                padding="sm"
                :aria-labelledby="`doc-${document.id}`"
              >
                <div class="flex flex-wrap items-start justify-between gap-2">
                  <div class="min-w-0">
                    <h3
                      :id="`doc-${document.id}`"
                      class="text-base font-semibold text-ink"
                    >
                      {{ document.title }}
                    </h3>
                    <p class="text-xs text-muted">
                      {{ document.typeName }}
                    </p>
                  </div>
                  <OBadge
                    :tone="document.status === 'VERIFIED' ? 'success' : document.status === 'EXPIRED' ? 'warn' : 'neutral'"
                    :icon="document.status === 'VERIFIED' ? 'shield' : 'file'"
                  >
                    {{ $t(`catalogPages.supplier.docStatus.${document.status}`) }}
                  </OBadge>
                </div>
                <p
                  v-if="document.verification"
                  class="text-xs text-muted"
                >
                  {{ $t('catalogPages.supplier.docChecked', { date: formatDate(document.verification.checkedAt), registry: document.verification.registry }) }}
                </p>
                <p class="text-xs text-muted">
                  <template v-if="document.validUntil">
                    {{ $t('catalogPages.supplier.docValidUntil', { date: formatDate(`${document.validUntil}T12:00:00`) }) }}
                  </template>
                  <template v-if="document.visibility === 'ON_REQUEST'">
                    {{ document.validUntil ? ' · ' : '' }}{{ $t('catalogPages.supplier.docOnRequest') }}
                  </template>
                </p>
              </OCard>
            </li>
          </ul>
        </section>
      </div>
    </template>
  </div>
</template>
