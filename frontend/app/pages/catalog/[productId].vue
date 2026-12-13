<script setup lang="ts">
import { priceBasis, toOfferSummary, toProductView, unitText, type OfferSort } from '~/utils/catalog-api'
import type { Offer } from '~/utils/api-types-catalog'
import type { SelectOption } from '~/utils/forms'
import { displayNameOf } from '~/utils/product-name'

/**
 * Product page (F-CAT-02, F-CAT-03, F-CRT-02; C-02, C-03, C-08) on the real API: product detail,
 * its sellers (sort, «показать неподходящие») and «В корзину» → a quantity stepper (D-33). Price is «от …» from known
 * prices only; price status, availability and zone coverage are separate facts on each offer.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
const route = useRoute()
const { can } = useSession()
const cart = useCart()
const marks = useSupplierMarks()

const productId = computed(() => String(route.params.productId))
const product = useCatalogProduct(() => productId.value)

const sort = ref<OfferSort>('unitPrice')
const includeUnsuitable = ref(false)
const onlyMine = ref(false)
const offers = useProductOffers(() => productId.value, () => ({
  sort: sort.value,
  includeUnsuitable: includeUnsuitable.value,
  onlyMySuppliers: onlyMine.value,
  size: 50,
}))
const similar = useSimilarProducts(() => productId.value)
const similarItems = computed(() => similar.data.value ?? [])
const noMineYet = computed(() => onlyMine.value && marks.hasNoMine.value)

const detail = computed(() => product.data.value)
const offerItems = computed(() => offers.data.value?.items ?? [])
const canEdit = computed(() => can('PURCHASES_EDIT'))
onMounted(() => {
  cart.load().catch(() => undefined)
})
const notFound = computed(() => product.error.value?.status === 404)

useTour('product', { ready: () => Boolean(detail.value) && !offers.pending.value && offerItems.value.length > 0 })

useHead({ title: () => (detail.value ? displayNameOf(detail.value) : t('catalogPages.product.meta.title')) })

const sortOptions = computed<SelectOption[]>(() => [
  { value: 'unitPrice', label: t('catalogPages.product.sort.unitPrice') },
  { value: 'supplierName', label: t('catalogPages.product.sort.supplierName') },
  { value: 'priceUpdatedAt', label: t('catalogPages.product.sort.priceUpdatedAt') },
])

const priceFrom = computed(() => {
  const from = detail.value?.offers.priceFrom
  return from ? { money: from.amount, basis: priceBasis(from.per), unit: unitText(from.per) } : null
})

const addOffer = (offer: Offer, quantity: number): Promise<void> => {
  // D-40: only the first addition of an offer is the funnel step; changing a quantity is not.
  if (quantity > 0 && cart.quantityOf(offer.id) === 0) {
    trackFunnel('ADD_TO_CART')
  }
  return cart.setQuantity(offer.id, quantity)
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
        :title="detail ? displayNameOf(detail) : $t('common.loading')"
        :eyebrow="detail?.categoryName"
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
            <div class="grid aspect-video w-full place-items-center overflow-hidden rounded-screen-card bg-mint text-action">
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
                {{ $t('catalogPages.product.choose.title') }}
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
                {{ detail.offers.count > 0 ? $t('catalogPages.product.choose.help') : $t('catalogPages.product.choose.noOffers') }}
              </p>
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
                v-if="marks.canRead.value"
                v-model="onlyMine"
                :label="$t('supplierMarks.onlyMine')"
                class="gap-3"
              />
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
              :title="noMineYet ? $t('supplierMarks.empty.title') : $t('catalogPages.product.offers.empty.title')"
              :description="noMineYet ? $t('supplierMarks.empty.description') : $t('catalogPages.product.offers.empty.description')"
            >
              <template
                v-if="noMineYet"
                #actions
              >
                <OButton
                  to="/suppliers"
                  icon-left="store"
                >
                  {{ $t('supplierMarks.empty.cta') }}
                </OButton>
              </template>
            </OEmptyState>
          </OCard>
          <template v-else>
            <OAlert tone="info">
              {{ $t('catalogPages.product.offers.notice') }}
            </OAlert>
            <ul class="flex flex-col gap-3">
              <li
                v-for="(offer, index) in offerItems"
                :key="offer.id"
                :data-tour="index === 0 ? 'product-offers' : undefined"
              >
                <OSellerRow
                  :offer="offer"
                  :quantity="cart.quantityOf(offer.id)"
                  :can-edit="canEdit"
                  :data-tour="index === 0 ? 'add-to-cart' : undefined"
                  @add="addOffer(offer, $event)"
                  @update:quantity="addOffer(offer, $event)"
                />
              </li>
            </ul>
          </template>
        </section>

        <section
          v-if="similarItems.length > 0"
          aria-labelledby="product-similar-title"
          class="flex flex-col gap-4"
          data-testid="similar-products"
        >
          <div>
            <h2
              id="product-similar-title"
              class="text-lg font-semibold text-ink"
            >
              {{ $t('catalogPages.product.similar.title') }}
            </h2>
            <p class="mt-1 text-sm text-muted">
              {{ $t('catalogPages.product.similar.lead') }}
            </p>
          </div>
          <!-- A phone scrolls the row sideways (snap), a wide screen shows a grid. -->
          <ul class="-mx-4 flex snap-x snap-mandatory gap-4 overflow-x-auto px-4 pb-2 @3xl:mx-0 @3xl:grid @3xl:snap-none @3xl:grid-cols-2 @3xl:overflow-visible @3xl:px-0 @6xl:grid-cols-4">
            <li
              v-for="item in similarItems"
              :key="item.id"
              class="w-64 shrink-0 snap-start @3xl:w-auto"
            >
              <OProductCard
                :product="toProductView(item)"
                :offer="toOfferSummary(item)"
                summary
                heading-tag="h3"
                :to="`/catalog/${item.id}`"
              >
                <template #actions>
                  <OButton
                    :to="`/catalog/${item.id}`"
                    size="sm"
                    icon-right="arrow"
                    :aria-label="$t('catalogPages.catalog.chooseFor', { name: item.displayName ?? item.name })"
                  >
                    {{ $t('catalogPages.catalog.choose') }}
                  </OButton>
                </template>
              </OProductCard>
            </li>
          </ul>
        </section>
      </div>
    </template>
  </div>
</template>
