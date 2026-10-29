<script setup lang="ts">
const variants = [
  { value: 'plain', text: 'Основная поверхность для списков и форм.' },
  { value: 'mint', text: 'Тональная подсказка и сводка.' },
  { value: 'pear', text: 'Один акцент на экране. Текст только тёмный.' },
  { value: 'outline', text: 'Нейтральная рамка без заливки.' },
] as const

const radii = [
  { value: 'component', text: '26 / 10 — образцы и карточки внутри экрана' },
  { value: 'screen-card', text: '28 / 12 — крупные карточки первых экранов' },
  { value: 'panel', text: '30 — панели и листы' },
] as const

const paddings = ['none', 'sm', 'md', 'lg'] as const
</script>

<template>
  <ShowcaseSection
    id="surfaces"
    title="Карточки и поверхности"
    stories="UI guide §4"
    description="Два именованных радиуса внутри C и панель. Не подменять их случайными скруглениями на отдельных экранах."
  >
    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Варианты
      </h3>
      <div class="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <OCard
          v-for="variant in variants"
          :key="variant.value"
          :variant="variant.value"
        >
          <p class="font-display text-sm font-semibold">
            {{ variant.value }}
          </p>
          <p class="text-sm">
            {{ variant.text }}
          </p>
        </OCard>
      </div>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Радиусы
      </h3>
      <div class="grid gap-3 md:grid-cols-3">
        <OCard
          v-for="radius in radii"
          :key="radius.value"
          :radius="radius.value"
          variant="mint"
        >
          <p class="font-display text-sm font-semibold">
            {{ radius.value }}
          </p>
          <p class="text-sm text-muted">
            {{ radius.text }}
          </p>
        </OCard>
      </div>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Отступы
      </h3>
      <div class="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <OCard
          v-for="padding in paddings"
          :key="padding"
          :padding="padding"
          variant="outline"
        >
          <p
            class="text-sm"
            :class="padding === 'none' && 'bg-tint p-2'"
          >
            padding: {{ padding }}
          </p>
        </OCard>
      </div>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Слоты и интерактивность
      </h3>
      <div class="grid gap-3 md:grid-cols-2">
        <OCard>
          <template #header>
            <div>
              <p class="font-display text-sm font-semibold">
                Закупка на неделю
              </p>
              <p class="text-xs text-muted">
                Демо-черновик · 12 позиций
              </p>
            </div>
            <OBadge
              tone="warn"
              icon="question"
              size="sm"
            >
              Итог не подтверждён
            </OBadge>
          </template>
          <p class="text-sm text-muted">
            Сумма товаров известна, доставка уточняется. Незакрытые позиции остаются в потребности.
          </p>
          <template #footer>
            <OButton
              size="sm"
              variant="secondary"
            >
              Открыть
            </OButton>
            <OButton
              size="sm"
              variant="ghost"
            >
              Дублировать
            </OButton>
          </template>
        </OCard>
        <OCard
          as="a"
          href="#surfaces"
          interactive
          variant="mint"
          radius="screen-card"
        >
          <p class="font-display text-sm font-semibold">
            Вся карточка — ссылка
          </p>
          <p class="text-sm text-muted">
            При наведении поднимается тенью и сдвигом на 2 px за 160 мс. Для клавиатуры это настоящий &lt;a&gt;.
          </p>
        </OCard>
      </div>
    </div>
  </ShowcaseSection>
</template>
