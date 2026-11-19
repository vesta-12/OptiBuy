<script setup lang="ts">
import { iconPaths, type IconName } from '~/utils/icons'

const variants = ['primary', 'secondary', 'tonal', 'pear', 'ghost', 'danger'] as const
const iconNames = Object.keys(iconPaths) as IconName[]

// Async @click: the returned Promise drives the button's own loading state (spinner, aria-busy, disabled).
const fakeRequest = () => new Promise<void>((resolve) => {
  setTimeout(resolve, 1500)
})
</script>

<template>
  <ShowcaseSection
    id="buttons"
    title="Кнопки и действия"
    stories="C-02 · C-10"
    description="Капсульные кнопки C. На грушевой кнопке — только тёмный текст."
  >
    <div class="flex flex-wrap gap-3">
      <OButton
        v-for="variant in variants"
        :key="variant"
        :variant="variant"
      >
        {{ variant }}
      </OButton>
    </div>
    <div class="flex flex-wrap items-center gap-3">
      <OButton
        size="sm"
        icon-left="plus"
      >
        Добавить
      </OButton>
      <OButton icon-right="arrow">
        Сравнить варианты
      </OButton>
      <OButton
        size="lg"
        variant="pear"
        icon-left="basket"
      >
        Начать закупку
      </OButton>
      <OButton
        loading
        variant="secondary"
      >
        Сохраняем
      </OButton>
      <OButton disabled>
        Недоступно
      </OButton>
      <OButton
        icon="copy"
        label="Скопировать запрос"
        variant="tonal"
      />
      <OButton
        icon="x"
        label="Закрыть"
        variant="ghost"
      />
    </div>
    <div class="flex flex-wrap items-center gap-3">
      <OButton
        variant="secondary"
        icon-left="refresh"
        @click="fakeRequest"
      >
        Асинхронное действие (1,5 с)
      </OButton>
      <p class="text-xs text-muted">
        Если обработчик клика возвращает Promise, кнопка сама показывает загрузку и не принимает повторные нажатия.
      </p>
    </div>
    <OButton
      block
      icon-left="external"
      variant="secondary"
    >
      Открыть WhatsApp (не меняет статус запроса)
    </OButton>
  </ShowcaseSection>

  <ShowcaseSection
    id="icons"
    title="Иконки"
    stories="UI guide §6"
    description="Контурные SVG из утверждённого набора; тональную подложку даёт компонент."
  >
    <div class="flex flex-wrap gap-3">
      <OIcon
        v-for="tone in (['mint', 'pear', 'success', 'warn', 'error'] as const)"
        :key="tone"
        name="package"
        :tone="tone"
        :size="20"
      />
    </div>
    <ul class="grid grid-cols-[repeat(auto-fill,minmax(96px,1fr))] gap-2">
      <li
        v-for="name in iconNames"
        :key="name"
        class="flex flex-col items-center gap-1 rounded-field border border-line p-2 text-xs text-muted"
      >
        <OIcon
          :name="name"
          :size="22"
          class="text-ink"
        />
        {{ name }}
      </li>
    </ul>
  </ShowcaseSection>
</template>
