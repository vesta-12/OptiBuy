<script setup lang="ts">
/**
 * P1: the assistant is not connected. This block only shows where it will live and what values
 * it would rely on — the T-06 synthetic calculation. No model call, no chat, nothing is sent.
 */
const facts = [
  { label: 'Вариант A: товары + доставка', value: '14 400 ₸ + 2 500 ₸ = 16 900 ₸' },
  { label: 'Вариант B: товары + доставка', value: '15 600 ₸ + бесплатная доставка (подтверждено) = 15 600 ₸' },
  { label: 'Разница по полному итогу', value: 'B дешевле A на 1 300 ₸' },
  { label: 'Перепокупка в обоих вариантах', value: '4 л (24 л вместо 20 л)' },
]
</script>

<template>
  <ShowcaseSection
    id="assistant"
    title="Помощник (P1)"
    stories="A-01…A-03 · P1"
    description="Только визуальный контекст. Помощник не подключён: здесь нет модели, чата и поля ввода, а все расчёты и подготовка запросов работают без него."
  >
    <div class="grid grid-cols-1 gap-6 md:grid-cols-2">
      <div class="flex min-w-0 flex-col gap-3">
        <h3 class="flex flex-wrap items-center gap-2 text-sm font-semibold text-ink">
          Панель помощника
          <OBadge tone="neutral">
            синтетический QA-пример
          </OBadge>
        </h3>
        <OAssistantPanel :facts="facts" />
      </div>
      <div class="flex min-w-0 flex-col gap-3">
        <h3 class="text-sm font-semibold text-ink">
          Что здесь важно
        </h3>
        <OAlert
          tone="info"
          title="Разделение ответственности"
        >
          База и поиск находят предложения, сопоставление проверяет соответствия, оптимизатор считает,
          помощник только объясняет, а выбирает и подтверждает пользователь.
        </OAlert>
        <p class="text-xs leading-relaxed text-muted">
          Значения слева — те же числа, что в сравнении T-06. Объяснение строилось бы только на них:
          без выдуманных скидок, отзывов, наличия и гарантий качества, без скрытых изменений
          количеств и цен и без отправки чего-либо поставщику.
        </p>
      </div>
    </div>
  </ShowcaseSection>
</template>
