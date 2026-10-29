<script setup lang="ts">
import type { SearchItem } from '~/utils/forms'

/** Synthetic demo catalogue (design-ref/demo-data/products.json): not market data. */
const catalogue: SearchItem[] = [
  { value: 'milk', label: 'Молоко 3,2%', description: 'Пастеризованное · 1 л', icon: 'milk' },
  { value: 'coffee', label: 'Кофе в зёрнах', description: 'Espresso Blend · 1 кг', icon: 'coffee' },
  { value: 'syrup', label: 'Сироп ванильный', description: 'Ваниль · 1 л', icon: 'package' },
  { value: 'cups', label: 'Стаканы бумажные', description: 'Крафт · 350 мл', icon: 'package' },
  { value: 'pastry', label: 'Круассан сливочный', description: 'Без начинки · 70 г', icon: 'package' },
  { value: 'cream', label: 'Сливки 10%', description: 'Ультрапастеризованные · 1 л', icon: 'milk' },
  { value: 'water', label: 'Вода питьевая', description: 'Бутыль · 19 л', icon: 'package' },
  { value: 'lids', label: 'Крышки для стаканов', description: 'Белые · 90 мм', icon: 'package' },
  { value: 'cleaner', label: 'Средство для посуды', description: 'Канистра · 5 л', icon: 'package' },
  { value: 'sugar', label: 'Сахар белый', description: 'Мелкокристаллический · 1 кг', icon: 'package' },
  { value: 'container', label: 'Контейнер бумажный', description: 'С крышкой · 750 мл', icon: 'package' },
  { value: 'tea', label: 'Чай чёрный', description: 'Листовой · 250 г', icon: 'package' },
]

const SIMULATED_LATENCY_MS = 200

const items = ref<SearchItem[]>([])
const loading = ref(false)
const picked = ref<SearchItem | null>(null)
const customName = ref<string | null>(null)

// Stands in for a catalogue request: the field only emits `search` and renders what we return.
let timer: ReturnType<typeof setTimeout> | undefined
const onSearch = (query: string) => {
  clearTimeout(timer)
  if (!query) {
    items.value = []
    loading.value = false
    return
  }
  loading.value = true
  timer = setTimeout(() => {
    const needle = query.toLowerCase()
    items.value = catalogue.filter(item => `${item.label} ${item.description}`.toLowerCase().includes(needle))
    loading.value = false
  }, SIMULATED_LATENCY_MS)
}

const onSelect = (item: SearchItem) => {
  picked.value = item
  customName.value = null
}
const onAction = (query: string) => {
  customName.value = query
  picked.value = null
}

onBeforeUnmount(() => clearTimeout(timer))
</script>

<template>
  <ShowcaseSection
    id="search"
    title="Поиск по каталогу"
    stories="C-02 · C-03"
    description="Только внутренний каталог — без поиска в интернете. Запрос уходит с паузой 250 мс; ↓/↑ и Enter выбирают строку."
  >
    <div class="max-w-xl">
      <OSearchField
        label="Найти в каталоге"
        placeholder="Товар или поставщик (например, молоко)"
        hint="Демоданные: синтетический каталог, не рыночные предложения."
        action-label="Добавить свою позицию"
        :items="items"
        :loading="loading"
        @search="onSearch"
        @select="onSelect"
        @action="onAction"
      />
    </div>
    <p
      v-if="picked"
      class="text-sm text-ink"
      role="status"
    >
      Выбрана демопозиция: <strong>{{ picked.label }}</strong> · {{ picked.description }}. Наличие и условия нужно проверить.
    </p>
    <p
      v-else-if="customName !== null"
      class="text-sm text-ink"
      role="status"
    >
      Своя позиция «{{ customName }}» сохранена в демопотребности и отмечена как незакрытая — до подходящего предложения.
    </p>
  </ShowcaseSection>
</template>
