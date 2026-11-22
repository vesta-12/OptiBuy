<script setup lang="ts">
import { formatDate } from '~/utils/format'
import { deliveryGaps } from '~/utils/supplier-view'

/**
 * Обзор кабинета поставщика (F-SUP-10, S-03, D-08, K-1) на настоящем API. Эндпоинта обзора на бэкенде
 * пока нет, поэтому картина собирается из профиля, списка предложений (счётчики берутся из
 * `totalElements` фильтров) и условий доставки. Документы, заявка на проверку и импорт самим
 * поставщиком отложены (D-27): здесь об этом сказано прямо, без выдуманных цифр.
 * Одна задача: понять, чего не хватает, чтобы кафе увидели актуальные предложения. Только факты.
 */
definePageMeta({ layout: 'supplier' })

const { t } = useI18n()
useHead({ title: () => t('supplierCabinet.overview.title') })

const { can, activeMembership } = useSession()
const api = useSupplierApi()
const organizationId = useSupplierOrganizationId()
const profileState = useOwnSupplierProfile()

type OfferCounts = { published: number, draft: number, total: number, needsUpdate: number, unmatched: number }

const counts = useRemote<OfferCounts>(async () => {
  const total = async (query: Parameters<typeof api.listOffers>[0]) => (await api.listOffers({ ...query, size: 1 })).totalElements
  const [published, draft, needsUpdate, unmatched] = await Promise.all([
    total({ status: 'PUBLISHED' }),
    total({ status: 'DRAFT' }),
    total({ needsUpdate: true }),
    total({ unmatched: true }),
  ])
  return { published, draft, total: published + draft, needsUpdate, unmatched }
}, [organizationId], { enabled: () => organizationId.value !== null })

const terms = useRemote(() => api.getDeliveryTerms(), [organizationId], { enabled: () => organizationId.value !== null })

const profile = computed(() => profileState.profile.value)
const verified = computed(() => profileState.verified.value)
const loading = computed(() => (profileState.pending.value && profile.value === null) || (counts.pending.value && counts.data.value === null))
const failed = computed(() => profileState.error.value !== null || counts.error.value !== null)
const retry = async () => {
  await Promise.all([profileState.refresh(), counts.refresh(), terms.refresh()])
}

useTour('supplier-home', { ready: () => !loading.value && !failed.value })

const isEmpty = computed(() => counts.data.value !== null && counts.data.value.total === 0)
const gaps = computed(() => (terms.data.value ? deliveryGaps(terms.data.value) : null))

const deliveryProblems = computed(() => {
  const found = gaps.value
  if (!found) {
    return []
  }
  const problems: string[] = []
  if (found.servedCount === 0) {
    problems.push(t('supplierCabinet.overview.missing.deliveryNoZones'))
  }
  if (found.unknownCostCount > 0) {
    problems.push(t('supplierCabinet.overview.missing.deliveryUnknownCost', { count: found.unknownCostCount }))
  }
  if (found.minimumUnknown) {
    problems.push(t('supplierCabinet.overview.missing.deliveryMinimum'))
  }
  return problems
})

const facts = computed(() => [
  { term: t('supplierCabinet.overview.facts.needsUpdate'), value: counts.data.value ? String(counts.data.value.needsUpdate) : null },
  { term: t('supplierCabinet.overview.facts.deliveryUpdatedAt'), value: terms.data.value?.updatedAt ? formatDate(terms.data.value.updatedAt) : null },
  { term: t('supplierCabinet.overview.facts.profileUpdatedAt'), value: profile.value?.updatedAt ? formatDate(profile.value.updatedAt) : null },
])
</script>

<template>
  <div>
    <OPageHeader
      :title="$t('supplierCabinet.overview.title')"
      :eyebrow="activeMembership?.organizationName"
      :description="$t('supplierCabinet.overview.description')"
    />

    <div
      v-if="loading"
      class="grid grid-cols-1 gap-6"
      aria-busy="true"
    >
      <div class="grid grid-cols-2 gap-4 @4xl:grid-cols-4">
        <OSkeleton
          v-for="index in 4"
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
      v-else-if="failed"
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
        tone="warn"
        :title="$t('supplierCabinet.overview.banner.UNVERIFIED.title')"
      >
        <p>{{ $t('supplierCabinet.overview.banner.UNVERIFIED.body') }}</p>
        <ul class="mt-2 flex list-disc flex-col gap-1 pl-4">
          <li>{{ $t('supplierCabinet.overview.banner.limit.profile') }}</li>
          <li>{{ $t('supplierCabinet.overview.banner.limit.offers') }}</li>
          <li>{{ $t('supplierCabinet.overview.banner.limit.prepare') }}</li>
        </ul>
        <p class="mt-2">
          {{ $t('supplierCabinet.overview.banner.byOperator') }}
        </p>
      </OAlert>

      <OAlert
        v-if="profile && profile.address === null"
        tone="warn"
        data-test="address-missing"
      >
        {{ $t('supplierCabinet.overview.addressMissing.text') }}
        <template
          v-if="can('PROFILE_MANAGE')"
          #actions
        >
          <OButton
            to="/supplier/profile"
            variant="secondary"
            size="sm"
            icon-right="arrow"
          >
            {{ $t('supplierCabinet.overview.addressMissing.action') }}
          </OButton>
        </template>
      </OAlert>

      <OEmptyState
        v-if="isEmpty"
        kind="no-data"
        icon="package"
        :title="$t('supplierCabinet.overview.empty.title')"
        :description="$t('supplierCabinet.overview.empty.descriptionOperator')"
      >
        <template
          v-if="can('CATALOG_MANAGE')"
          #actions
        >
          <OButton
            to="/supplier/offers?new=1"
            icon-left="plus"
          >
            {{ $t('supplierCabinet.overview.actions.addOffer') }}
          </OButton>
        </template>
      </OEmptyState>

      <section
        v-else-if="counts.data.value"
        aria-labelledby="overview-offers"
      >
        <h2
          id="overview-offers"
          class="mb-3 text-sm font-semibold text-ink"
        >
          {{ $t('supplierCabinet.overview.offersTitle') }}
        </h2>
        <div class="grid grid-cols-2 gap-4 @4xl:grid-cols-4">
          <OStatCard
            :label="$t('supplierCabinet.overview.stats.total')"
            :value="counts.data.value.total"
            icon="package"
            to="/supplier/offers"
          />
          <OStatCard
            :label="$t('supplierCabinet.overview.stats.published')"
            :value="counts.data.value.published"
            icon="eye"
            tone="success"
            :hint="verified ? undefined : $t('supplierCabinet.overview.stats.publishedHidden')"
            to="/supplier/offers?status=PUBLISHED"
          />
          <OStatCard
            :label="$t('supplierCabinet.overview.stats.needsUpdate')"
            :value="counts.data.value.needsUpdate"
            icon="refresh"
            :tone="counts.data.value.needsUpdate > 0 ? 'warn' : 'neutral'"
            :hint="$t('supplierCabinet.overview.stats.needsUpdateHint')"
            to="/supplier/offers?needsUpdate=1"
          />
          <OStatCard
            :label="$t('supplierCabinet.overview.stats.unmatched')"
            :value="counts.data.value.unmatched"
            icon="compare"
            :tone="counts.data.value.unmatched > 0 ? 'warn' : 'neutral'"
            :hint="$t('supplierCabinet.overview.stats.unmatchedHint')"
            to="/supplier/offers?unmatched=1"
          />
        </div>
      </section>

      <div class="grid grid-cols-1 gap-6 @4xl:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]">
        <section
          aria-labelledby="overview-missing"
          data-tour="supplier-checklist"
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
                  <p class="mt-1 text-sm text-muted">
                    {{ $t('supplierCabinet.overview.missing.documentsLater') }}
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
                    v-else-if="gaps"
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
                  to="/supplier/offers?new=1"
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
              <p class="text-sm text-muted">
                {{ $t('supplierCabinet.overview.lastImport.byOperator') }}
              </p>
              <OButton
                to="/supplier/imports"
                variant="ghost"
                size="sm"
                icon-right="arrow"
                class="self-start"
              >
                {{ $t('supplierCabinet.overview.lastImport.open') }}
              </OButton>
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
          <ODescriptionList :items="facts" />
          <p class="text-xs text-muted">
            {{ $t('supplierCabinet.overview.facts.note') }}
          </p>
        </OCard>
      </section>
    </div>
  </div>
</template>
