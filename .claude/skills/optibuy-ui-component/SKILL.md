---
name: optibuy-ui-component
description: Добавить или изменить переиспользуемый компонент UI-kit OptiBuy во frontend (O-префикс, токены, tailwind-variants, Reka UI, тест, секция витрины /dev/ui-kit). Используй, когда нужен новый компонент, вариант компонента или перенос группы из ветки design/ui-kit.
---

# Новый компонент UI-kit

1. **Найти образец в дизайне.** Ветка `design/ui-kit`: `git show design/ui-kit:ui-kit/index.html` — CSS в строках 3–90 (искать класс через grep), разметка групп — в JS (`case '<group>':`). Правила — `git show design/ui-kit:docs/UI_GUIDE.md`. Поведение — `docs/product/MVP_USER_STORIES_v1.0.md` (§7 статусы, §8 расчёт, §9 ошибки).
2. **Выбрать папку:** `app/components/ui/` (универсальный примитив), `form/` (поле, привязанное к форме через `OFormField`), `domain/` (композит с продуктовой семантикой), `layout/` (каркас). Имя файла = тег: `OPriceTag.vue` → `<OPriceTag>`; имя уникально во всём `components/`.
3. **Стиль:** только токены (`bg-surface`, `text-ink`, `rounded-component`, `shadow-soft`… — список в `docs/architecture/frontend.md`). Варианты — `tv()` из `~/utils/variants` по образцу `OButton.vue`; внешний `class` — через `cn()`. Интерактивный примитив с a11y — на Reka UI (явный импорт из `reka-ui`). Иконки — `<OIcon>`.
4. **Доступность:** label/aria-* для полей, `aria-label` для кнопок-иконок, видимый фокус, Escape + возврат фокуса в оверлеях; внутренние строки — `$t('common.*')` (`i18n/locales/ru.json`).
5. **Инварианты контракта:** неизвестное ≠ 0/бесплатно/в наличии (`formatMoney` → `null`), цена за единицу ≠ за упаковку, «Предоставлено» ≠ «Проверено», никаких звёзд/рейтингов/«лучшая цена»/выдуманной экономии.
6. **Тест** в `test/components/<Name>.test.ts` (`mountSuspended` из `@nuxt/test-utils/runtime`; порталы Reka — `attachTo: document.body`).
7. **Витрина:** добавить пример в соответствующий `app/components/showcase/Showcase*.vue` (или новую секцию + строка в `sections` и тег в `app/pages/dev/ui-kit.vue`). Демоданные помечать как демо.
8. **Проверить** скиллом `optibuy-frontend-check`, обновить `docs/PROJECT_MAP.md` (список компонентов).
