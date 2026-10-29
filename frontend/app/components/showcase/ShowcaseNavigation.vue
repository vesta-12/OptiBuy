<script setup lang="ts">
import type { NavItem } from '~/utils/navigation'

// Hash-only targets keep the demo on this page; `active-path` drives the highlight.
const demoItems: NavItem[] = [
  { to: '#demo-home', label: 'Главная', icon: 'panel' },
  { to: '#demo-catalog', label: 'Каталог', icon: 'grid' },
  { to: '#demo-suppliers', label: 'Поставщики', icon: 'store' },
  { to: '#demo-purchases', label: 'Закупки', icon: 'clipboard', badge: 2 },
]

const desktopActive = ref('#demo-catalog')
const mobileActive = ref('#demo-purchases')

const page = ref(0)
const pageSize = 20
const totalElements = 57
const shownFrom = computed(() => page.value * pageSize + 1)
const shownTo = computed(() => Math.min((page.value + 1) * pageSize, totalElements))
</script>

<template>
  <ShowcaseSection
    id="navigation"
    title="Навигация и мобильная панель"
    stories="OPEN-08"
    description="Каркас приложения: на компьютере боковая навигация и поисковая шапка, на телефоне — нижняя навигация и одна закреплённая область действия. Финальная навигация ещё не согласована."
  >
    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Компьютер
      </h3>
      <div class="h-140 overflow-hidden rounded-component border border-line">
        <OAppShell
          contained
          :items="demoItems"
          :active-path="desktopActive"
          @select="desktopActive = $event.to"
        >
          <template #header>
            <label class="flex min-h-11 w-full max-w-md items-center gap-2 rounded-control border border-line bg-canvas px-4 text-sm text-muted focus-within:border-action">
              <OIcon
                name="search"
                :size="18"
              />
              <input
                type="search"
                aria-label="Поиск по каталогу"
                placeholder="Поиск по каталогу"
                class="min-w-0 flex-1 bg-transparent text-ink outline-none placeholder:text-muted"
              >
            </label>
          </template>
          <h4 class="font-display text-lg font-semibold text-ink">
            Каталог
          </h4>
          <p class="mt-2 max-w-prose text-sm text-muted">
            Демо-содержимое страницы. Основная область прокручивается внутри рамки, шапка и боковая навигация остаются на месте.
          </p>
          <ul class="mt-6 grid gap-3">
            <li
              v-for="n in 8"
              :key="n"
              class="rounded-field border border-line bg-surface p-4 text-sm text-ink"
            >
              Демо-позиция {{ n }}
            </li>
          </ul>
        </OAppShell>
      </div>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Телефон, 375 px
      </h3>
      <div class="h-140 w-93.75 max-w-full overflow-hidden rounded-component border border-line">
        <OAppShell
          contained
          :items="demoItems"
          :active-path="mobileActive"
          @select="mobileActive = $event.to"
        >
          <template #mobile-header>
            <OButton
              icon="search"
              variant="ghost"
              size="sm"
              label="Поиск"
            />
          </template>
          <template #mobile-action>
            <OButton
              block
              icon-right="arrow"
            >
              Сравнить варианты
            </OButton>
          </template>
          <h4 class="font-display text-lg font-semibold text-ink">
            Закупки
          </h4>
          <p class="mt-2 text-sm text-muted">
            Закреплённое действие стоит прямо над нижней навигацией — это одна общая панель, а не две накладывающиеся.
          </p>
          <ul class="mt-6 grid gap-3">
            <li
              v-for="n in 6"
              :key="n"
              class="rounded-field border border-line bg-surface p-4 text-sm text-ink"
            >
              Демо-позиция {{ n }}
            </li>
          </ul>
        </OAppShell>
      </div>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Пагинация
      </h3>
      <OPagination
        v-model:page="page"
        :size="pageSize"
        :total-elements="totalElements"
      />
      <p class="text-sm text-muted">
        Показаны {{ shownFrom }}–{{ shownTo }} из {{ totalElements }}. Страницы в API нумеруются с нуля: сейчас page = {{ page }}.
      </p>
    </div>

    <div class="flex flex-col gap-3">
      <h3 class="text-sm font-semibold text-ink">
        Переключатель темы
      </h3>
      <div>
        <OThemeToggle />
      </div>
    </div>
  </ShowcaseSection>
</template>
