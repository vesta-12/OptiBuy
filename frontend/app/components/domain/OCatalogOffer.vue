<script setup lang="ts">
import type { Offer } from '~/utils/api-types-catalog'
import { formatDate } from '~/utils/format'
import { productDisplayName } from '~/utils/product-name'
import { moneyValue, packText, priceBasis, unitText, viewAvailability, viewMatch, viewPriceStatus } from '~/utils/catalog-api'

/**
 * One supplier offer (C-02, C-08, C-09). Price (as the supplier stated it, per pack or per unit),
 * the server's unit price, pack, price status, availability and delivery-zone coverage are shown as
 * separate facts — never one «all fine» badge. An unknown price is «Цена не указана», never 0.
 * `by="supplier"` titles the card with the supplier (product page); `by="title"` with the offer's own
 * title (supplier page). Personal price lists are labelled «личный прайс».
 * Two tabs keep the card light: «Главное» (default) is the product picture, price and availability;
 * «Подробно» holds every fact the card has — pack, price status and source, zone, match, attributes.
 * Without a picture (no product or no image) a neutral placeholder keeps the same area.
 */
const props = withDefaults(defineProps<{
  offer: Offer
  by?: 'supplier' | 'title'
  headingTag?: 'h3' | 'h4'
}>(), { by: 'supplier', headingTag: 'h3' })

const { t, te } = useI18n()
const headingId = useId()

const tabs = computed(() => [
  { value: 'main', label: t('catalogPages.offer.tabs.main') },
  { value: 'details', label: t('catalogPages.offer.tabs.details') },
])

// A picture that fails to load falls back to the placeholder instead of a broken icon.
const imageFailed = ref(false)
const imageSrc = computed(() => (imageFailed.value ? null : props.offer.imageUrl))
watch(() => props.offer.imageUrl, () => {
  imageFailed.value = false
})

// D-34: the brand of the matched product is part of the shown name.
const offerTitle = computed(() => productDisplayName(props.offer.title, props.offer.brand))
const price = computed(() => props.offer.price)
const priceAmount = computed(() => moneyValue(price.value.amount))
const basis = computed(() => priceBasis(price.value.per))
const unitPrice = computed(() => props.offer.unitPrice)
const unitBasis = computed(() => (unitPrice.value ? priceBasis(unitPrice.value.per) : null))
const match = computed(() => viewMatch(props.offer))

const sourceText = computed(() => {
  const source = props.offer.source
  if (source.label) {
    return source.label
  }
  const key = `catalogPages.source.${source.kind}`
  return te(key) ? t(key) : ''
})
</script>

<template>
  <OCard
    as="article"
    :aria-labelledby="headingId"
  >
    <OTabs
      :items="tabs"
      :label="$t('catalogPages.offer.tabsLabel')"
    >
      <template #panel-main>
        <div class="flex flex-col gap-3">
          <div class="grid aspect-4/3 w-full place-items-center overflow-hidden rounded-field bg-mint text-action">
            <img
              v-if="imageSrc"
              :src="imageSrc"
              :alt="props.offer.title"
              loading="lazy"
              class="size-full object-cover"
              @error="imageFailed = true"
            >
            <OIcon
              v-else
              name="package"
              :size="48"
              aria-hidden="true"
            />
          </div>
          <div class="flex items-start justify-between gap-3">
            <component
              :is="props.headingTag"
              :id="headingId"
              :title="props.by === 'supplier' ? props.offer.supplier.name : offerTitle"
              class="line-clamp-2 min-w-0 text-base leading-snug font-semibold text-ink md:text-lg"
            >
              <NuxtLink
                v-if="props.by === 'supplier'"
                :to="`/suppliers/${props.offer.supplier.id}`"
                class="text-ink no-underline hover:underline"
              >
                {{ props.offer.supplier.name }}
              </NuxtLink>
              <template v-else>
                {{ offerTitle }}
              </template>
            </component>
            <div class="flex shrink-0 flex-col items-end text-right whitespace-nowrap">
              <OPrice
                :value="priceAmount"
                :basis="basis ?? 'total'"
                size="card"
                stacked
                :unknown-label="$t('catalogPages.common.priceUnknown')"
              />
              <p
                v-if="priceAmount && basis === null && price.per !== 'PACK'"
                class="text-xs text-muted"
              >
                {{ $t('money.perUnit', { unit: unitText(price.per) }) }}
              </p>
            </div>
          </div>
          <div class="flex min-w-0 flex-col gap-1">
            <p class="flex min-w-0 items-center gap-1.5 text-xs text-muted">
              <OAvatar
                class="shrink-0"
                :name="props.offer.supplier.name"
                size="sm"
              />
              <span class="min-w-0 truncate">
                <template v-if="props.by === 'supplier'">
                  {{ offerTitle }}
                </template>
                <NuxtLink
                  v-else
                  :to="`/suppliers/${props.offer.supplier.id}`"
                  class="text-muted hover:underline"
                >
                  {{ props.offer.supplier.name }}
                </NuxtLink>
              </span>
            </p>
            <p
              v-if="props.by === 'supplier' && props.offer.supplierAddress"
              class="flex min-w-0 items-start gap-1.5 text-xs text-muted"
              data-test="supplier-address"
            >
              <OIcon
                name="pin"
                :size="14"
                class="mt-px shrink-0"
                aria-hidden="true"
              />
              <span class="min-w-0 break-words">{{ props.offer.supplierAddress.line }}</span>
            </p>
            <div
              v-if="props.offer.visibility === 'PRIVATE' || props.offer.supplier.isMySupplier"
              class="flex flex-wrap gap-1.5"
            >
              <OBadge
                v-if="props.offer.visibility === 'PRIVATE'"
                tone="info"
                icon="lock"
              >
                {{ $t('catalogPages.offer.private') }}
              </OBadge>
              <OBadge
                v-if="props.offer.supplier.isMySupplier"
                tone="info"
                icon="bookmark"
              >
                {{ $t('catalog.supplier.mine') }}
              </OBadge>
            </div>
          </div>
          <p
            v-if="unitPrice && price.per === 'PACK'"
            class="flex flex-wrap items-baseline gap-x-1.5 text-sm text-muted"
          >
            <span>{{ $t('catalogPages.offer.unitPrice') }}</span>
            <OPrice
              :value="moneyValue(unitPrice.amount)"
              :basis="unitBasis ?? 'total'"
              size="sm"
            />
            <span v-if="unitBasis === null">{{ $t('money.perUnit', { unit: unitText(unitPrice.per) }) }}</span>
          </p>
          <div>
            <ODataStatus
              kind="availability"
              :value="viewAvailability(props.offer)"
              size="sm"
            />
          </div>
        </div>
      </template>

      <template #panel-details>
        <div class="@container flex flex-col gap-4">
          <component
            :is="props.headingTag"
            :id="headingId"
            :title="props.by === 'supplier' ? props.offer.supplier.name : offerTitle"
            class="line-clamp-2 min-w-0 text-base leading-snug font-semibold text-ink"
          >
            <NuxtLink
              v-if="props.by === 'supplier'"
              :to="`/suppliers/${props.offer.supplier.id}`"
              class="text-ink no-underline hover:underline"
            >
              {{ props.offer.supplier.name }}
            </NuxtLink>
            <template v-else>
              {{ offerTitle }}
            </template>
          </component>
          <div class="flex min-w-0 flex-col gap-1">
            <p class="flex min-w-0 items-center gap-1.5 text-xs text-muted">
              <OAvatar
                class="shrink-0"
                :name="props.offer.supplier.name"
                size="sm"
              />
              <span class="min-w-0 truncate">
                <template v-if="props.by === 'supplier'">
                  {{ offerTitle }}
                </template>
                <NuxtLink
                  v-else
                  :to="`/suppliers/${props.offer.supplier.id}`"
                  class="text-muted hover:underline"
                >
                  {{ props.offer.supplier.name }}
                </NuxtLink>
              </span>
            </p>
            <div
              v-if="props.offer.visibility === 'PRIVATE' || props.offer.supplier.isMySupplier"
              class="flex flex-wrap gap-1.5"
            >
              <OBadge
                v-if="props.offer.visibility === 'PRIVATE'"
                tone="info"
                icon="lock"
              >
                {{ $t('catalogPages.offer.private') }}
              </OBadge>
              <OBadge
                v-if="props.offer.supplier.isMySupplier"
                tone="info"
                icon="bookmark"
              >
                {{ $t('catalog.supplier.mine') }}
              </OBadge>
            </div>
          </div>
          <div class="grid gap-5 @3xl:grid-cols-3">
            <div class="flex min-w-0 flex-col gap-2">
              <p class="text-xs font-semibold text-muted">
                {{ $t('catalogPages.offer.price') }}
              </p>
              <OPrice
                :value="priceAmount"
                :basis="basis ?? 'total'"
                size="lg"
                :unknown-label="$t('catalogPages.common.priceUnknown')"
              />
              <p
                v-if="priceAmount && basis === null && price.per !== 'PACK'"
                class="text-xs text-muted"
              >
                {{ $t('money.perUnit', { unit: unitText(price.per) }) }}
              </p>
              <p
                v-if="unitPrice && price.per === 'PACK'"
                class="flex flex-wrap items-baseline gap-x-1.5 text-sm text-muted"
              >
                <span>{{ $t('catalogPages.offer.unitPrice') }}</span>
                <OPrice
                  :value="moneyValue(unitPrice.amount)"
                  :basis="unitBasis ?? 'total'"
                  size="sm"
                />
                <span v-if="unitBasis === null">{{ $t('money.perUnit', { unit: unitText(unitPrice.per) }) }}</span>
              </p>
              <p class="text-xs text-muted">
                {{ $t('catalogPages.offer.pack', { pack: packText(props.offer.pack) }) }}
              </p>
              <p
                v-if="props.offer.priceValidUntil"
                class="text-xs text-muted"
              >
                {{ $t('catalogPages.offer.validUntil', { date: formatDate(`${props.offer.priceValidUntil}T12:00:00`) }) }}
              </p>
            </div>

            <dl class="flex min-w-0 flex-col gap-2 text-sm">
              <div class="flex flex-col gap-1">
                <dt class="text-xs font-semibold text-muted">
                  {{ $t('catalogPages.offer.priceStatus') }}
                </dt>
                <dd>
                  <ODataStatus
                    kind="price"
                    :value="viewPriceStatus(props.offer)"
                    :source="sourceText || undefined"
                    :updated-at="props.offer.priceUpdatedAt ?? undefined"
                    size="sm"
                  />
                </dd>
              </div>
              <div class="flex flex-col gap-1">
                <dt class="text-xs font-semibold text-muted">
                  {{ $t('catalogPages.offer.availability') }}
                </dt>
                <dd>
                  <ODataStatus
                    kind="availability"
                    :value="viewAvailability(props.offer)"
                    :updated-at="props.offer.availabilityUpdatedAt ?? undefined"
                    size="sm"
                  />
                </dd>
              </div>
              <div class="flex flex-col gap-1">
                <dt class="text-xs font-semibold text-muted">
                  {{ $t('catalogPages.offer.zone') }}
                </dt>
                <dd>
                  <OZoneCoverage
                    :value="props.offer.zoneCoverage"
                    size="sm"
                  />
                </dd>
              </div>
            </dl>

            <div class="flex min-w-0 flex-col gap-2 text-sm">
              <template v-if="match">
                <p class="text-xs font-semibold text-muted">
                  {{ $t('catalogPages.offer.match') }}
                </p>
                <ODataStatus
                  kind="match"
                  :value="match"
                  size="sm"
                />
                <ul
                  v-if="props.offer.match && props.offer.match.differences.length > 0"
                  class="flex flex-col gap-1 text-xs text-muted"
                >
                  <li
                    v-for="difference in props.offer.match.differences"
                    :key="difference.key"
                  >
                    {{ $t('catalogPages.offer.difference', {
                      name: difference.name,
                      expected: difference.expected ?? $t('catalogPages.common.notSpecified'),
                      actual: difference.actual ?? $t('catalogPages.common.notSpecified'),
                    }) }}
                  </li>
                </ul>
              </template>
              <ul
                v-if="props.offer.attributes.length > 0"
                class="flex flex-wrap gap-1.5"
              >
                <li
                  v-for="attribute in props.offer.attributes"
                  :key="attribute.key"
                >
                  <OBadge size="sm">
                    {{ attribute.name }}: {{ attribute.display }}
                  </OBadge>
                </li>
              </ul>
            </div>
          </div>
        </div>
      </template>
    </OTabs>
  </OCard>
</template>
