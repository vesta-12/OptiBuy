<script setup lang="ts">
import { demoImports } from '~/mocks/imports'
import { useDemoSession } from '~/mocks/session'
import {
  VERIFICATION_STATUSES,
  deliveryGaps,
  demoDelivery,
  demoDocuments,
  demoOffers,
  documentRequirements,
  offerCounts,
  supplierDataFacts,
  useDemoRetry,
  useDemoVerification,
  type VerificationStatus,
} from '~/mocks/supplier'
import { useDemoViewState } from '~/mocks/state'
import { formatDate } from '~/utils/format'

/**
 * Обзор кабинета поставщика (F-SUP-10, S-03, D-08, K-1). Одна задача: понять, чего не хватает,
 * чтобы кафе увидели актуальные предложения. Только факты — без рейтинга и баллов.
 */
definePageMeta({ layout: 'supplier' })

const { t } = useI18n()
useHead({ title: () => t('supplierCabinet.overview.title') })

const { can, organization } = useDemoSession()
const viewState = useDemoViewState()
const retry = useDemoRetry()
const verification = useDemoVerification()

const offers = demoOffers()
const documents = demoDocuments()
const delivery = demoDelivery()
const lastImport = demoImports()[0]!

const isEmpty = computed(() => viewState.value === 'empty')
const counts = computed(() => offerCounts(isEmpty.value ? [] : offers))
const facts = computed(() => supplierDataFacts(isEmpty.value ? [] : offers, documents, delivery))
const gaps = deliveryGaps(delivery)

const categoryIds = [...new Set(offers.filter(offer => offer.status !== 'ARCHIVED').map(offer => offer.categoryId).filter((id): id is string => id !== null))]
const missing = computed(() => {
  const requirements = documentRequirements(documents, categoryIds).filter(item => item.satisfiedBy.length === 0)
  const byCategory = new Map<string, { name: string, types: string[] }>()
  for (const item of requirements) {
    const entry = byCategory.get(item.categoryId) ?? { name: item.categoryName, types: [] }
    entry.types.push(t(`supplierCabinet.docTypes.${item.type}`))
    byCategory.set(item.categoryId, entry)
  }
  return [...byCategory.entries()].map(([id, value]) => ({ id, ...value }))
})

const deliveryProblems = computed(() => {
  const problems: string[] = []
  if (gaps.servedCount === 0) {
    problems.push(t('supplierCabinet.overview.missing.deliveryNoZones'))
  }
  if (gaps.unknownCostCount > 0) {
    problems.push(t('supplierCabinet.overview.missing.deliveryUnknownCost', { count: gaps.unknownCostCount }))
  }
  if (gaps.minimumUnknown) {
    problems.push(t('supplierCabinet.overview.missing.deliveryMinimum'))
  }
  return problems
})

const verified = computed(() => verification.value === 'VERIFIED')
const bannerTone = computed(() => ({ UNVERIFIED: 'warn', PENDING: 'info', REJECTED: 'error', VERIFIED: 'success' } as const)[verification.value])
const bannerCta = computed(() => (verification.value === 'PENDING' ? 'status' : verification.value === 'REJECTED' ? 'retry' : 'start'))

const importTone = computed(() => ({
  UPLOADED: 'neutral', PARSING: 'info', NEEDS_MAPPING: 'warn', READY_FOR_REVIEW: 'warn',
  PUBLISHING: 'info', PUBLISHED: 'success', FAILED: 'error', CANCELLED: 'neutral',
} as const)[lastImport.status])

const demoOptions = computed(() => VERIFICATION_STATUSES.map(status => ({ value: status, label: t(`supplierCabinet.verification.status.${status}`) })))
const demoModel = computed({
  get: () => verification.value,
  set: (value: string) => {
    verification.value = value as VerificationStatus
  },
})
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('supplierCabinet.overview.title')"
      :eyebrow="organization.name"
      :description="$t('supplierCabinet.overview.description')"
    />

    <div
      v-if="viewState === 'loading'"
      class="grid grid-cols-1 gap-6"
      aria-busy="true"
    >
      <div class="grid grid-cols-2 gap-4 @4xl:grid-cols-5">
        <OSkeleton
          v-for="index in 5"
          :key="index"
          shape="block"
          height="7rem"
        />
      </div>
      <OSkeleton
        shape="block"
        height="12rem"
      />
      <p
        class="sr-only"
        role="status"
      >
        {{ $t('common.loading') }}
      </p>
    </div>

    <OAlert
      v-else-if="viewState === 'error'"
      tone="error"
      :title="$t('supplierCabinet.common.errorTitle')"
    >
      {{ $t('supplierCabinet.common.errorBody') }}
      <template #actions>
        <OButton
          variant="secondary"
          size="sm"
          icon-left="refresh"
          @click="retry"
        >
          {{ $t('supplierCabinet.common.retry') }}
        </OButton>
      </template>
    </OAlert>

    <div
      v-else
      class="flex flex-col gap-8"
    >
      <OAlert
        v-if="!verified"
        :tone="bannerTone"
        :title="$t(`supplierCabinet.overview.banner.${verification}.title`)"
      >
        <p>{{ $t(`supplierCabinet.overview.banner.${verification}.body`) }}</p>
        <ul class="mt-2 flex list-disc flex-col gap-1 pl-4">
          <li>{{ $t('supplierCabinet.overview.banner.limit.profile') }}</li>
          <li>{{ $t('supplierCabinet.overview.banner.limit.offers') }}</li>
          <li>{{ $t('supplierCabinet.overview.banner.limit.prepare') }}</li>
        </ul>
        <template
          v-if="can('PROFILE_MANAGE')"
          #actions
        >
          <OButton
            to="/supplier/verification"
            size="sm"
            icon-right="arrow"
          >
            {{ $t(`supplierCabinet.overview.banner.cta.${bannerCta}`) }}
          </OButton>
        </template>
      </OAlert>

      <OEmptyState
        v-if="isEmpty"
        kind="no-data"
        icon="upload"
        :title="$t('supplierCabinet.overview.empty.title')"
        :description="$t('supplierCabinet.overview.empty.description')"
      >
        <template
          v-if="can('CATALOG_MANAGE')"
          #actions
        >
          <OButton
            to="/supplier/imports"
            icon-left="upload"
          >
            {{ $t('supplierCabinet.overview.actions.upload') }}
          </OButton>
          <OButton
            to="/supplier/offers?new=1"
            variant="secondary"
            icon-left="plus"
          >
            {{ $t('supplierCabinet.overview.actions.addOffer') }}
          </OButton>
        </template>
      </OEmptyState>

      <section
        v-else
        aria-labelledby="overview-offers"
      >
        <h2
          id="overview-offers"
          class="mb-3 text-sm font-semibold text-ink"
        >
          {{ $t('supplierCabinet.overview.offersTitle') }}
        </h2>
        <div class="grid grid-cols-2 gap-4 @4xl:grid-cols-5">
          <OStatCard
            :label="$t('supplierCabinet.overview.stats.total')"
            :value="counts.total"
            icon="package"
            to="/supplier/offers"
          />
          <OStatCard
            :label="$t('supplierCabinet.overview.stats.published')"
            :value="counts.published"
            icon="eye"
            tone="success"
            :hint="verified ? undefined : $t('supplierCabinet.overview.stats.publishedHidden')"
            to="/supplier/offers?status=PUBLISHED"
          />
          <OStatCard
            :label="$t('supplierCabinet.overview.stats.needsUpdate')"
            :value="counts.needsUpdate"
            icon="refresh"
            :tone="counts.needsUpdate > 0 ? 'warn' : 'neutral'"
            :hint="$t('supplierCabinet.overview.stats.needsUpdateHint')"
            to="/supplier/offers?needsUpdate=1"
          />
          <OStatCard
            :label="$t('supplierCabinet.overview.stats.unknownPrice')"
            :value="counts.unknownPrice"
            icon="question"
            :tone="counts.unknownPrice > 0 ? 'warn' : 'neutral'"
            :hint="$t('supplierCabinet.overview.stats.unknownPriceHint')"
            to="/supplier/offers?priceUnknown=1"
          />
          <OStatCard
            :label="$t('supplierCabinet.overview.stats.unmatched')"
            :value="counts.unmatched"
            icon="compare"
            :tone="counts.unmatched > 0 ? 'warn' : 'neutral'"
            :hint="$t('supplierCabinet.overview.stats.unmatchedHint')"
            to="/supplier/offers?unmatched=1"
          />
        </div>
      </section>

      <div class="grid grid-cols-1 gap-6 @4xl:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]">
        <section
          aria-labelledby="overview-missing"
          class="min-w-0"
        >
          <OCard>
            <h2
              id="overview-missing"
              class="font-display text-base font-semibold text-ink"
            >
              {{ $t('supplierCabinet.overview.missing.title') }}
            </h2>
            <p class="text-sm text-muted">
              {{ $t('supplierCabinet.overview.missing.description') }}
            </p>
            <ul class="flex flex-col divide-y divide-line">
              <li class="flex min-w-0 items-start gap-3 py-3 first:pt-0">
                <OIcon
                  name="file"
                  tone="mint"
                  :size="18"
                />
                <div class="min-w-0 flex-1">
                  <h3 class="text-sm font-semibold text-ink">
                    {{ $t('supplierCabinet.overview.missing.documents') }}
                  </h3>
                  <ul
                    v-if="missing.length > 0"
                    class="mt-1 flex flex-col gap-1 text-sm text-ink"
                  >
                    <li
                      v-for="item in missing"
                      :key="item.id"
                      class="wrap-break-word"
                    >
                      <span class="font-medium">{{ item.name }}:</span> {{ item.types.join(', ') }}
                    </li>
                  </ul>
                  <p
                    v-else
                    class="mt-1 flex items-center gap-1.5 text-sm text-success"
                  >
                    <OIcon
                      name="checkcircle"
                      :size="16"
                    />
                    {{ $t('supplierCabinet.overview.missing.documentsOk') }}
                  </p>
                  <p class="mt-1 text-xs text-muted">
                    {{ $t('supplierCabinet.overview.missing.documentsNote') }}
                  </p>
                </div>
                <OButton
                  to="/supplier/documents"
                  variant="ghost"
                  size="sm"
                  icon-right="chevron"
                  :aria-label="$t('supplierCabinet.overview.missing.openDocuments')"
                >
                  {{ $t('supplierCabinet.overview.missing.open') }}
                </OButton>
              </li>
              <li class="flex min-w-0 items-start gap-3 py-3 last:pb-0">
                <OIcon
                  name="truck"
                  tone="mint"
                  :size="18"
                />
                <div class="min-w-0 flex-1">
                  <h3 class="text-sm font-semibold text-ink">
                    {{ $t('supplierCabinet.overview.missing.delivery') }}
                  </h3>
                  <ul
                    v-if="deliveryProblems.length > 0"
                    class="mt-1 flex flex-col gap-1 text-sm text-ink"
                  >
                    <li
                      v-for="problem in deliveryProblems"
                      :key="problem"
                    >
                      {{ problem }}
                    </li>
                  </ul>
                  <p
                    v-else
                    class="mt-1 flex items-center gap-1.5 text-sm text-success"
                  >
                    <OIcon
                      name="checkcircle"
                      :size="16"
                    />
                    {{ $t('supplierCabinet.overview.missing.deliveryOk') }}
                  </p>
                  <p class="mt-1 text-xs text-muted">
                    {{ $t('supplierCabinet.overview.missing.deliveryNote') }}
                  </p>
                </div>
                <OButton
                  to="/supplier/delivery"
                  variant="ghost"
                  size="sm"
                  icon-right="chevron"
                  :aria-label="$t('supplierCabinet.overview.missing.openDelivery')"
                >
                  {{ $t('supplierCabinet.overview.missing.open') }}
                </OButton>
              </li>
            </ul>
          </OCard>
        </section>

        <div class="flex min-w-0 flex-col gap-6">
          <section aria-labelledby="overview-actions">
            <OCard>
              <h2
                id="overview-actions"
                class="font-display text-base font-semibold text-ink"
              >
                {{ $t('supplierCabinet.overview.actions.title') }}
              </h2>
              <div
                v-if="can('CATALOG_MANAGE')"
                class="flex flex-col gap-2"
              >
                <OButton
                  to="/supplier/imports"
                  icon-left="upload"
                  class="max-md:hidden"
                >
                  {{ $t('supplierCabinet.overview.actions.upload') }}
                </OButton>
                <OButton
                  to="/supplier/offers?new=1"
                  variant="secondary"
                  icon-left="plus"
                >
                  {{ $t('supplierCabinet.overview.actions.addOffer') }}
                </OButton>
                <OButton
                  to="/supplier/offers?needsUpdate=1"
                  variant="secondary"
                  icon-left="refresh"
                >
                  {{ $t('supplierCabinet.overview.actions.confirm') }}
                </OButton>
                <p class="text-xs text-muted">
                  {{ $t('supplierCabinet.overview.actions.confirmHint') }}
                </p>
              </div>
              <p
                v-else
                class="text-sm text-muted"
              >
                {{ $t('supplierCabinet.common.readOnly') }}
              </p>
            </OCard>
          </section>

          <section aria-labelledby="overview-import">
            <OCard>
              <h2
                id="overview-import"
                class="font-display text-base font-semibold text-ink"
              >
                {{ $t('supplierCabinet.overview.lastImport.title') }}
              </h2>
              <div
                v-if="!isEmpty"
                class="flex min-w-0 flex-col gap-2 text-sm"
              >
                <p class="font-medium wrap-break-word text-ink">
                  {{ lastImport.file.name }}
                </p>
                <div class="flex flex-wrap items-center gap-2">
                  <OBadge :tone="importTone">
                    {{ $t(`supplierCabinet.imports.status.${lastImport.status}`) }}
                  </OBadge>
                  <span class="text-xs text-muted">{{ formatDate(lastImport.createdAt) }}</span>
                </div>
                <OButton
                  :to="`/supplier/imports/${lastImport.id}`"
                  variant="ghost"
                  size="sm"
                  icon-right="arrow"
                  class="self-start"
                >
                  {{ $t('supplierCabinet.overview.lastImport.open') }}
                </OButton>
              </div>
              <p
                v-else
                class="text-sm text-muted"
              >
                {{ $t('supplierCabinet.overview.lastImport.none') }}
              </p>
            </OCard>
          </section>
        </div>
      </div>

      <section aria-labelledby="overview-facts">
        <OCard>
          <h2
            id="overview-facts"
            class="font-display text-base font-semibold text-ink"
          >
            {{ $t('supplierCabinet.overview.facts.title') }}
          </h2>
          <p class="text-sm text-muted">
            {{ $t('supplierCabinet.overview.facts.description') }}
          </p>
          <ODescriptionList
            :items="[
              { term: $t('supplierCabinet.overview.facts.priceListUpdatedAt'), value: facts.priceListUpdatedAt ? formatDate(facts.priceListUpdatedAt) : null },
              { term: $t('supplierCabinet.overview.facts.knownPrice'), value: $t('supplierCabinet.overview.facts.knownPriceValue', { known: facts.offersWithKnownPrice, total: facts.offersTotal }) },
              { term: $t('supplierCabinet.overview.facts.needsUpdate'), value: String(facts.offersNeedingUpdate) },
              { term: $t('supplierCabinet.overview.facts.deliveryUpdatedAt'), value: facts.deliveryTermsUpdatedAt ? formatDate(facts.deliveryTermsUpdatedAt) : null },
              { term: $t('supplierCabinet.overview.facts.documents'), value: $t('supplierCabinet.overview.facts.documentsValue', { provided: facts.documentsProvided, verified: facts.documentsVerified }) },
            ]"
          />
          <p class="text-xs text-muted">
            {{ $t('supplierCabinet.overview.facts.note') }}
          </p>
        </OCard>
      </section>

      <section
        aria-labelledby="overview-demo"
        class="rounded-component border border-dashed border-line-strong p-4"
      >
        <h2
          id="overview-demo"
          class="text-xs font-semibold tracking-wide text-muted uppercase"
        >
          {{ $t('supplierCabinet.common.demoTitle') }}
        </h2>
        <p class="mt-1 mb-3 text-xs text-muted">
          {{ $t('supplierCabinet.common.demoVerification') }}
        </p>
        <div class="max-w-full overflow-x-auto">
          <OSegmented
            v-model="demoModel"
            :options="demoOptions"
            :label="$t('supplierCabinet.common.demoVerificationLabel')"
          />
        </div>
      </section>
    </div>

    <OMobileAction v-if="can('CATALOG_MANAGE') && viewState === 'ready'">
      <OButton
        to="/supplier/imports"
        block
        icon-left="upload"
      >
        {{ $t('supplierCabinet.overview.actions.upload') }}
      </OButton>
    </OMobileAction>
  </div>
</template>
