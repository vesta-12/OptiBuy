<script setup lang="ts">
import type { OfferSummary, ProductView } from '~/utils/catalog-view'

/**
 * Product cards (C-02, C-03). All names, brands, prices and dates are synthetic demo data.
 * No discounts, ratings or «лучшая цена» exist in the product, so none are shown here.
 */
type Entry = { product: ProductView, offer: OfferSummary | null }

const milk: Entry = {
  product: {
    id: 'milk',
    name: 'Молоко 3,2% (демо)',
    brand: 'Бренд «Пример»',
    category: 'Молочные',
    characteristics: ['3,2%', 'Пастеризованное', '1 л'],
  },
  offer: {
    offersCount: 3,
    pack: { count: 12, size: 1, unit: 'l' },
    packPrice: { amount: '7200', currency: 'KZT' },
    unitPrice: { amount: '600', currency: 'KZT' },
    unit: 'l',
    priceStatus: 'confirmed_by_supplier',
    priceSource: 'демопрайс',
    priceUpdatedAt: '2026-10-28',
    availability: 'unknown',
  },
}

const coffee: Entry = {
  product: {
    id: 'coffee',
    name: 'Кофе в зёрнах Espresso Blend (демо)',
    brand: 'Roast Lab',
    category: 'Кофе',
    characteristics: ['Зерновой', 'Espresso Blend'],
  },
  offer: {
    offersCount: 1,
    pack: { count: 1, size: 1, unit: 'kg' },
    packPrice: { amount: '8900', currency: 'KZT' },
    priceStatus: 'from_source',
    priceSource: 'открытый прайс',
    priceUpdatedAt: '2026-10-20',
    availability: 'confirmed',
    availabilitySource: 'ответ поставщика',
    availabilityUpdatedAt: '2026-10-28',
  },
}

const syrup: Entry = {
  product: {
    id: 'syrup',
    name: 'Сироп ванильный (демо)',
    brand: 'Flavor',
    category: 'Сиропы',
    characteristics: ['Ваниль', '1 л'],
  },
  offer: {
    offersCount: 2,
    pack: { count: 6, size: 1, unit: 'l' },
    packPrice: null,
    unitPrice: null,
    unit: 'l',
    priceStatus: 'unknown',
    availability: 'absent',
  },
}

const cups: Entry = {
  product: {
    id: 'cups',
    name: 'Стаканы бумажные 250 мл (демо)',
    category: 'Упаковка',
    characteristics: ['250 мл', 'Двухслойные'],
  },
  offer: null,
}

const custom: Entry = {
  product: {
    id: 'custom-v60',
    name: 'Фильтры для воронки V60, размер 02',
    category: 'Своя позиция',
    characteristics: ['Размер 02', '100 шт'],
    custom: true,
  },
  offer: null,
}

const added = ref<string | null>(null)
</script>

<template>
  <ShowcaseSection
    id="product"
    title="Карточка товара"
    stories="C-02 · C-03"
    description="Цена за единицу и за упаковку подписаны отдельно; неизвестная цена, отсутствие предложений и наличие — явные состояния. Демоданные."
  >
    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Сетка: известная цена, неизвестная цена, нет предложений
      </h3>
      <ul class="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
        <li
          v-for="entry in [milk, syrup, cups]"
          :key="entry.product.id"
        >
          <OProductCard
            :product="entry.product"
            :offer="entry.offer"
            heading-tag="h4"
            @add="added = entry.product.name"
          />
        </li>
      </ul>
      <p
        class="min-h-5 text-xs text-muted"
        aria-live="polite"
      >
        <template v-if="added">
          Демо: «{{ added }}» добавлено в закупку.
        </template>
      </p>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Строка списка: известна только цена упаковки
      </h3>
      <ul class="flex flex-col gap-3">
        <li
          v-for="entry in [coffee, milk]"
          :key="entry.product.id"
        >
          <OProductCard
            :product="entry.product"
            :offer="entry.offer"
            layout="row"
            heading-tag="h4"
            @add="added = entry.product.name"
          />
        </li>
      </ul>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Своя позиция (C-03)
      </h3>
      <div class="grid gap-4 sm:grid-cols-2">
        <OProductCard
          :product="custom.product"
          heading-tag="h4"
        />
        <OProductCard
          :product="custom.product"
          layout="row"
          heading-tag="h4"
        >
          <template #actions>
            <OButton
              variant="secondary"
              size="sm"
              icon-left="search"
            >
              Уточнить поиск
            </OButton>
          </template>
        </OProductCard>
      </div>
      <p class="text-xs text-muted">
        Позиция остаётся в потребности как незакрытая: система не убирает её молча и не выдаёт неполную закупку за полную.
      </p>
    </div>
  </ShowcaseSection>
</template>
