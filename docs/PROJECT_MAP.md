# Карта проекта OptiBuy

Обновлено: 2026-10-30. Обновлять в конце каждой существенной задачи (что где лежит, статус, что дальше).

## Ветки
| Ветка | Что |
|---|---|
| `main` | Архитектура: `frontend/` (Nuxt) + `backend/` (Spring Boot) + документация + стенд. |
| `design/ui-kit` | Дизайн-пакет: HTML UI-kit (25 групп, вариант C), прототипы экранов, брендборд, демоданные, UI-guide. Визуальный источник для фронтенда: `git show design/ui-kit:<path>`. |

## Статус по зонам
| Зона | Состояние | Проверки |
|---|---|---|
| UI-kit на Nuxt | 31 примитив, 10 компонентов форм, 15 доменных композитов, 4 компонента каркаса; витрина `/dev/ui-kit` (27 секций) | lint 0, typecheck 0, vitest 256/256 (29 файлов) |
| Backend: каркас, безопасность, ошибки, пагинация, деньги | реализовано | `mvnw verify`: 104/104 |
| Backend: identity (регистрация, вход/выход, me, организации, участники) | реализовано минимально (OPEN-01 открыт) | интеграционные тесты, включая изоляцию организаций |
| Backend: catalog, delivery, procurement, relationships, optimization | только границы (`package-info.java`) и контракты в `docs/architecture/backend.md` | `ModularityTests` |
| Экраны кафе/поставщика | не начаты (ждут согласования сценариев) | — |
| Стенд | `compose.yaml`: postgres 18 → backend → frontend (prod-сборка) | скилл `optibuy-stand` |

## Где что лежит
### Документы
| Путь | Что |
|---|---|
| `docs/product/MVP_USER_STORIES_v1.0.md` | Сценарный контракт: роли, истории C-/S-/O-, статусы §7, правила расчёта §8, приватность §10 |
| `docs/product/MVP_FUNCTIONAL_SCOPE_v1.1.md` | Объём MVP, порядок интеграции, команда, `OPEN-01…08` |
| `docs/architecture/frontend.md` | Стек и версии, структура, конвенции компонентов, формы, API-клиент |
| `docs/architecture/backend.md` | Версии, модули и зависимости, безопасность, формат ошибок, контракты нереализованных модулей, открытые решения |
| `docs/SKILLS_MAP.md`, `.claude/skills/` | Скиллы и процедуры |
| `AGENTS.md`, `CLAUDE.md` | Правила для AI-агентов |

### Frontend (`frontend/`)
| Путь | Что |
|---|---|
| `app/assets/css/tokens.css`, `main.css` | Цвета светлой/тёмной темы; Tailwind `@theme` (радиусы C, тени, шрифты, длительности); палитра Tailwind отключена |
| `app/components/ui/` | OAccordion, OAlert, OBadge, OButton, OCard, OCheckbox, OChip, ODialog, OEmptyState, OFieldShell, OIcon, OInput, OLogo, OPagination, OPopover, OProgress, OQuantityInput, ORadioGroup, OSearchField, OSegmented, OSelect, OSheet, OSkeleton, OSpinner, OStatusTile, OSwitch, OTable, OTabs, OTextarea, OToaster, OTooltip |
| `app/components/form/` | OForm, OFormField, OFormInput, OFormTextarea, OFormSelect, OFormCheckbox, OFormSwitch, OFormRadioGroup, OFormQuantity, OFormSubmit (TanStack Form + Zod) |
| `app/components/domain/` | OPrice, ODataStatus, OPackInfo, OProductCard, OSupplierCard, OConstraintList, ODocumentItem, OPrivacyNote, OComparisonOption, OInfeasibleResult, OBasketSummary, ORequestCard, OHistoryItem, OImportPreview, OAssistantPanel (P1) |
| `app/components/layout/` | OAppShell, OSidebarNav, OBottomNav, OThemeToggle |
| `app/components/showcase/` | Секции витрины (только для `/dev/ui-kit`) |
| `app/utils/` | `icons` (61 иконка UI-kit), `variants` (tv/cn), `format` (деньги/единицы/даты), `status` (словарь статусов §7), `forms`, `problem`, `navigation`, `catalog-view`, `purchase-view` (view-модели — не API-контракт) |
| `app/composables/` | `useApi` (CSRF, same-origin), `useToast` |
| `server/routes/api/[...path].ts` | Прокси `/api/**` → backend (`NUXT_API_PROXY_TARGET`) |
| `test/` | Vitest: `utils/`, `components/` |

### Backend (`backend/`)
| Путь | Что |
|---|---|
| `src/main/java/kz/optibuy/shared/` | `api` (единый problem+json, PageResponse, сортировка по белому списку), `money/Money`, `security` (SecurityConfig, CORS, обработчики 401/403) |
| `src/main/java/kz/optibuy/identity/` | Публичный контракт: `OrganizationAccess`, `AuthenticatedUser`, `Permission`, `MembershipRole`, `OrganizationType`; внутри — `api/`, `service/`, `persistence/` |
| `src/main/java/kz/optibuy/{catalog,delivery,procurement,relationships,optimization}/` | `package-info.java` с границей модуля и разрешёнными зависимостями |
| `src/main/resources/application.yml` | Конфигурация; секреты только из окружения |
| `src/main/resources/db/changelog/` | Liquibase: `001-spring-session.sql`, `002-identity.sql` |
| `src/test/java/kz/optibuy/` | Testcontainers PostgreSQL 18; `OrganizationIsolationTests`, `AuthFlowTests`, `MembershipTests`, `RealServerTests`, `ModularityTests`… |

### Инфраструктура
| Путь | Что |
|---|---|
| `compose.yaml`, `.env.example` | Локальный стенд; `.env` не коммитится |
| `frontend/Dockerfile`, `backend/Dockerfile` | Многоступенчатые сборки, запуск не от root |
| `.github/workflows/ci.yml` | CI: фронтенд (lint/typecheck/test/build) и бэкенд (`mvnw verify`) |
| `.claude/launch.json` | Превью: `frontend-dev` (3001), `stand` (3000) |

## Открытые вопросы (кратко; полный список — в архитектурных документах)
- `OPEN-01` регистрация/восстановление (сейчас минимальный email+пароль), приглашения, роль оператора, rate limiting входа.
- Лицензия Liquibase 5.x (FSL-1.1-ALv2) — решение команды.
- `relationships`: «сообщения» в названии модуля противоречат §11 контракта (чата в MVP нет).
- PWA (manifest + service worker), финальная навигация (`OPEN-08`), аудит контраста тёмной темы.
- Node ≥ 24.15 для локальной разработки фронтенда (Nuxt 4.6).
