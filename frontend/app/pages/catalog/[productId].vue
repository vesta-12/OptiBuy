<script setup lang="ts">
import { DEMO_CART_ID, useDemoCart } from '~/mocks/cart'
import { offersForProduct, productById, supplierById, unitPriceOf } from '~/mocks/catalog'
import { coverageBadge, deliveryForBranch, quantityStep, useDemoMySuppliers } from '~/mocks/discovery'
import { useDemoSession } from '~/mocks/session'
import { useDemoViewState } from '~/mocks/state'
import { formatPack } from '~/utils/catalog-view'
import { formatDate, formatQuantity, unitLabel } from '~/utils/format'

/**
 * Product (F-CAT-02, F-CAT-03, F-PRC-02; C-02, C-08, C-09). Answers two questions: how much is
 * needed and which concrete offers exist. A catalog product is NOT «in stock»: availability, price,
 * delivery and zone are separate facts of each offer. Prices here are not an order total — delivery
 * and minimum depend on the whole purchase. «Мой поставщик» is the cafe's choice, not a rating.
 * `?state=empty` previews a product without offers.
 */
definePageMeta({ layout: 'cafe' })

const { t } = useI18n()
const route = useRoute()
const { toast } = useToast()
const { can, currentBranch } = useDemoSession()
const { itemForProduct, setProductQuantity } = useDemoCart()
const { isMine } = useDemoMySuppliers()
const viewState = useDemoViewState()

const product = computed(() => productById(String(route.params.productId)))
const canEdit = computed(() => can('PURCHASES_EDIT'))
const cartPath = `/carts/${DEMO_CART_ID}`
const branchZone = computed(() => currentBranch.value?.zone ?? null)

useHead({ title: () => product.value?.name ?? t('catalogPages.product.notFound.title') })

/* ------------------------------------------------------------ the need */

const inDraft = computed(() => (product.value ? itemForProduct(product.value.id) : undefined))
const quantity = ref<number | null>(null)
const quantityError = ref('')

watch(product, (current) => {
  quantity.value = current ? (itemForProduct(current.id)?.quantity ?? current.defaultQuantity) : null
  quantityError.value = ''
}, { immediate: true })

watch(quantity, () => {
  quantityError.value = ''
})

const saveLabel = computed(() => {
  const current = product.value
  if (!current) {
    return ''
  }
  const amount = quantity.value !== null && quantity.value > 0 ? formatQuantity(quantity.value, current.unit) : ''
  return t(inDraft.value ? 'catalogPages.product.save' : 'catalogPages.product.add', { quantity: amount }).trim()
})

const saveNeed = () => {
  const current = product.value
  if (!current) {
    return
  }
  if (quantity.value === null || !(quantity.value > 0)) {
    quantityError.value = t('catalogPages.catalog.quantityInvalid')
    return
  }
  const existed = Boolean(inDraft.value)
  setProductQuantity(current.id, quantity.value)
  toast({
    title: existed ? t('catalogPages.catalog.toast.updated') : t('catalogPages.catalog.toast.added'),
    description: t('catalogPages.catalog.toast.line', { name: current.name, quantity: formatQuantity(quantity.value, current.unit) }),
    tone: 'success',
    action: { label: t('catalogPages.catalog.toast.open'), onClick: () => navigateTo(cartPath) },
  })
}

/* ------------------------------------------------------------ offers */

const offers = computed(() => {
  const current = product.value
  return current && viewState.value !== 'empty' ? offersForProduct(current.id) : []
})

const offerRows = computed(() => offers.value.flatMap((offer) => {
  const supplier = supplierById(offer.supplierId)
  if (!supplier) {
    return []
  }
  const delivery = deliveryForBranch(supplier.id, branchZone.value)
  return [{
    offer,
    supplier,
    tag: offer.private ? 'private' as const : isMine(supplier.id) ? 'mine' as const : 'catalog' as const,
    unitPrice: unitPriceOf(offer),
    coverage: coverageBadge(delivery.coverage, branchZone.value),
    leadTime: delivery.terms?.leadTimeDays ?? null,
    sourceLine: [
      t('status.source', { source: offer.source }),
      t('status.updatedAt', { date: formatDate(offer.updatedAt) }),
    ].join(', '),
  }]
}))

const showMobileSave = computed(() => canEdit.value && (viewState.value === 'ready' || viewState.value === 'empty'))

const tab = ref('offers')
const tabItems = computed(() => [
  { value: 'offers', label: t('catalogPages.product.tabs.offers'), count: offers.value.length },
  { value: 'specs', label: t('catalogPages.product.tabs.specs') },
])

const retry = () => navigateTo({ path: route.path, query: {} })
</script>

<template>
  <div>
    <!-- unknown product -->
    <template v-if="!product">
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
        :title="product.name"
        :eyebrow="$t('catalogPages.product.eyebrow', { brand: product.brand })"
        :description="product.subtitle"
        :back="{ to: '/catalog', label: $t('catalogPages.product.back') }"
      >
        <NuxtLink
          :to="{ path: '/catalog', query: { category: product.categoryId } }"
          class="inline-flex min-h-9 items-center gap-1.5 self-start rounded-control text-sm font-medium text-action hover:underline"
        >
          <OIcon
            name="grid"
            :size="16"
          />
          {{ $t('catalogPages.product.moreInCategory', { category: product.category }) }}
        </NuxtLink>
      </OPageHeader>

      <!-- error -->
      <OAlert
        v-if="viewState === 'error'"
        tone="error"
        :title="$t('catalogPages.product.error.title')"
      >
        {{ $t('catalogPages.product.error.description') }}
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
        <div class="grid gap-6 @3xl:grid-cols-[minmax(0,5fr)_minmax(0,6fr)]">
          <OSkeleton
            shape="block"
            height="18rem"
          />
          <OSkeleton
            shape="block"
            height="18rem"
          />
        </div>
        <OSkeleton
          shape="block"
          height="14rem"
        />
      </div>

      <div
        v-else
        class="flex flex-col gap-8"
      >
        <div class="grid gap-6 @3xl:grid-cols-[minmax(0,5fr)_minmax(0,6fr)]">
          <!-- product picture: a placeholder, never an ad creative -->
          <figure class="m-0">
            <div class="relative grid aspect-4/3 w-full place-items-center overflow-hidden rounded-screen-card bg-mint text-action">
              <OIcon
                name="package"
                :size="88"
              />
              <OBadge
                class="absolute top-4 left-4 bg-surface!"
                icon="info"
              >
                {{ $t('catalogPages.common.demo') }}
              </OBadge>
            </div>
            <figcaption class="mt-2 text-xs text-muted">
              {{ $t('catalogPages.product.imageNote') }}
            </figcaption>
          </figure>

          <div class="flex min-w-0 flex-col gap-4">
            <div class="flex flex-col gap-3">
              <p class="text-sm leading-relaxed text-pretty text-ink">
                {{ product.description }}
              </p>
              <ul
                v-if="product.characteristics?.length"
                class="flex flex-wrap gap-1.5"
              >
                <li
                  v-for="characteristic in product.characteristics"
                  :key="characteristic"
                >
                  <OBadge>{{ characteristic }}</OBadge>
                </li>
              </ul>
            </div>

            <!-- how much is needed -->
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
              <template v-if="canEdit">
                <p class="text-sm text-muted">
                  {{ $t('catalogPages.product.need.help', { unit: unitLabel(product.unit) }) }}
                </p>
                <form
                  class="flex flex-col items-start gap-4"
                  @submit.prevent="saveNeed"
                >
                  <OQuantityInput
                    v-model="quantity"
                    :unit="product.unit"
                    :step="quantityStep(product)"
                    :label="$t('catalogPages.catalog.quantityFor', { name: product.name })"
                    :error="quantityError || undefined"
                    class="w-full max-w-xs [&_label]:sr-only"
                  />
                  <p class="flex items-start gap-2 text-sm text-ink">
                    <OIcon
                      name="lock"
                      :size="16"
                      class="mt-0.5 shrink-0 text-action"
                    />
                    {{ $t('catalogPages.product.need.rules') }}
                  </p>
                  <p
                    v-if="offers.length === 0"
                    class="flex items-start gap-2 text-sm text-warn"
                  >
                    <OIcon
                      name="circlealert"
                      :size="16"
                      class="mt-0.5 shrink-0"
                    />
                    {{ $t('catalogPages.product.need.noOffers') }}
                  </p>
                  <div class="hidden @3xl:block">
                    <OButton
                      type="submit"
                      size="lg"
                      icon-right="arrow"
                    >
                      {{ saveLabel }}
                    </OButton>
                  </div>
                </form>
              </template>
              <p
                v-else
                class="text-sm text-muted"
              >
                {{ $t('catalogPages.product.need.readOnly') }}
              </p>
              <p
                class="text-sm text-muted"
                aria-live="polite"
              >
                {{ inDraft
                  ? $t('catalogPages.product.need.inDraft', { quantity: formatQuantity(inDraft.quantity, inDraft.unit) })
                  : (canEdit ? $t('catalogPages.product.need.willAdd') : $t('catalogPages.product.need.notInDraft')) }}
                {{ $t('catalogPages.product.need.notOrder') }}
              </p>
              <template
                v-if="inDraft && can('PURCHASES_READ')"
                #footer
              >
                <OButton
                  :to="cartPath"
                  variant="ghost"
                  size="sm"
                  icon-right="arrow"
                >
                  {{ $t('catalogPages.catalog.toast.open') }}
                </OButton>
              </template>
            </OCard>
          </div>
        </div>

        <OTabs
          v-model="tab"
          :items="tabItems"
          :label="$t('catalogPages.product.tabs.label')"
        >
          <template #panel-offers>
            <!-- no offers: the need can still be saved (C-03) -->
            <OCard
              v-if="offerRows.length === 0"
              padding="lg"
            >
              <OEmptyState
                kind="no-data"
                icon="package"
                :title="$t('catalogPages.product.offers.empty.title')"
                :description="$t('catalogPages.product.offers.empty.description')"
              >
                <template
                  v-if="canEdit"
                  #actions
                >
                  <OButton
                    icon-right="arrow"
                    @click="saveNeed"
                  >
                    {{ $t('catalogPages.product.offers.empty.cta') }}
                  </OButton>
                </template>
              </OEmptyState>
            </OCard>

            <div
              v-else
              class="flex flex-col gap-4"
            >
              <OAlert tone="info">
                {{ $t('catalogPages.product.offers.notice') }}
              </OAlert>
              <ul class="flex flex-col gap-4">
                <li
                  v-for="row in offerRows"
                  :key="row.offer.id"
                >
                  <OCard
                    as="article"
                    :aria-labelledby="`offer-${row.offer.id}`"
                  >
                    <template #header>
                      <div class="flex min-w-0 items-start gap-3">
                        <OAvatar
                          :name="row.supplier.letter"
                          size="md"
                        />
                        <div class="min-w-0">
                          <h3
                            :id="`offer-${row.offer.id}`"
                            class="text-base leading-snug font-semibold text-ink"
                          >
                            <NuxtLink
                              :to="`/suppliers/${row.supplier.id}`"
                              class="text-ink no-underline hover:underline"
                            >
                              {{ row.supplier.name }}
                            </NuxtLink>
                          </h3>
                          <p class="mt-0.5 text-xs text-muted">
                            {{ row.supplier.description }}
                          </p>
                        </div>
                      </div>
                      <OBadge
                        v-if="row.tag === 'private'"
                        tone="info"
                        icon="lock"
                      >
                        {{ $t('catalogPages.product.offers.tag.private') }}
                      </OBadge>
                      <OBadge
                        v-else-if="row.tag === 'mine'"
                        tone="info"
                        icon="bookmark"
                      >
                        {{ $t('catalog.supplier.mine') }}
                      </OBadge>
                      <OBadge v-else>
                        {{ $t('catalogPages.product.offers.tag.catalog') }}
                      </OBadge>
                    </template>

                    <div class="grid gap-5 @3xl:grid-cols-3">
                      <div class="flex min-w-0 flex-col gap-2">
                        <p class="text-xs font-semibold text-muted">
                          {{ $t('catalogPages.product.offers.price') }}
                        </p>
                        <OPrice
                          :value="row.offer.packPrice"
                          basis="pack"
                          size="lg"
                        />
                        <OPrice
                          :value="row.unitPrice"
                          :basis="product.unit"
                          size="sm"
                        />
                        <ODataStatus
                          kind="price"
                          :value="row.offer.priceStatus"
                        />
                        <ODataStatus
                          kind="availability"
                          :value="row.offer.availability"
                        />
                        <OPrivacyNote
                          v-if="row.offer.private"
                          variant="private-price"
                        />
                      </div>

                      <div class="flex min-w-0 flex-col gap-2">
                        <p class="text-xs font-semibold text-muted">
                          {{ $t('catalogPages.product.offers.pack', { pack: formatPack(row.offer.pack) }) }}
                        </p>
                        <OPackInfo
                          :need="{ value: quantity, unit: product.unit }"
                          :pack="row.offer.pack"
                          :overbuy-allowed="inDraft?.allowOverbuy ?? false"
                        />
                      </div>

                      <div class="flex min-w-0 flex-col gap-2.5">
                        <p class="text-xs font-semibold text-muted">
                          {{ $t('catalogPages.product.offers.terms') }}
                        </p>
                        <div class="flex flex-wrap items-center gap-x-2 gap-y-1 text-sm">
                          <OIcon
                            name="truck"
                            :size="16"
                            class="text-muted"
                          />
                          <ODataStatus
                            kind="delivery"
                            :value="row.supplier.deliveryStatus"
                            size="sm"
                          />
                          <OPrice
                            v-if="row.supplier.deliveryStatus === 'known'"
                            :value="row.supplier.deliveryCost"
                            size="sm"
                          />
                        </div>
                        <div class="flex flex-wrap items-center gap-x-2 gap-y-1 text-sm">
                          <OIcon
                            name="basket"
                            :size="16"
                            class="text-muted"
                          />
                          <span class="text-muted">{{ $t('catalog.supplier.minOrder') }}:</span>
                          <OPrice
                            :value="row.supplier.minOrder"
                            size="sm"
                            :unknown-label="$t('catalog.supplier.minOrderUnknown')"
                          />
                        </div>
                        <p class="flex items-start gap-2 text-sm text-ink">
                          <OIcon
                            name="calendar"
                            :size="16"
                            class="mt-0.5 shrink-0 text-muted"
                          />
                          {{ row.leadTime === null
                            ? $t('catalogPages.product.offers.leadUnknown')
                            : $t('catalogPages.product.offers.lead', { days: row.leadTime }) }}
                        </p>
                        <div class="flex flex-wrap items-center gap-x-2 gap-y-1 text-sm">
                          <OIcon
                            name="pin"
                            :size="16"
                            class="text-muted"
                          />
                          <OBadge
                            size="sm"
                            :tone="row.coverage.tone"
                            :icon="row.coverage.icon"
                          >
                            {{ $t(`catalogPages.coverage.${row.coverage.key}`) }}
                          </OBadge>
                        </div>
                      </div>
                    </div>

                    <template #footer>
                      <p class="min-w-0 flex-1 basis-60 text-xs text-muted">
                        {{ row.sourceLine }}
                      </p>
                      <OButton
                        :to="`/suppliers/${row.supplier.id}`"
                        variant="ghost"
                        size="sm"
                        icon-right="arrow"
                        :aria-label="$t('catalog.supplier.detailsFor', { name: row.supplier.name })"
                      >
                        {{ $t('catalog.supplier.details') }}
                      </OButton>
                    </template>
                  </OCard>
                </li>
              </ul>
            </div>
          </template>

          <template #panel-specs>
            <OCard
              as="section"
              aria-labelledby="product-specs-title"
            >
              <h2
                id="product-specs-title"
                class="text-lg font-semibold text-ink"
              >
                {{ $t('catalogPages.product.specs.title') }}
              </h2>
              <ODescriptionList
                :items="product.specs.map(([term, value]) => ({ term, value }))"
                :unknown-text="$t('catalogPages.common.notSpecified')"
              />
              <p class="text-xs leading-relaxed text-muted">
                {{ $t('catalogPages.product.specs.note') }}
              </p>
            </OCard>
          </template>
        </OTabs>
      </div>

      <OMobileAction v-if="showMobileSave">
        <OButton
          block
          icon-right="arrow"
          @click="saveNeed"
        >
          {{ saveLabel }}
        </OButton>
      </OMobileAction>
    </template>
  </div>
</template>
