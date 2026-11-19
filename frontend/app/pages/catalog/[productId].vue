<script setup lang="ts">
import { priceBasis, unitText, type OfferSort } from '~/utils/catalog-api'
import type { SelectOption } from '~/utils/forms'

/**
 * Product page (F-CAT-02, F-CAT-03, F-PRC-02; C-02, C-03, C-08) on the real API: product detail,
 * its offers (sort, «показать неподходящие») and «Добавить в потребность». Price is «от …» from known
 * prices only; price status, availability and zone coverage are separate facts on each offer.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
const route = useRoute()
const { can } = useSession()
const need = useAddToNeed()

const productId = computed(() => String(route.params.productId))
const product = useCatalogProduct(() => productId.value)

const sort = ref<OfferSort>('unitPrice')
const includeUnsuitable = ref(false)
const offers = useProductOffers(() => productId.value, () => ({
  sort: sort.value,
  includeUnsuitable: includeUnsuitable.value,
  size: 50,
}))

const detail = computed(() => product.data.value)
const offerItems = computed(() => offers.data.value?.items ?? [])
const canEdit = computed(() => can('PURCHASES_EDIT'))
const notFound = computed(() => product.error.value?.status === 404)

useTour('product', { ready: () => Boolean(detail.value) && !offers.pending.value && offerItems.value.length > 0 })

useHead({ title: () => detail.value?.name ?? t('catalogPages.product.meta.title') })

const sortOptions = computed<SelectOption[]>(() => [
  { value: 'unitPrice', label: t('catalogPages.product.sort.unitPrice') },
  { value: 'supplierName', label: t('catalogPages.product.sort.supplierName') },
  { value: 'priceUpdatedAt', label: t('catalogPages.product.sort.priceUpdatedAt') },
])

const priceFrom = computed(() => {
  const from = detail.value?.offers.priceFrom
  return from ? { money: from.amount, basis: priceBasis(from.per), unit: unitText(from.per) } : null
})

const openAdd = (): void => {
  if (detail.value) {
    need.open({ id: detail.value.id, name: detail.value.name, baseUnit: detail.value.baseUnit })
  }
}

const offersError = computed(() => offers.error.value)
</script>

<template>
  <div>
    <template v-if="notFound">
      <OPageHeader
        :title="$t('catalogPages.product.notFound.title')"
        :back="{ to: '/catalog', label: $t('catalogPages.product.back') }"
      />
      <OCard padding="lg">
        <OEmptyState
          kind="nothing-found"
          :title="$t('catalogPages.product.notFound.heading')"
          :description="$t('catalogPages.product.notFound.description')"
        >
          <template #actions>
            <OButton
              to="/catalog"
              icon-left="grid"
            >
              {{ $t('catalogPages.product.notFound.cta') }}
            </OButton>
          </template>
        </OEmptyState>
      </OCard>
    </template>

    <template v-else>
      <OPageHeader
        :title="detail?.name ?? $t('common.loading')"
        :eyebrow="detail ? [detail.categoryName, detail.brand].filter(Boolean).join(' · ') : undefined"
        :back="{ to: '/catalog', label: $t('catalogPages.product.back') }"
      />

      <OAlert
        v-if="product.error.value"
        tone="error"
        :title="$t('catalogPages.product.error.title')"
      >
        {{ $t('catalogPages.product.error.description') }}
        <template #actions>
          <OButton
            size="sm"
            variant="secondary"
            icon-left="refresh"
            @click="product.refresh()"
          >
            {{ $t('catalogPages.catalog.error.retry') }}
          </OButton>
        </template>
      </OAlert>

      <div
        v-else-if="product.pending.value || !detail"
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
          height="16rem"
        />
        <OSkeleton
          shape="block"
          height="12rem"
        />
      </div>

      <div
        v-else
        class="flex flex-col gap-8"
      >
        <div class="grid gap-6 @3xl:grid-cols-[minmax(0,5fr)_minmax(0,6fr)]">
          <figure class="m-0">
            <div class="grid aspect-4/3 w-full place-items-center overflow-hidden rounded-screen-card bg-mint text-action">
              <img
                v-if="detail.imageUrl"
                :src="detail.imageUrl"
                alt=""
                class="size-full object-contain"
              >
              <OIcon
                v-else
                name="package"
                :size="88"
              />
            </div>
            <figcaption class="mt-2 text-xs text-muted">
              {{ $t('catalogPages.product.imageNote') }}
            </figcaption>
          </figure>

          <div class="flex min-w-0 flex-col gap-4">
            <div class="flex flex-wrap gap-1.5">
              <OBadge
                v-if="detail.reviewStatus === 'UNREVIEWED'"
                tone="warn"
                icon="question"
              >
                {{ $t('catalogPages.common.unreviewed') }}
              </OBadge>
            </div>
            <p
              v-if="detail.description"
              class="text-sm leading-relaxed text-pretty text-ink"
            >
              {{ detail.description }}
            </p>
            <ul
              v-if="detail.attributes.length > 0"
              class="flex flex-wrap gap-1.5"
            >
              <li
                v-for="attribute in detail.attributes"
                :key="attribute.key"
              >
                <OBadge>{{ attribute.name }}: {{ attribute.display }}</OBadge>
              </li>
            </ul>

            <OCard
              as="section"
              aria-labelledby="product-need-title"
            >
              <h2
                id="product-need-title"
                class="text-lg font-semibold text-ink"
              >
                {{ $t('catalogPages.product.need.title') }}
              </h2>
              <p
                v-if="detail.offers.count > 0"
                class="flex flex-wrap items-baseline gap-x-1.5 text-sm"
              >
                <template v-if="priceFrom">
                  <span class="text-muted">{{ $t('catalogPages.common.priceFrom') }}</span>
                  <OPrice
                    :value="priceFrom.money"
                    :basis="priceFrom.basis ?? 'total'"
                    size="md"
                  />
                  <span
                    v-if="priceFrom.basis === null"
                    class="text-xs text-muted"
                  >{{ $t('money.perUnit', { unit: priceFrom.unit }) }}</span>
                </template>
                <OPrice
                  v-else
                  :value="null"
                  size="sm"
                  :unknown-label="$t('catalogPages.common.priceUnknown')"
                />
              </p>
              <p class="text-sm text-muted">
                {{ detail.offers.count > 0 ? $t('catalogPages.product.need.help', { unit: unitText(detail.baseUnit) }) : $t('catalogPages.product.need.noOffers') }}
              </p>
              <p class="text-sm text-muted">
                {{ $t('catalogPages.product.need.notOrder') }}
              </p>
              <template
                v-if="canEdit"
                #footer
              >
                <OButton
                  icon-left="plus"
                  data-tour="add-to-need"
                  @click="openAdd"
                >
                  {{ $t('catalogPages.product.need.add') }}
                </OButton>
              </template>
            </OCard>
          </div>
        </div>

        <section
          aria-labelledby="product-offers-title"
          class="flex flex-col gap-4"
        >
          <div class="flex flex-wrap items-end justify-between gap-x-6 gap-y-3">
            <h2
              id="product-offers-title"
              class="text-lg font-semibold text-ink"
            >
              {{ $t('catalogPages.product.offers.title') }}
            </h2>
            <div class="flex flex-wrap items-end gap-x-6 gap-y-3">
              <OSwitch
                v-model="includeUnsuitable"
                :label="$t('catalogPages.product.offers.includeUnsuitable')"
                class="gap-3"
              />
              <OSelect
                :model-value="sort"
                :options="sortOptions"
                :label="$t('catalogPages.product.sort.label')"
                class="w-56 max-w-full"
                @update:model-value="sort = ($event as OfferSort) ?? 'unitPrice'"
              />
            </div>
          </div>

          <OAlert
            v-if="offersError"
            tone="error"
            :title="$t('catalogPages.product.error.title')"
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
          <OSkeleton
            v-else-if="offers.pending.value"
            shape="block"
            height="10rem"
          />
          <OCard
            v-else-if="offerItems.length === 0"
            padding="lg"
          >
            <OEmptyState
              kind="no-data"
              icon="package"
              :title="$t('catalogPages.product.offers.empty.title')"
              :description="$t('catalogPages.product.offers.empty.description')"
            />
          </OCard>
          <template v-else>
            <OAlert tone="info">
              {{ $t('catalogPages.product.offers.notice') }}
            </OAlert>
            <ul class="grid gap-4 md:grid-cols-2 xl:grid-cols-3">
              <li
                v-for="(offer, index) in offerItems"
                :key="offer.id"
                :data-tour="index === 0 ? 'product-offers' : undefined"
              >
                <OCatalogOffer
                  :offer="offer"
                  class="h-full"
                />
              </li>
            </ul>
          </template>
        </section>
      </div>
    </template>

    <ONeedQuantityDialog
      :target="need.target.value"
      :saving="need.saving.value"
      @submit="need.add($event)"
      @close="need.close()"
    />
  </div>
</template>
