<script setup lang="ts">
/**
 * Developer preview of every reusable component (test stand / UX review).
 * Each section lives in components/showcase/Showcase*.vue and mirrors a UI kit group.
 * Data on this page is synthetic demo data, not market information.
 */
definePageMeta({ middleware: 'dev-only' })
useHead({ title: 'UI-kit · OptiBuy' })

const sections = [
  { id: 'buttons', title: 'Кнопки' },
  { id: 'icons', title: 'Иконки' },
  { id: 'fields', title: 'Поля' },
  { id: 'controls', title: 'Выбор' },
  { id: 'search', title: 'Поиск' },
  { id: 'forms', title: 'Формы' },
  { id: 'filters', title: 'Фильтры' },
  { id: 'disclosure', title: 'Раскрытие' },
  { id: 'overlays', title: 'Панели' },
  { id: 'navigation', title: 'Навигация' },
  { id: 'table', title: 'Таблица' },
  { id: 'statuses', title: 'Статусы' },
  { id: 'surfaces', title: 'Карточки' },
  { id: 'feedback', title: 'Обратная связь' },
  { id: 'empty', title: 'Пустые состояния' },
  { id: 'primitives', title: 'Новые примитивы' },
  { id: 'product', title: 'Товар' },
  { id: 'supplier', title: 'Поставщик' },
  { id: 'quantity', title: 'Количество' },
  { id: 'constraints', title: 'Ограничения' },
  { id: 'comparison', title: 'Сравнение' },
  { id: 'basket', title: 'Итог' },
  { id: 'documents', title: 'Документы' },
  { id: 'requests', title: 'Запросы' },
  { id: 'history', title: 'История' },
  { id: 'import', title: 'Импорт' },
  { id: 'privacy', title: 'Приватность' },
  { id: 'assistant', title: 'Помощник (P1)' },
] as const
</script>

<template>
  <div class="mx-auto flex max-w-6xl flex-col gap-8 px-4 py-8 md:px-8">
    <header class="flex flex-wrap items-end justify-between gap-4">
      <div>
        <p class="text-xs font-semibold tracking-widest text-action uppercase">
          Developer preview · демоданные
        </p>
        <h1 class="mt-2 font-display text-3xl font-semibold text-ink md:text-4xl">
          OptiBuy UI-kit
        </h1>
        <p class="mt-2 max-w-prose text-sm text-muted">
          Все переиспользуемые компоненты Expressive Flow (C) на Nuxt. Проверяйте обе темы, клавиатуру и мобильную ширину.
        </p>
      </div>
      <div class="flex items-center gap-2">
        <OButton
          to="/dev/pages"
          variant="secondary"
          icon-right="arrow"
        >
          Макеты страниц
        </OButton>
        <OThemeToggle />
      </div>
    </header>

    <nav
      aria-label="Разделы UI-kit"
      class="sticky top-0 z-10 -mx-4 overflow-x-auto bg-canvas/90 px-4 py-2 backdrop-blur md:-mx-8 md:px-8"
    >
      <ul class="flex gap-2 text-xs whitespace-nowrap">
        <li
          v-for="section in sections"
          :key="section.id"
        >
          <a
            :href="`#${section.id}`"
            class="inline-flex rounded-control border border-line bg-surface px-3 py-1.5 text-muted hover:text-action"
          >{{ section.title }}</a>
        </li>
      </ul>
    </nav>

    <!-- Base: actions, fields, selection -->
    <ShowcaseButtons />
    <ShowcaseFields />
    <ShowcaseControls />
    <ShowcaseSearch />
    <ShowcaseForms />
    <!-- Structure: filters, disclosure, overlays, navigation, data -->
    <ShowcaseFilters />
    <ShowcaseDisclosure />
    <ShowcaseOverlays />
    <ShowcaseNavigation />
    <ShowcaseTable />
    <!-- Feedback and states -->
    <ShowcaseStatuses />
    <ShowcaseSurfaces />
    <ShowcaseFeedback />
    <ShowcaseEmpty />
    <ShowcasePrimitives />
    <!-- Domain composites (purchase flow) -->
    <ShowcaseProduct />
    <ShowcaseSupplier />
    <ShowcaseQuantity />
    <ShowcaseConstraints />
    <ShowcaseComparison />
    <ShowcaseBasket />
    <ShowcaseDocuments />
    <ShowcaseRequests />
    <ShowcaseHistory />
    <ShowcaseImport />
    <ShowcasePrivacy />
    <ShowcaseAssistant />
  </div>
</template>
