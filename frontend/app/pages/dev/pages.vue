<script setup lang="ts">
/**
 * Map of all page mockups for review: every screen as the right demo role, plus links to its
 * non-happy states (`?state=`). A developer tool like /dev/ui-kit, so its text is not localized.
 */
definePageMeta({ middleware: 'dev-only' })
useHead({ title: 'Макеты страниц · OptiBuy' })

type Screen = { title: string, path: string, states?: string[] }
type Group = { id: string, title: string, role: string, note?: string, screens: Screen[] }

const LIST_STATES = ['empty', 'loading', 'error']

const groups: Group[] = [
  {
    id: 'auth',
    title: 'Вход и начало работы',
    role: 'CAFE_OWNER',
    screens: [
      { title: 'Вход', path: '/auth/login', states: ['error', 'unverified'] },
      { title: 'Регистрация', path: '/auth/register' },
      { title: 'Вход по телефону', path: '/auth/phone' },
      { title: 'Завершение регистрации', path: '/auth/complete' },
      { title: 'Подтверждение почты', path: '/auth/verify-email', states: ['success', 'error'] },
      { title: 'Забыли пароль', path: '/auth/forgot' },
      { title: 'Новый пароль', path: '/auth/reset' },
      { title: 'Возврат от провайдера', path: '/auth/callback?status=error&code=ACCOUNT_EXISTS_LINK_REQUIRED' },
      { title: 'Приглашение', path: '/invite/demo', states: ['expired', 'mismatch', 'used'] },
      { title: 'Первая настройка', path: '/onboarding' },
    ],
  },
  {
    id: 'cafe',
    title: 'Кафе: закупка',
    role: 'CAFE_OWNER',
    note: 'Сравнение открывается с результатом только после расчёта или с ?outcome=',
    screens: [
      { title: 'Главная', path: '/', states: ['empty'] },
      { title: 'Каталог', path: '/catalog', states: LIST_STATES },
      { title: 'Товар', path: '/catalog/milk' },
      { title: 'Товар без предложений', path: '/catalog/container' },
      { title: 'Поставщики', path: '/suppliers', states: LIST_STATES },
      { title: 'Профиль поставщика', path: '/suppliers/sup-a' },
      { title: 'Профиль из открытых источников', path: '/suppliers/sup-b' },
      { title: 'Потребность', path: '/carts/cart-next-shift', states: ['empty'] },
      { title: 'Сравнение: все позиции покрыты', path: '/carts/cart-next-shift/compare?outcome=complete' },
      { title: 'Сравнение: предварительный', path: '/carts/cart-next-shift/compare?outcome=partial' },
      { title: 'Сравнение: нет варианта', path: '/carts/cart-next-shift/compare?outcome=none' },
      { title: 'Закупки', path: '/purchases', states: LIST_STATES },
      { title: 'Закупка', path: '/purchases/p-demo-1' },
      { title: 'Запрос поставщику', path: '/purchases/p-demo-1/requests/so-p-demo-1-a' },
    ],
  },
  {
    id: 'relationships',
    title: 'Кафе: поставщики и отчёты',
    role: 'CAFE_OWNER',
    screens: [
      { title: 'Мои поставщики', path: '/my-suppliers', states: LIST_STATES },
      { title: 'Личная запись о поставщике', path: '/my-suppliers/new' },
      { title: 'Карточка моего поставщика', path: '/my-suppliers/my-sup-a' },
      { title: 'Загрузка личного прайса', path: '/my-suppliers/my-sup-a/import' },
      { title: 'Отчёты (P1)', path: '/reports', states: LIST_STATES },
    ],
  },
  {
    id: 'org',
    title: 'Организация и аккаунт',
    role: 'CAFE_OWNER',
    screens: [
      { title: 'Реквизиты', path: '/org/settings' },
      { title: 'Филиалы', path: '/org/branches', states: LIST_STATES },
      { title: 'Участники и приглашения', path: '/org/members', states: LIST_STATES },
      { title: 'Профиль', path: '/account' },
      { title: 'Вход и безопасность', path: '/account/security' },
      { title: 'Ещё (меню телефона)', path: '/more' },
    ],
  },
  {
    id: 'supplier',
    title: 'Кабинет поставщика',
    role: 'SUPPLIER_OWNER',
    screens: [
      { title: 'Обзор', path: '/supplier', states: LIST_STATES },
      { title: 'Профиль компании', path: '/supplier/profile' },
      { title: 'Подтверждение права управления', path: '/supplier/verification' },
      { title: 'Заявка на существующий профиль', path: '/supplier/claim' },
      { title: 'Предложения', path: '/supplier/offers', states: LIST_STATES },
      { title: 'Импорт прайсов', path: '/supplier/imports', states: LIST_STATES },
      { title: 'Проверка прайса', path: '/supplier/imports/imp-demo' },
      { title: 'Условия доставки', path: '/supplier/delivery' },
      { title: 'Документы', path: '/supplier/documents', states: LIST_STATES },
    ],
  },
  {
    id: 'admin',
    title: 'Служебный интерфейс оператора',
    role: 'OPERATOR',
    screens: [
      { title: 'Обзор', path: '/admin', states: LIST_STATES },
      { title: 'Каталог', path: '/admin/catalog', states: LIST_STATES },
      { title: 'Поставщики', path: '/admin/suppliers', states: LIST_STATES },
      { title: 'Заявки', path: '/admin/verifications', states: LIST_STATES },
      { title: 'Проверка документов', path: '/admin/documents', states: LIST_STATES },
      { title: 'Сопоставления', path: '/admin/matching', states: LIST_STATES },
      { title: 'Импорты', path: '/admin/imports', states: LIST_STATES },
      { title: 'Журнал действий', path: '/admin/audit', states: LIST_STATES },
    ],
  },
]

const reducedRoles = [
  { title: 'Закупщик: потребность', path: '/carts/cart-next-shift', role: 'CAFE_PURCHASER' },
  { title: 'Закупщик: участники (нет доступа)', path: '/org/members', role: 'CAFE_PURCHASER' },
  { title: 'Закупщик: мои поставщики (только чтение)', path: '/my-suppliers', role: 'CAFE_PURCHASER' },
  { title: 'Аналитик: потребность (только чтение)', path: '/carts/cart-next-shift', role: 'CAFE_ANALYST' },
  { title: 'Аналитик: отчёты', path: '/reports', role: 'CAFE_ANALYST' },
  { title: 'Менеджер каталога: обзор', path: '/supplier', role: 'SUPPLIER_CATALOG_MANAGER' },
  { title: 'Менеджер каталога: профиль (нет доступа)', path: '/supplier/profile', role: 'SUPPLIER_CATALOG_MANAGER' },
]

const link = (path: string, role: string, state?: string) => {
  const params = [state ? `state=${state}` : '', `demoRole=${role}`].filter(Boolean).join('&')
  return `${path}${path.includes('?') ? '&' : '?'}${params}`
}
const total = groups.reduce((sum, group) => sum + group.screens.length, 0)
</script>

<template>
  <div class="mx-auto flex max-w-6xl flex-col gap-8 px-4 py-8 md:px-8">
    <header class="flex flex-wrap items-end justify-between gap-4">
      <div>
        <p class="text-xs font-semibold tracking-widest text-action uppercase">
          Developer preview · демоданные
        </p>
        <h1 class="mt-2 font-display text-3xl font-semibold text-ink md:text-4xl">
          Макеты страниц
        </h1>
        <p class="mt-2 max-w-prose text-sm text-muted">
          {{ total }} экранов. Ссылка сразу открывает экран под нужной ролью; меню аккаунта в шапке тоже переключает роль. Данные не сохраняются и сбрасываются при перезагрузке.
        </p>
      </div>
      <div class="flex items-center gap-2">
        <OButton
          to="/dev/ui-kit"
          variant="secondary"
          icon-right="arrow"
        >
          UI-kit
        </OButton>
        <OThemeToggle />
      </div>
    </header>

    <section
      v-for="group in groups"
      :key="group.id"
      :aria-labelledby="`pages-${group.id}`"
      class="flex flex-col gap-3"
    >
      <div>
        <h2
          :id="`pages-${group.id}`"
          class="font-display text-xl font-semibold text-ink"
        >
          {{ group.title }}
        </h2>
        <p
          v-if="group.note"
          class="mt-1 text-sm text-muted"
        >
          {{ group.note }}
        </p>
      </div>
      <ul class="divide-y divide-line overflow-hidden rounded-component border border-line bg-surface">
        <li
          v-for="screen in group.screens"
          :key="screen.path"
          class="flex flex-wrap items-center justify-between gap-x-4 gap-y-1 px-4 py-2.5"
        >
          <NuxtLink
            :to="link(screen.path, group.role)"
            class="min-w-0 text-sm font-medium text-action hover:underline"
          >
            {{ screen.title }}
          </NuxtLink>
          <span
            v-if="screen.states"
            class="flex flex-wrap gap-1.5"
          >
            <NuxtLink
              v-for="state in screen.states"
              :key="state"
              :to="link(screen.path, group.role, state)"
              class="rounded-control border border-line px-2 py-0.5 text-xs text-muted hover:text-action"
            >
              {{ state }}
            </NuxtLink>
          </span>
        </li>
      </ul>
    </section>

    <section
      aria-labelledby="pages-roles"
      class="flex flex-col gap-3"
    >
      <h2
        id="pages-roles"
        class="font-display text-xl font-semibold text-ink"
      >
        Ограниченные роли
      </h2>
      <ul class="divide-y divide-line overflow-hidden rounded-component border border-line bg-surface">
        <li
          v-for="item in reducedRoles"
          :key="`${item.role}-${item.path}`"
          class="px-4 py-2.5"
        >
          <NuxtLink
            :to="link(item.path, item.role)"
            class="text-sm font-medium text-action hover:underline"
          >
            {{ item.title }}
          </NuxtLink>
        </li>
      </ul>
    </section>
  </div>
</template>
