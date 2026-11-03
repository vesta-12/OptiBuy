<script setup lang="ts">
import { formatPack, pluralForm, type OfferSummary, type ProductView } from '~/utils/catalog-view'
import { isKnownAmount } from '~/utils/format'
import { cn, tv } from '~/utils/variants'

/**
 * Catalog product (C-02, C-03). Shows what is known and says so when it is not:
 * price per unit and price per pack are both labelled; no offer or an unknown price is an
 * explicit warning, never «0 ₸»; availability is its own fact (unknown ≠ in stock).
 * The packshot is a product picture, not an ad — there are no discounts, ratings or «лучшая цена».
 * `custom` is a user-created position without an offer: marked as not closed (C-03).
 * `grid` suits a catalog grid, `row` a dense list. `summary` is for the catalog list: it shows only
 * the number of offers, because prices and terms are compared on the product page (approved screens).
 */
const card = tv({
  slots: {
    root: 'h-full',
    body: 'flex min-w-0 flex-1 gap-4',
    media: 'grid shrink-0 place-items-center overflow-hidden rounded-field bg-mint text-action',
    content: 'flex min-w-0 flex-1 flex-col gap-2',
    aside: 'flex flex-col gap-3',
  },
  variants: {
    layout: {
      grid: {
        body: 'flex-col',
        media: 'aspect-4/3 w-full',
      },
      row: {
        body: 'flex-col sm:flex-row sm:items-center',
        media: 'size-20 sm:size-24',
        content: 'sm:flex-1',
        aside: 'sm:w-56 sm:shrink-0',
      },
    },
  },
  defaultVariants: { layout: 'grid' },
})

const props = withDefaults(defineProps<{
  product: ProductView
  offer?: OfferSummary | null
  layout?: 'grid' | 'row'
  /** Offers count only: no price and no availability on the card. */
  summary?: boolean
  /** Heading level inside lists/sections; the card title is a real heading for screen readers. */
  headingTag?: 'h2' | 'h3' | 'h4'
}>(), {
  offer: null,
  layout: 'grid',
  summary: false,
  headingTag: 'h3',
})

const emit = defineEmits<{ add: [] }>()

const slots = computed(() => card({ layout: props.layout }))
const headingId = useId()

const isCustom = computed(() => props.product.custom === true)
const offersCount = computed(() => props.offer?.offersCount ?? 0)
const hasOffers = computed(() => !isCustom.value && offersCount.value > 0)

const hasUnitPrice = computed(() => Boolean(props.offer?.unit) && isKnownAmount(props.offer?.unitPrice))
const hasPackPrice = computed(() => isKnownAmount(props.offer?.packPrice))
const hasPrice = computed(() => hasUnitPrice.value || hasPackPrice.value)

// Offers exist but nothing says whether the product is in stock: that is «unknown», not «in stock».
const availability = computed(() => props.offer?.availability ?? 'unknown')
</script>

<template>
  <OCard
    as="article"
    :class="slots.root()"
    :aria-labelledby="headingId"
  >
    <div :class="slots.body()">
      <div
        :class="cn(slots.media(), props.summary && props.layout === 'grid' && 'aspect-video')"
        aria-hidden="true"
      >
        <img
          v-if="props.product.imageUrl"
          :src="props.product.imageUrl"
          alt=""
          loading="lazy"
          class="size-full object-contain"
        >
        <OIcon
          v-else
          name="package"
          :size="props.layout === 'grid' ? 40 : 32"
        />
      </div>

      <div :class="slots.content()">
        <p
          v-if="props.product.brand || props.product.category"
          class="text-[11px] leading-tight font-medium tracking-wide text-muted uppercase"
        >
          <template v-if="props.product.category">
            {{ props.product.category }}
          </template>
          <template v-if="props.product.category && props.product.brand">
            ·
          </template>
          <template v-if="props.product.brand">
            {{ props.product.brand }}
          </template>
        </p>
        <component
          :is="props.headingTag"
          :id="headingId"
          class="text-base leading-snug font-semibold text-ink"
        >
          {{ props.product.name }}
        </component>
        <ul
          v-if="props.product.characteristics?.length"
          class="flex flex-wrap gap-1.5"
        >
          <li
            v-for="characteristic in props.product.characteristics"
            :key="characteristic"
          >
            <OBadge size="sm">
              {{ characteristic }}
            </OBadge>
          </li>
        </ul>
        <div
          v-if="isCustom"
          class="flex flex-col items-start gap-1.5"
        >
          <p class="text-sm text-muted">
            {{ $t('catalog.product.custom') }}
          </p>
          <OBadge
            tone="warn"
            icon="circlealert"
          >
            {{ $t('catalog.product.unclosed') }}
          </OBadge>
        </div>
      </div>

      <div
        v-if="!isCustom && props.summary"
        :class="slots.aside()"
      >
        <div>
          <p
            class="text-sm"
            :class="hasOffers ? 'font-medium text-ink' : 'text-muted'"
          >
            {{ hasOffers ? $t(`catalog.product.offers.${pluralForm(offersCount)}`, { count: offersCount }) : $t('catalog.product.noOffers') }}
          </p>
          <p class="text-xs text-muted">
            {{ hasOffers ? $t('catalog.product.termsInside') : $t('catalog.product.canSaveNeed') }}
          </p>
        </div>
      </div>

      <div
        v-else-if="!isCustom"
        :class="slots.aside()"
      >
        <div class="flex flex-col gap-1">
          <template v-if="hasPrice && props.offer">
            <OPrice
              v-if="hasUnitPrice && props.offer.unit"
              :value="props.offer.unitPrice"
              :basis="props.offer.unit"
              size="lg"
            />
            <div
              v-if="hasPackPrice"
              class="flex flex-col"
            >
              <OPrice
                :value="props.offer.packPrice"
                basis="pack"
                :size="hasUnitPrice ? 'sm' : 'lg'"
              />
              <span
                v-if="props.offer.pack"
                class="text-xs text-muted"
              >{{ $t('catalog.product.packLine', { pack: formatPack(props.offer.pack) }) }}</span>
            </div>
          </template>
          <OPrice
            v-else
            :value="null"
            size="sm"
          />
          <ODataStatus
            v-if="hasPrice && props.offer?.priceStatus"
            kind="price"
            :value="props.offer.priceStatus"
            :source="props.offer.priceSource"
            :updated-at="props.offer.priceUpdatedAt"
            size="sm"
          />
        </div>

        <p
          class="text-xs"
          :class="hasOffers ? 'font-medium text-ink' : 'text-muted'"
        >
          {{ hasOffers ? $t(`catalog.product.offers.${pluralForm(offersCount)}`, { count: offersCount }) : $t('catalog.product.noOffers') }}
        </p>

        <ODataStatus
          v-if="hasOffers"
          kind="availability"
          :value="availability"
          :source="props.offer?.availabilitySource"
          :updated-at="props.offer?.availabilityUpdatedAt"
          size="sm"
        />
      </div>
    </div>

    <template
      v-if="$slots.actions || !isCustom"
      #footer
    >
      <slot name="actions">
        <OButton
          size="sm"
          icon-left="plus"
          :aria-label="$t('catalog.product.addFor', { name: props.product.name })"
          @click="emit('add')"
        >
          {{ $t('catalog.product.add') }}
        </OButton>
      </slot>
    </template>
  </OCard>
</template>
