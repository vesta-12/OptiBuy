<script setup lang="ts">
/**
 * Contract §7.3: price, availability, delivery, match and document are INDEPENDENT facts.
 * All data below is synthetic demo copy, not market information.
 */
const offerStatuses = [
  {
    dimension: 'Цена',
    tone: 'success',
    icon: 'checkcircle',
    title: 'Цена подтверждена поставщиком · 12 окт',
    text: 'Источник: демопрайс. Подтверждённая цена не означает наличие.',
  },
  {
    dimension: 'Наличие',
    tone: 'warn',
    icon: 'question',
    title: 'Наличие неизвестно',
    text: 'Остатки не подтверждены. Это не «в наличии» и не «нет в наличии».',
  },
  {
    dimension: 'Доставка',
    tone: 'warn',
    icon: 'truck',
    title: 'Доставка требует уточнения',
    text: 'Неизвестная сумма не считается бесплатной. Полный итог пока не подтверждён.',
  },
  {
    dimension: 'Соответствие',
    tone: 'info',
    icon: 'compare',
    title: 'Аналог: другой бренд — нужно согласие',
    text: 'Характеристики совпадают, но замену принимает кафе, а не система.',
  },
  {
    dimension: 'Документ',
    tone: 'neutral',
    icon: 'file',
    title: 'Документ предоставлен — подлинность не проверена',
    text: '«Предоставлено» не означает «проверено». Проверка по источнику не выполнялась.',
  },
] as const

const vocabulary = [
  {
    dimension: 'Цена',
    badges: [
      { tone: 'success', icon: 'checkcircle', text: 'Подтверждена поставщиком' },
      { tone: 'warn', icon: 'clock', text: 'Нужно обновить' },
      { tone: 'neutral', icon: 'question', text: 'Цена неизвестна' },
    ],
  },
  {
    dimension: 'Наличие',
    badges: [
      { tone: 'success', icon: 'checkcircle', text: 'Подтверждено' },
      { tone: 'warn', icon: 'question', text: 'Неизвестно' },
      { tone: 'error', icon: 'circlealert', text: 'Отсутствует' },
    ],
  },
  {
    dimension: 'Доставка',
    badges: [
      { tone: 'info', icon: 'truck', text: 'Известная сумма' },
      { tone: 'info', icon: 'truck', text: 'Применяется правило поставщика' },
      { tone: 'warn', icon: 'question', text: 'Требует уточнения' },
    ],
  },
  {
    dimension: 'Соответствие',
    badges: [
      { tone: 'success', icon: 'check', text: 'Точное' },
      { tone: 'info', icon: 'compare', text: 'Разрешённый аналог' },
      { tone: 'warn', icon: 'question', text: 'Нужно подтверждение' },
      { tone: 'error', icon: 'x', text: 'Не подходит' },
    ],
  },
  {
    dimension: 'Документ',
    badges: [
      { tone: 'neutral', icon: 'file', text: 'Предоставлен' },
      { tone: 'success', icon: 'shield', text: 'Проверен по источнику — только после проверки' },
    ],
  },
] as const
</script>

<template>
  <ShowcaseSection
    id="statuses"
    title="Статусы предложения"
    stories="C-09 · §7.3"
    description="Цена, наличие, доставка, соответствие и документ — пять независимых сведений. Единого зелёного индикатора на всё нет."
  >
    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Одно предложение — пять разных статусов
      </h3>
      <ul class="grid gap-3 md:grid-cols-2">
        <li
          v-for="status in offerStatuses"
          :key="status.dimension"
          class="flex flex-col gap-1"
        >
          <span class="text-xs font-semibold tracking-wide text-muted uppercase">{{ status.dimension }}</span>
          <OStatusTile
            :tone="status.tone"
            :icon="status.icon"
            :title="status.title"
          >
            {{ status.text }}
          </OStatusTile>
        </li>
      </ul>
      <OAlert
        tone="warn"
        title="Итог по предложению не подтверждён"
      >
        Цена подтверждена, но наличие и доставка неизвестны. Один зелёный значок «всё хорошо» здесь был бы неверен:
        подтверждённая цена не означает подтверждённое наличие.
      </OAlert>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Словарь состояний
      </h3>
      <dl class="grid gap-3">
        <div
          v-for="group in vocabulary"
          :key="group.dimension"
          class="flex flex-col gap-1.5 sm:flex-row sm:items-start sm:gap-4"
        >
          <dt class="w-32 shrink-0 pt-1 text-xs font-semibold tracking-wide text-muted uppercase">
            {{ group.dimension }}
          </dt>
          <dd class="flex flex-wrap gap-2">
            <OBadge
              v-for="badge in group.badges"
              :key="badge.text"
              :tone="badge.tone"
              :icon="badge.icon"
            >
              {{ badge.text }}
            </OBadge>
          </dd>
        </div>
      </dl>
      <p class="text-xs text-muted">
        Каждый статус назван словами; цвет и значок его дополняют. Дата и источник показываются отдельно.
        Правило «устарело через N дней» ещё не утверждено.
      </p>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Размеры бейджа
      </h3>
      <div class="flex flex-wrap items-center gap-2">
        <OBadge
          size="sm"
          tone="info"
          icon="store"
        >
          Мой поставщик
        </OBadge>
        <OBadge
          size="md"
          tone="info"
          icon="store"
        >
          Мой поставщик
        </OBadge>
        <OBadge size="sm">
          без значка
        </OBadge>
        <OBadge>без значка</OBadge>
      </div>
      <p class="text-xs text-muted">
        «Мой поставщик» означает только договорённость кафе и не является оценкой. Звёзд и рейтингов в продукте нет.
      </p>
    </div>
  </ShowcaseSection>
</template>
