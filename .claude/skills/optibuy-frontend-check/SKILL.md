---
name: optibuy-frontend-check
description: Прогнать проверки фронтенда OptiBuy (eslint, vue-tsc typecheck, vitest, сборка) и посмотреть витрину /dev/ui-kit. Используй перед коммитом изменений во frontend/ и при приёмке компонентов.
---

# Проверки фронтенда

Все команды — из `frontend/`.

| Шаг | Команда | Ожидание |
|---|---|---|
| Зависимости | `npm ci` | без ошибок (EBADENGINE на Node < 24.15 — предупреждение, обновить Node) |
| Линт + автоисправление | `npm run lint:fix` затем `npm run lint` | 0 errors |
| Типы | `npm run typecheck` | без ошибок (`nuxt typecheck` = vue-tsc) |
| Тесты | `npm run test` | все зелёные; конкретный файл: `npx vitest run test/components/OButton.test.ts` |
| Эталоны контрактов | `npm run contract:check` | все счётчики 0; то же проверяет `test/contract` внутри `npm run test` (`B0-13`). Правка `docs/api/*.md` правит и `docs/api/fixtures` |
| Всё сразу | `npm run check` | lint + typecheck + test |
| Прод-сборка | `npm run build` | `.output/` собран |

## Витрина

- Dev: `preview_start` с именем `frontend-dev` (`.claude/launch.json`, порт 3001) → http://localhost:3001/dev/ui-kit.
- Проверить обе темы (переключатель в шапке витрины), мобильную ширину (`resize_window` preset `mobile`), клавиатуру (Tab/Escape в оверлеях).
- SSR без ошибок: `curl -s -o /dev/null -w '%{http_code}' http://localhost:3001/dev/ui-kit` → 200; консоль браузера без ошибок (`read_console_messages`).

## Частые проблемы

- `Failed to resolve component` — файл компонента не существует или имя файла ≠ имени тега (`OButton.vue` ↔ `<OButton>`).
- Классы цвета «не работают» — используется не токен (палитра Tailwind отключена). Смотри `app/assets/css/main.css`.
- Ошибки типов в `.nuxt/` после правок конфигурации — `npx nuxt prepare`.
