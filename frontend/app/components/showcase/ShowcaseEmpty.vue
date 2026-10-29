<script setup lang="ts">
/** Contract §9: not found, no data, failure and offline each get their own explicit, non-success state. */
const states = [
  {
    kind: 'nothing-found',
    title: 'Товар не найден',
    description: 'Сохраните позицию. Незакрытый товар не исчезнет из потребности.',
    action: { label: 'Добавить свою позицию', icon: 'plus' },
  },
  {
    kind: 'no-data',
    title: 'В закупке пока нет позиций',
    description: 'Добавьте товары из каталога или повторите прошлую закупку.',
    action: { label: 'Открыть каталог', icon: 'search' },
  },
  {
    kind: 'error',
    title: 'Не удалось получить предложения',
    description: 'Черновик не очищен. Проверьте соединение и повторите расчёт.',
    action: { label: 'Повторить расчёт', icon: 'refresh' },
  },
  {
    kind: 'offline',
    title: 'Нет соединения',
    description: 'Актуальный расчёт недоступен. Несохранённые изменения могут быть потеряны.',
    action: { label: 'Повторить проверку', icon: 'refresh' },
  },
] as const

const defaultKinds = ['nothing-found', 'no-data', 'error', 'offline'] as const
</script>

<template>
  <ShowcaseSection
    id="empty"
    title="Пустые состояния"
    stories="§9 · C-03"
    description="Четыре вида: ничего не найдено, нет данных, ошибка и нет сети. Потеря связи никогда не выглядит как успех."
  >
    <div class="grid gap-3 md:grid-cols-2">
      <OCard
        v-for="state in states"
        :key="state.kind"
        variant="outline"
      >
        <OEmptyState
          :kind="state.kind"
          :title="state.title"
          :description="state.description"
        >
          <template #actions>
            <OButton
              variant="secondary"
              :icon-left="state.action.icon"
            >
              {{ state.action.label }}
            </OButton>
          </template>
        </OEmptyState>
      </OCard>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Нет допустимого варианта
      </h3>
      <OCard variant="mint">
        <OEmptyState
          kind="nothing-found"
          icon="package"
          title="Нет допустимого варианта"
          description="Нужно ровно 20 л, а доступно только по 12 или 6 л в коробке. Перепокупка запрещена."
        >
          <template #actions>
            <OButton
              variant="secondary"
              icon-left="sliders"
            >
              Проверить ограничения
            </OButton>
          </template>
        </OEmptyState>
      </OCard>
      <p class="text-xs text-muted">
        Система объясняет мешающие условия и предлагает пересмотреть их пользователю, но не меняет сама.
      </p>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Тексты по умолчанию
      </h3>
      <div class="grid gap-3 md:grid-cols-2 lg:grid-cols-4">
        <OCard
          v-for="kind in defaultKinds"
          :key="kind"
          variant="outline"
          padding="sm"
        >
          <OEmptyState :kind="kind" />
        </OCard>
      </div>
    </div>
  </ShowcaseSection>
</template>
