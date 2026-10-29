<script setup lang="ts">
import type { IconName } from '~/utils/icons'

const categories: { id: string, label: string, icon: IconName, count: number }[] = [
  { id: 'all', label: 'Все', icon: 'grid', count: 24 },
  { id: 'dairy', label: 'Молочное', icon: 'milk', count: 6 },
  { id: 'coffee', label: 'Кофе', icon: 'coffee', count: 8 },
  { id: 'bakery', label: 'Выпечка', icon: 'package', count: 4 },
  { id: 'packaging', label: 'Упаковка', icon: 'package', count: 6 },
]

const category = ref('all')
const toggleCategory = (id: string, pressed: boolean) => {
  category.value = pressed ? id : 'all'
}

const activeFilters = ref([
  { id: 'dairy', label: 'Молочное' },
  { id: 'pack', label: 'Фасовка: 12 × 1 л' },
])
const removeFilter = (id: string) => {
  activeFilters.value = activeFilters.value.filter(filter => filter.id !== id)
}

const viewMode = ref('cards')
const viewOptions = [
  { value: 'cards', label: 'Карточки', icon: 'grid' },
  { value: 'list', label: 'Список', icon: 'list' },
] satisfies { value: string, label: string, icon: IconName }[]

const tab = ref('all')
const tabs = [
  { value: 'all', label: 'Все предложения', count: 7 },
  { value: 'mine', label: 'Мои поставщики', count: 3 },
  { value: 'private', label: 'Личные прайсы', count: 2 },
]
</script>

<template>
  <ShowcaseSection
    id="filters"
    title="Фильтры и сегменты"
    stories="C-02 · C-05"
    description="Чипы категорий, переключатель вида и вкладки источников предложений. Счётчики — демоданные."
  >
    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Категории
      </h3>
      <div
        class="flex flex-wrap gap-2"
        role="group"
        aria-label="Категории"
      >
        <OChip
          v-for="item in categories"
          :key="item.id"
          :icon="item.icon"
          :count="item.count"
          :pressed="category === item.id"
          @update:pressed="toggleCategory(item.id, $event)"
        >
          {{ item.label }}
        </OChip>
        <OChip disabled>
          Фильтр недоступен
        </OChip>
      </div>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Выбранные фильтры
      </h3>
      <div class="flex flex-wrap items-center gap-2">
        <OChip
          v-for="filter in activeFilters"
          :key="filter.id"
          removable
          :remove-label="`Убрать фильтр: ${filter.label}`"
          @remove="removeFilter(filter.id)"
        >
          {{ filter.label }}
        </OChip>
        <p
          v-if="activeFilters.length === 0"
          class="text-sm text-muted"
        >
          Фильтры не выбраны.
        </p>
        <OButton
          v-if="activeFilters.length === 0"
          size="sm"
          variant="ghost"
          icon-left="refresh"
          @click="activeFilters = [{ id: 'dairy', label: 'Молочное' }, { id: 'pack', label: 'Фасовка: 12 × 1 л' }]"
        >
          Вернуть демо-фильтры
        </OButton>
      </div>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Вид списка
      </h3>
      <div class="flex flex-wrap items-center gap-3">
        <OSegmented
          v-model="viewMode"
          :options="viewOptions"
          label="Вид списка"
        />
        <p class="text-sm text-muted">
          Выбрано: {{ viewMode === 'cards' ? 'карточки' : 'список' }}. Нажатие на активный сегмент ничего не меняет.
        </p>
      </div>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Источники предложений
      </h3>
      <OTabs
        v-model="tab"
        :items="tabs"
        label="Источники предложений"
      >
        <template #panel-all>
          Предложения всех поставщиков по выбранной потребности. Цена за упаковку и цена за литр подписаны отдельно.
        </template>
        <template #panel-mine>
          Только поставщики, с которыми кафе уже работает. Если цены нет, вариант показывается как «Цена неизвестна».
        </template>
        <template #panel-private>
          Личные прайсы кафе. Они видны только вашей организации.
        </template>
      </OTabs>
    </div>
  </ShowcaseSection>
</template>
