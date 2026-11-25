# Frontend — архитектура и конвенции

**Статус:** каркас и UI-kit. Экраны кафе/поставщика ещё не реализованы (ждут согласования сценариев).
**Источник дизайна:** ветка `design/ui-kit` (`ui-kit/index.html`, `ui-kit/tokens.css`, `docs/UI_GUIDE.md`, `references/screens-part1.html`).

## Стек и версии

| Что | Версия | Почему |
|---|---|---|
| Nuxt | 4.6.3 | SSR + файловый роутинг, папка `app/`. Требует Node `^22.22.3 \|\| ^24.15 \|\| >=26`. |
| Vue | 3.5 | Из Nuxt. |
| Tailwind CSS | 4.3 (`@tailwindcss/vite`) | Утилиты поверх **наших** токенов; стандартная палитра отключена. |
| Reka UI | 2.11 | Headless-примитивы (Dialog, Select, Switch, NumberField, Combobox, Toast…): доступность и клавиатура без чужого визуального стиля — весь вид задаём токенами. Меняется дизайн → меняем классы, не библиотеку. |
| tailwind-variants + tailwind-merge | 3.3 / 3.7 | Варианты компонентов (`tv`) и слияние классов (`cn`), настроены на наши радиусы/тени. |
| TanStack Form (Vue) | 1.33 | Формы с точечными подписками: ввод в поле перерисовывает только это поле, а не всю форму. Валидация — Standard Schema. |
| Zod | 4.6 | Схемы валидации (Standard Schema), общие для форм и API-типов. |
| @nuxtjs/color-mode | 4.1 | Светлая/тёмная/системная тема через `data-theme` на `<html>`. |
| @nuxt/fonts | 1.2 | Onest + Unbounded (Google) скачиваются при сборке и раздаются локально; файлы шрифтов не коммитим. |
| @nuxtjs/i18n | 10.6 | Пока только `ru`; внутренние строки компонентов — через `$t`, чтобы локализация не требовала переписывания. |
| Vitest + @nuxt/test-utils + happy-dom | 5.0 / 4.3 | Юнит- и компонентные тесты в Nuxt-окружении. |
| ESLint (@nuxt/eslint, stylistic) | 10 | Линт + форматирование (2 пробела, одинарные кавычки, без `;`). |
| TypeScript | 5.9 | `vue-tsc` пока не поддерживает TS 7 (нативный компилятор). |

VeeValidate не выбран: последняя стабильная 4.15.1 (июнь 2025) не поддерживает Zod 4, v5 в бете.

## Структура

```
frontend/
  app/
    assets/css/        tokens.css (значения из UI-kit) + main.css (Tailwind @theme)
    components/
      ui/              универсальные примитивы: OButton, OIcon, OInput, ODialog…
      form/            поля, привязанные к форме: OForm, OFormInput, OFormSubmit…
      domain/          композиты из UI-kit с продуктовой семантикой: OPrice, OProductCard…
      layout/          каркас приложения: OAppShell, OSidebarNav, OBottomNav…
      showcase/        секции витрины /dev/ui-kit (не используются в продукте)
    composables/       useApi (клиент API с CSRF), useToast…
    middleware/        dev-only (скрывает /dev/** вне dev и тест-стенда)
    pages/             index, dev/ui-kit
    utils/             icons (из UI-kit), variants (tv/cn), format (деньги/единицы/даты), forms, problem
  i18n/locales/ru.json
  server/routes/api/[...path].ts   прокси /api/** → backend
  public/brand/        утверждённые логотипы
  test/                Vitest (utils/, components/)
```

## Конвенции компонентов

- **Имя файла = имя тега** с префиксом `O`: `components/ui/OButton.vue` → `<OButton>`. Автоимпорт без префикса пути (`pathPrefix: false`), поэтому имена уникальны во всём `components/`.
- **Только токены.** Цвета — классы `bg-surface`, `text-ink`, `text-muted`, `border-line`, `bg-action text-on-action`, `bg-pear text-pear-ink`, `bg-success-bg text-success`, `bg-warn-bg text-warn`, `bg-error-bg text-error`, `bg-mint`, `bg-tint`, `bg-canvas`. Радиусы — `rounded-control` (капсула), `rounded-component` (26/10), `rounded-screen-card` (28/12), `rounded-panel`, `rounded-field` (12px). Тени — `shadow-soft`, `shadow-lift`. Шрифт акцентных заголовков — `font-display`. Длительности — `duration-short` (160мс), `duration-panel` (220мс). Hex в компонентах запрещён.
- **Варианты через `tv()`** из `~/utils/variants` (пример — `OButton.vue`); пропсы `variant`/`size` типизируются через `VariantProps`. Внешний `class` сливается через `cn()`.
- **Reka UI** — для любого интерактивного примитива со сложной доступностью (диалоги, селекты, переключатели, number field, combobox, tabs, tooltip, toast). Импорт явный: `import { DialogRoot } from 'reka-ui'`.
- **Иконки** — только `<OIcon name="…">` из набора UI-kit (`utils/icons.ts`, 61 иконка). Декоративные — `aria-hidden`; смысловые — `label`. Кнопка только с иконкой обязана иметь `label`.
- **Движение** короткое и по действию; бесконечная анимация — только для настоящей загрузки. `prefers-reduced-motion` глобально отключает анимации. Логотип не анимируется.
- **Тексты** интерфейса — русские; внутренние строки компонентов (закрыть, загрузка, неизвестно…) — через `$t('common.*')`.
- **Доступность:** видимый `:focus-visible` (токен `--focus`), Escape и возврат фокуса в оверлеях, связь label/hint/error через `id` + `aria-describedby`, `aria-invalid` у полей с ошибкой.
- **Продуктовые инварианты в UI** (контракт §7–§8): неизвестная цена/доставка/наличие показываются явным состоянием, никогда как 0/«бесплатно»/«в наличии» (`formatMoney` возвращает `null`); цена за единицу и за упаковку подписаны; «Предоставлено» ≠ «Проверено»; открытие WhatsApp/почты не меняет статус запроса; нет звёзд, рейтингов, «Надёжный», выдуманной экономии.

## Формы

```vue
<script setup lang="ts">
import { useForm } from '@tanstack/vue-form'
import { z } from 'zod'

const schema = z.object({ email: z.email('Укажите почту'), password: z.string().min(12, 'Минимум 12 символов') })
const form = useForm({
  defaultValues: { email: '', password: '' },
  validators: { onBlur: schema, onSubmit: schema },
  // Обязательно: иначе после первого blur с ошибкой TanStack не запускает submit-валидацию
  // и пользователь не увидит ошибки остальных полей. OFormSubmit не блокируется невалидностью.
  canSubmitWhenInvalid: true,
  onSubmit: async ({ value }) => { /* await api(...) ; ошибки сервера → applyServerErrors(form, problem) */ },
})
</script>

<template>
  <OForm :form="form">
    <OFormInput name="email" label="Почта" type="email" autocomplete="email" />
    <OFormInput name="password" label="Пароль" type="password" />
    <OFormSubmit>Войти</OFormSubmit>
  </OForm>
</template>
```

`OForm` кладёт форму в `provide`; каждое `OForm*`-поле само вызывает `useField` и подписано только на своё состояние (тест `test/components/forms.test.ts` падает, если поле подписать на всю форму). Ошибки бэкенда (`problem+json` → `errors[]`) раскладываются по полям через `applyServerErrors` и снимаются при редактировании поля. Ошибка показывается после blur или попытки отправки. Компоненты: `OForm`, `OFormField` (произвольный контрол через слот), `OFormInput`, `OFormTextarea`, `OFormSelect`, `OFormCheckbox`, `OFormSwitch`, `OFormRadioGroup`, `OFormQuantity`, `OFormSubmit`.

## API

- Браузер ходит только на свой origin: `/api/**` проксируется Nitro на бэкенд (`NUXT_API_PROXY_TARGET`, по умолчанию `http://localhost:8080`). Сессионная cookie остаётся first-party, CORS не нужен.
- `useApi()` — `$fetch` с `credentials: 'include'`; перед небезопасными методами берёт CSRF-токен из cookie `XSRF-TOKEN` (при отсутствии — `GET /api/auth/csrf`) и отправляет заголовок `X-XSRF-TOKEN`.
- Холодный старт бэкенда на Render (Q-05/Q-06): прокси держит запрос браузера не дольше `NUXT_API_COLD_START_WAIT_MS` (по умолчанию 20 с), затем отвечает `503 SERVICE_STARTING`; браузер повторяет запрос каждые 5 с до 6 минут, потом показывает «Не удалось запустить сервис» с кнопкой «Повторить». SSR шлёт `x-optibuy-no-wait: 1` — прокси делает одну попытку и сразу отвечает 503 (заголовок только отключает ожидание и не передаётся бэкенду). Запросы прокси не будят спящий бэкенд на Render, поэтому браузер сам пингует его: `NUXT_PUBLIC_BACKEND_WAKE_URL` (на Render — публичный URL бэкенда + `/api/auth/csrf`; пусто = выключено) — `fetch(..., { mode: 'no-cors' })` сразу и каждые 20 с, пока показан экран запуска.
- Ошибки — `Problem` (`utils/problem.ts`): `status`, стабильный `code`, `errors[]`.

## Команды

```bash
npm ci                # установка (из frontend/)
npm run dev           # http://localhost:3000 (в .claude/launch.json — порт 3001)
npm run check         # lint + typecheck + test
npm run build && node .output/server/index.mjs
```

Витрина компонентов: `/dev/ui-kit` — доступна в `nuxt dev` и при `NUXT_PUBLIC_DEV_PAGES=true` (тест-стенд). В продакшене скрыта.

## PWA (`D-41`, `F-X-04`)

- **Service worker свой** — `server/routes/sw.js.ts`; какой запрос как обслуживать, решает одна функция `app/utils/sw-routing.ts` (её текст встраивается в `sw.js`, она же покрыта тестами). `/api/**` и HTML страниц не кэшируются никогда; кэш — только статика (`/_nuxt/`, `/_fonts/`, иконки, бренд, картинки товаров). Имя кэша содержит id сборки: новая сборка ставит новый SW и удаляет старый кэш.
- **Офлайн** — без сети переход по странице показывает `/offline.html` (`server/routes/offline.html.ts`: токены из `tokens.css` и тексты из `i18n/locales/*/pwa.json` читаются как server assets, ru/kk, обе темы). Плашка `OOfflineBar` и повторная загрузка экранов `useRemote` после возврата сети.
- **Установка** — `OInstallBanner` (логика `useInstallPrompt`, платформа `utils/install-platform.ts`, событие ловит `plugins/install-prompt.client.ts`): только на сенсорных устройствах и не в установленном приложении; Android — системный диалог, iOS — инструкция. «Не сейчас» — на 14 дней.
- **Регистрация** — `plugins/pwa.client.ts`, только в production-сборке: в `nuxt dev` SW нет, проверять на стенде. `theme-color` — `plugins/theme-color.client.ts`: цвет `--surface` берётся из `tokens.css`, тег ставится только в браузере (на сервере выбор темы неизвестен, а серверный тег unhead не заменяет — браузер взял бы первый подходящий). Манифест — `public/manifest.webmanifest`, иконки — `public/icons/` (сгенерированы из знака без изменений, maskable — с полями).

## Открытые вопросы

- Финальная навигация и экраны — `OPEN-08`; `OAppShell` — только каркас из UI-kit.
- Тёмная тема — рабочая адаптация; контраст проверить на реальных экранах.

## Контракты API
Типы и эндпоинты — `docs/api/`. Значения перечислений в API — `UPPER_SNAKE`; ключи в `app/utils/status.ts` и единицы в `app/utils/format.ts` нужно выровнять с ними (`docs/api/README.md`, `02-reference.md`). Пока эндпоинта нет — мок по тому же типу.

## Макеты страниц
Все экраны из `FUNCTIONAL_SPEC §3` собраны на компонентах UI-kit и **демоданных**. Это первая итерация для доработки с командой; бэкенд к ним не подключён. Карта экранов: `/dev/pages`.

- **Раскладки.** `definePageMeta({ layout: 'cafe' | 'supplier' | 'admin' | 'auth' })`. Для `/account/**`, `/org/**` и `/more` раскладку выбирает `middleware/cabinet.global.ts` по типу аккаунта; там же редирект из чужого кабинета.
- **Заголовок и действие.** `OPageHeader` даёт единственный `<h1>`. Главное действие на телефоне — `OMobileAction`: кнопка встаёт над нижней навигацией одной общей панелью.
- **Демо-слой — `app/mocks/`.** Страницы импортируют его явно. При подключении API заменяются вызовы, а не вёрстка. `useDemoSession().can()` повторяет матрицу прав из `docs/api/01-identity.md`; это только удобство, настоящая проверка на сервере.
- **Предпросмотр.** `?demoRole=<роль>`, `?state=empty|loading|error`, у сравнения `?outcome=complete|partial|none`.
- **Тексты.** `i18n/locales/ru/<область>.json`: у каждой области свои верхнеуровневые ключи. Казахский (`D-17`) пока показывает русский; переключатель языка — в меню аккаунта.
- **Брендовые поверхности** — `bg-brand text-white`: `bg-action` в тёмной теме становится светлым.

Кандидаты в общие компоненты: редактор контактов (профиль поставщика и «Мои поставщики»), строка предложения поставщика, панель фильтров.
