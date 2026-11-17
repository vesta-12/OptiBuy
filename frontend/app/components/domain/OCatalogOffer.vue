<script setup lang="ts">
import type { Offer } from '~/utils/api-types-catalog'
import { formatDate } from '~/utils/format'
import { moneyValue, packText, priceBasis, unitText, viewAvailability, viewMatch, viewPriceStatus } from '~/utils/catalog-api'

/**
 * One supplier offer (C-02, C-08, C-09). Price (as the supplier stated it, per pack or per unit),
 * the server's unit price, pack, price status, availability and delivery-zone coverage are shown as
 * separate facts — never one «all fine» badge. An unknown price is «Цена не указана», never 0.
 * `by="supplier"` titles the card with the supplier (product page); `by="title"` with the offer's own
 * title (supplier page). Personal price lists are labelled «личный прайс».
 */
const props = withDefaults(defineProps<{
  offer: Offer
  by?: 'supplier' | 'title'
  headingTag?: 'h3' | 'h4'
}>(), { by: 'supplier', headingTag: 'h3' })

const { t, te } = useI18n()
const headingId = useId()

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
    <template #header>
      <div class="flex min-w-0 items-start gap-3">
        <OAvatar
          :name="props.offer.supplier.name"
          size="md"
        />
        <div class="min-w-0">
          <component
            :is="props.headingTag"
            :id="headingId"
            class="text-base leading-snug font-semibold text-ink"
          >
            <NuxtLink
              v-if="props.by === 'supplier'"
              :to="`/suppliers/${props.offer.supplier.id}`"
              class="text-ink no-underline hover:underline"
            >
              {{ props.offer.supplier.name }}
            </NuxtLink>
            <template v-else>
              {{ props.offer.title }}
            </template>
          </component>
          <p class="mt-0.5 text-xs text-muted">
            <template v-if="props.by === 'supplier'">
              {{ props.offer.title }}
            </template>
            <NuxtLink
              v-else
              :to="`/suppliers/${props.offer.supplier.id}`"
              class="text-muted hover:underline"
            >
              {{ props.offer.supplier.name }}
            </NuxtLink>
            <template v-if="props.offer.brand">
              · {{ props.offer.brand }}
            </template>
          </p>
        </div>
      </div>
      <div class="flex flex-wrap items-center justify-end gap-1.5">
        <OBadge
          v-if="props.offer.isDemo"
          icon="info"
        >
          {{ $t('catalogPages.common.demo') }}
        </OBadge>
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
    </template>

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
  </OCard>
</template>
