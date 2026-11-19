# Карта проекта OptiBuy

Обновлено: 2026-11-06. Обновлять в конце каждой существенной задачи (что где лежит, статус, что дальше).

## Актуальные продуктовые решения

[Ответы Софии от 06.11.2026](development/DECISIONS_2026-11-06.md) заменяют активный список незакрытых решений. Содержат принятые правила, уточнения U-01…U-06 и технические вопросы без назначений по прежним специальностям. Команда — четыре человека; сейчас Евгений ведёт backend, София/Codex — frontend. Эта запись не меняет статус готовности кода.

## Ветки
| Ветка | Что |
|---|---|
| `main` | Архитектура: `frontend/` (Nuxt) + `backend/` (Spring Boot) + документация + стенд. |
| `design/ui-kit` | Дизайн-пакет: HTML UI-kit (25 групп, вариант C), прототипы экранов, брендборд, демоданные, UI-guide. Визуальный источник для фронтенда: `git show design/ui-kit:<path>`. |

## Статус по зонам
| Зона | Состояние | Проверки |
|---|---|---|
| UI-kit на Nuxt | 37 примитивов, 10 компонентов форм, 16 доменных композитов, 9 компонентов каркаса; витрина `/dev/ui-kit` (28 секций) | lint 0, typecheck 0, vitest 320/320 (37 файлов) |
| Backend: каркас, безопасность, ошибки, пагинация, деньги, миграции Flyway | реализовано | `mvnw clean verify`: 1061/1061 запусков |
| Backend: identity (регистрация, вход/выход, me с `staffRole`, организации, участники, филиалы кафе — `M-01`) | реализовано минимально (вход по `D-06` ещё не реализован) | интеграционные тесты, включая изоляцию организаций |
| Backend: reference, supplier, delivery, catalog (`M-02`, `M-03`); optimization — решатель (`M-06/07`); files, relationships, procurement | первые четыре и решатель реализованы для MVP; files, relationships, procurement — только границы | `ModularityTests`, `ModuleMapTests`, `ArchitectureRulesTests` |
| Макеты всех страниц | 48 страниц кафе, поставщика, оператора, входа и организации на компонентах UI-kit и **демоданных**; бэкенд не подключён. Карта экранов — `/dev/pages`. Ждут доработки с командой | lint 0, typecheck 0, vitest 320/320, build; все маршруты 200; нет переполнения на 360 px |
| Стенд | `compose.yaml`: postgres 18 → backend → frontend (prod-сборка) | скилл `optibuy-stand` |

## Где что лежит
### Документы
| Путь | Что |
|---|---|
| `docs/product/MVP_USER_STORIES_v1.0.md` | Сценарный контракт: роли, истории C-/S-/O-, статусы §7, правила расчёта §8, приватность §10 |
| `docs/product/MVP_FUNCTIONAL_SCOPE_v1.1.md` | Объём MVP, порядок интеграции, команда, `OPEN-01…08` |
| `docs/product/FUNCTIONAL_SPEC.md` | Полный функционал: функции `F-…` по областям (BE-модуль, экран FE, статус), карта маршрутов, нефункциональные требования, этапы |
| `docs/api/README.md`, `docs/api/01…09-*.md` | Контракты API v0.1: общие правила (ошибки, деньги, единицы, версии, идемпотентность) и эндпоинты всех модулей с TS-типами |
| `docs/api/fixtures/<область>/*.json` | Эталонные ответы контрактов `01`–`07` (`B0-13`, `D-25`): 332 файла, каждый эндпоинт с телом и каждый код ошибки. Проверка — `frontend/test/contract`, `npm run contract:check`; бэкенд сверяет форму — `backend/src/test/java/kz/optibuy/contract` |
| `docs/product/DECISIONS.md` | Журнал решений `D-01…`, конфликты с контрактом `K-1…`, матрица ролей (предложение) |
| `docs/architecture/frontend.md` | Стек и версии, структура, конвенции компонентов, формы, API-клиент |
| `docs/architecture/backend.md` | Версии, модули и зависимости, безопасность, формат ошибок, контракты нереализованных модулей, открытые решения |
| `docs/architecture/backend-plan.md` | План разработки бэкенда (предложение): задачи `B0…B4` по этапам, новая карта модулей `A-1…A-6`, пробелы контрактов `G-1…G-13`, покрытие всех `F-…`, разобранное внешнее ревью. **Следующие шаги бэкенда смотреть здесь** |
| `docs/development/BACKEND_PROGRESS.md` | **Живая сводка бэкенда: читать перед работой в `backend/`.** Текущая задача, блокеры, подтверждения |
| `docs/development/MVP_7DAY_PLAN.md` | **План MVP на 16–22.11 (v0.4):** оценка v0.3, урезанный объём, задачи BE/FE/QA по дням, что резать при отставании |
| `docs/development/BACKEND_ROADMAP.md`, `BACKEND_DECISIONS_PENDING.md`, `tasks/` | Статусы всех задач плана, статусы решений `A-`, `G-`, `K-`, `D-`, `OPEN-`, чек-листы задач |
| `docs/DEMO_SCRIPT.md`, `docs/demo/price-list-sample.csv`, `scripts/demo-setup.sh` | **Q-02, показ 22.11:** сценарий на 10–15 минут (кафе, поставщик, оператор), честный список ограничений, синтетический прайс для шага оператора, скрипт аккаунтов для показа (идемпотентный, случайные пароли в `scripts/.demo-credentials`, в git не попадают). |
| `backend/.../catalog/demo/DemoAccounts.java`, `DemoAccountsTests` | **Q-03:** аккаунты хостируемого стенда (Render без shell/SQL) из `DEMO_ACCOUNTS_PASSWORD`, только профиль `demo`: кафе, поставщик (опубликован, с предложениями), оператор; идемпотентно, смена пароля перехэширует. `demo-setup.sh` остаётся для локального стенда. |
| `frontend/public/product-images/` (+ `SOURCES.md`), `compose.yaml` (`minio`, `minio-init`), `DemoDataLoader.applyImages`, `products.csv` (колонка `image`) | **D-30:** картинки товаров готового каталога (WebP, свободные лицензии). Локально — публичный бакет `product-images` в MinIO, адрес из `DEMO_IMAGE_BASE_URL`; на Render — статика фронтенда, `DEMO_IMAGE_BASE_URL=/product-images`. Только для теста и показа. |
| `frontend/server/utils/cold-start.ts`, `app/utils/service-starting.ts`, `app/components/domain/OServiceStarting.vue` | **Q-05…Q-07:** ожидание спящего бэкенда на бесплатном Render — прокси повторяет безопасные запросы до 20 с, SSR не ждёт, браузер будит бэкенд (`NUXT_PUBLIC_BACKEND_WAKE_URL`) и показывает экран «Сервис запускается» с таймером |
| `frontend/app/composables/useTour.ts`, `app/utils/tours.ts`, `app/utils/tour-state.ts`, `app/assets/css/tour.css`, `i18n/locales/*/tour.json` | **D-31:** тур для новых пользователей на driver.js — шаги по якорям `data-tour` на страницах кафе и поставщика, «Пропустить все подсказки», перезапуск из меню аккаунта; состояние на сервере (`user_tour`, `V008`, `Me.tour`, `PUT /api/auth/me/tour`, `identity/service/TourService`) |
| Стенд показа | https://optibuy-frontend.onrender.com — Render, снимок `main` в `ZxZxZ143/optibuy-demo` (там же `render.yaml`); аккаунты из `DEMO_ACCOUNTS_PASSWORD` (`Q-03`); сводка — `docs/development/MVP_7DAY_PLAN.md` §8 |
| `docs/SKILLS_MAP.md`, `.claude/skills/` | Скиллы и процедуры |
| `AGENTS.md`, `CLAUDE.md` | Правила для AI-агентов |

### Frontend (`frontend/`)
| Путь | Что |
|---|---|
| `app/assets/css/tokens.css`, `main.css` | Цвета светлой/тёмной темы; Tailwind `@theme` (радиусы C, тени, шрифты, длительности); палитра Tailwind отключена |
| `app/components/ui/` | OAccordion, OAlert, OAvatar, OBadge, OButton, OCard, OCheckbox, OChip, ODescriptionList, ODialog, ODropdownMenu, OEmptyState, OFieldShell, OFileUpload, OIcon, OInput, OLogo, OPagination, OPopover, OProgress, OQuantityInput, ORadioGroup, OSearchField, OSegmented, OSelect, OSheet, OSkeleton, OSpinner, OStatCard, OStatusTile, OStepper, OSwitch, OTable, OTabs, OTextarea, OToaster, OTooltip |
| `app/components/form/` | OForm, OFormField, OFormInput, OFormTextarea, OFormSelect, OFormCheckbox, OFormSwitch, OFormRadioGroup, OFormQuantity, OFormSubmit (TanStack Form + Zod) |
| `app/components/domain/` | OPrice, ODataStatus, OPackInfo, OProductCard, OSupplierCard, OConstraintList, ODocumentItem, OPrivacyNote, OComparisonOption, OInfeasibleResult, OBasketSummary, ORequestCard, OHistoryItem, OImportPreview, OVariantCard, ONeedItem, ONeedConstraints (F-03, реальный API потребности и расчёта), OPriceImportFlow (импорт поставщика и личный прайс кафе), OAssistantPanel (P1) |
| `app/components/layout/` | OAppShell, OSidebarNav, OBottomNav, OThemeToggle, OCabinetShell (шапка кабинета), OPageHeader, OMobileAction, OBranchSwitcher, OAccountMenu |
| `app/layouts/` | `cafe`, `supplier`, `admin`, `auth`, `default` (витрины) |
| `app/pages/` | `carts/[cartId]` и `carts/[cartId]/compare` — на реальном API (F-03; оформление `POST …/checkout` по контракту, M-09); `purchases`, `purchases/[id]`, `purchases/[id]/requests/[subOrderId]` и виджет «повторить» на `/` — на реальном API (F-04: история, запросы поставщикам, отметки, повтор/пересчёт; ссылки на каналы строятся на клиенте и статус не меняют). Остальное — макеты: `/` (кроме виджета), `catalog`, `suppliers`, `carts`, `my-suppliers`, `reports`, `org`, `account`, `auth`, `invite`, `onboarding`, `supplier/**`, `admin/**`; служебные `dev/ui-kit`, `dev/pages` |
| `app/mocks/` | **Демоданные макетов, не API-контракт**: `session` (демо-роль и фасад `useDemoSession`: при реальной сессии отдаёт данные `useSession`/`useBranches`, при выбранной демо-роли на стенде — демо), `catalog`, `cart`, `state` (`?state=`), `discovery`, `procurement`, `relationships`, `org`, `supplier`, `imports`, `admin`. Заменяются вызовами `useApi` по `docs/api/` |
| `i18n/locales/{ru,kk}/<область>.json` | Тексты по областям; `kk` — полный черновик ИИ (D-28, `docs/development/KK_TRANSLATION.md`), требует вычитки носителем; покрытие ключей и плейсхолдеров — `test/i18n/kk-coverage.test.ts` |
| `app/components/showcase/` | Секции витрины (только для `/dev/ui-kit`) |
| F-02 каталог кафе на реальном API | `pages/catalog/**`, `pages/suppliers/**` читают `…/catalog/**` через `composables/useCatalog.ts` (`useCatalogProducts/Product/ProductOffers/Suppliers/SupplierProfile`), `useCategories`, `useCatalogScope` (организация + текущий филиал), `useRemote`, `useAddToNeed` (черновик потребности филиала → `POST …/carts/{id}/items`, `409 ITEM_ALREADY_IN_CART`). Чистая логика: `utils/catalog-api.ts`, `utils/add-to-need.ts`; типы `utils/api-types-catalog.ts`; компоненты `OCatalogOffer`, `OZoneCoverage`, `ONeedQuantityDialog`; тексты `catalog-pages.json` (kk — черновик, D-28). `mocks/catalog`, `mocks/discovery` остаются для других макетов |
| `app/utils/` | `icons` (61 иконка UI-kit), `variants` (tv/cn), `format` (деньги/единицы/даты), `status` (словарь статусов §7), `forms`, `problem`, `navigation`, `catalog-view`, `purchase-view` (view-модели — не API-контракт) |
| `app/composables/` | `useApi` (типизированный клиент: CSRF с повтором, `Idempotency-Key`, `Problem` → `ApiError`), `useSession` (`GET /api/auth/me`, вход, регистрация, выход, активная организация, права), `useBranches` (филиалы кафе на реальном API), `useDeliveryZones`, `useErrorHandling` (ошибки → поля формы / тост с `requestId`), `useToast`; чистая логика — `app/utils/{api-client,api-types,session,permissions}.ts` (F-01) |
| F-03 потребность и сравнение на реальном API | utils: `api-types-procurement`, `procurement-api` (вызовы потребности/расчёта/оформления, очередь версий, ключ идемпотентности на попытку), `procurement-view` (единицы, разница по подтверждённым итогам, `suggestion` → изменение условия; F-03), `icons` (61 иконка UI-kit), `variants` (tv/cn), `format` (деньги/единицы/даты), `status` (словарь статусов §7), `forms`, `problem`, `navigation`, `catalog-view`, `purchase-view` (view-модели — не API-контракт); composables: `useCarts`, `useCart`, `useCalculation`, `useCheckout`, `useProcurementApi` (F-03), `usePurchases`, `usePurchase`, `usePurchasesApi`, `useRepeatPurchase` (F-04; утилиты `api-types-purchases`, `purchases-api`, `purchase-actions` — 409 → перечитать и сообщить, `purchase-model` — таблица переходов, ссылки каналов, форма изменённых условий), `useApi` (типизированный клиент: CSRF с повтором, `Idempotency-Key`, `Problem` → `ApiError`), `useSession` (`GET /api/auth/me`, вход, регистрация, выход, активная организация, права), `useBranches` (филиалы кафе на реальном API), `useDeliveryZones`, `useErrorHandling` (ошибки → поля формы / тост с `requestId`), `useToast`; чистая логика — `app/utils/{api-client,api-types,session,permissions}.ts` (F-01) |
| F-05 кабинет поставщика и импорт оператора на реальном API | `pages/supplier/{index,profile,offers,delivery}.vue` (профиль, предложения с серверными фильтрами, условия доставки; обзор собран из профиля/`totalElements`/условий — эндпоинта обзора нет), `pages/admin/imports.vue` (только `staffRole=OPERATOR`, иначе 404; id поставщика вводится вручную; загрузка синхронна, без опроса; колонки → строки → публикация с `Idempotency-Key`), `pages/admin/index.vue` (минимум). Документы, подтверждение, присоединение, импорт самим поставщиком — честная заглушка «позже» (`OSupplierLater`, D-27). utils: `api-types-supplier`, `supplier-api` (вызовы + запросы), `supplier-view` (форма ↔ тело запроса: основание цены явно, неизвестная цена = `null`, `FREE` только явно, путь ошибки `zones[i].cost.cost` → поле); composables `useSupplierApi`, `useOwnSupplierProfile` (имя `useSupplierProfile` занято F-02), `useSupplierOffers`, `useDeliveryTerms`, `useAdminPriceImports`, `useSupplierFormat`; компонент `OAdminImportReview`; тексты `supplier.json`/`admin.json` (kk — черновик, D-28). Ограничение: логотип и товарная привязка предложений не в UI. Моки `supplier`/`imports`/`admin` остаются у остальных макетов |
| `server/routes/api/[...path].ts` | Прокси `/api/**` → backend (`NUXT_API_PROXY_TARGET`) |
| `test/` | Vitest: `utils/`, `components/` |

### Backend (`backend/`)
| Путь | Что |
|---|---|
| `src/main/resources/messages_{ru,kk}.properties` | Тексты ошибок API. Перевод на казахский — черновик (`K-2`) |
| `src/test/java/kz/optibuy/routes/` | Реестр маршрутов и матрица доступа: новый маршрут без записи ломает сборку |
| `src/main/java/kz/optibuy/shared/` | `i18n` (выбор языка, тексты), `measure` (единицы, количество, фасовка, цена), `api` (единый problem+json, `ApiException` с полями и заголовками, PageResponse, сортировка по белому списку), `money/Money`, `security` (SecurityConfig, CORS, обработчики 401/403, предел тела 1 МБ → 413), `idempotency` (`Idempotency-Key`: ключ в транзакции операции, повтор после проверки прав, очистка; `B0-07`), `ratelimit` (лимиты частоты в PostgreSQL, IP клиента за доверенным прокси, очистка окон; `B0-08`), `outbound` (зашифрованная очередь писем и SMS: постановка в транзакции операции, воркер с арендой и токеном, повторы, SMTP, порт SMS, метрики; `B0-09`, `B0-10`), `logging` (`X-Request-Id`, MDC, строка на запрос, JSON ECS и текст с маскированием e-mail, телефонов и токенов; `B0-10`) |
| `src/main/java/kz/optibuy/staff/` | Служебные роли (`D-26`): `StaffAccess` (не оператор → 404), `StaffRole`; оператор выдаётся SQL (`backend/README.md`) |
| `src/main/java/kz/optibuy/reference/` | API справочников (`M-02`): категории с характеристиками, единицы и фасовки, зоны — ru/kk, `ETag`/`304`. Публичные `CategoryDirectory`, `DeliveryZoneDirectory` |
| `src/main/java/kz/optibuy/catalog/` | Каталог кафе (`M-02`): поиск товаров (`pg_trgm`, ё=е), фильтры, карточка, сводка предложений «от …» только по известным ценам. Видимость: опубликованные поставщики, личные предложения только своего кафе. `M-03` для кафе: предложения товара, предложение по id, список и профиль поставщиков с условиями и покрытием зоны (`CatalogOffers`, `CatalogSuppliers`). `M-03` для поставщика: `GET/POST …/supplier/offers`, `GET/PATCH …/supplier/offers/{id}`, `POST …/offers/publish`, `…/archive`, `…/confirm-actuality` (`SupplierOffers`; даты цены и наличия двигаются только при изменении цены/фасовки/наличия или `confirm-actuality`; публикация — только верифицированный поставщик; сопоставление с товаром временно `EXACT`/`AUTO`). `M-04`: импорт прайса оператором (`AdminPriceImportController`, `PriceImports`, пакет `imports` — чтение CSV/XLSX, разбор фасовки и цены, оценка строк; Apache POI `poi-ooxml` 5.5.1), загрузка и разбор синхронны; профиль `demo` — `demo/DemoDataLoader` (демобаза: 6 категорий, 8 районов, 50 товаров, 5 поставщиков и их прайсы из `resources/demo/*.csv` через тот же импорт; Q-01: каждый район обслуживают ≥ 3 из 5 поставщиков, недостающие зоны досоздаются в существующей демобазе при старте, см. `docs/development/E2E_CHECK_2026-11-18.md`) |
| `src/main/java/kz/optibuy/supplier/` | Кабинет поставщика (`M-03`): `GET/PATCH …/supplier/profile` (описание, категории, контакты; логотип позже). Публичные `SupplierDirectory` (`find`, `findAll`, `published`, `requireOwn`), `SupplierCard`. Публикация — SQL оператора (`backend/README.md`) |
| `src/main/java/kz/optibuy/procurement/` | Потребность кафе (`M-05`): `GET/POST …/carts`, `GET/PATCH/DELETE …/carts/{cartId}`, `PUT …/constraints`, `POST/PATCH/DELETE …/items` (`Carts`; версия потребности одна на все позиции, `409 ITEM_ALREADY_IN_CART` с `itemId`, `CART_CHECKED_OUT`, `BRANCH_ARCHIVED`; замены и лишний объём выключены по умолчанию; свободная позиция связывается с товаром; изменение `CALCULATED` → `RECALCULATION_REQUIRED`). Права `PURCHASES_READ` (владелец, аналитик), `PURCHASES_EDIT` (владелец). Публичные `CatalogProductLookup`, `UserDirectory` — для него. Расчёт (`M-08`): `POST …/carts/{cartId}/calculations`, `GET …/calculations/latest`, `GET …/calculations/{id}` (`Calculations`, `CalculationInputs` собирает вход решателя из БД через `catalog.CatalogOfferLookup` и `delivery.DeliveryTermsDirectory`, результат — неизменяемый снимок в `calculation.result`; версия потребности от расчёта не растёт). Оформление и закупки (`M-09`): `POST …/carts/{id}/checkout` (`Idempotency-Key`; `Checkouts`, `OfferRechecks` заново проверяет предложения варианта), `GET …/purchases[/{id}]`, `PUT …/request-text`, `POST …/request-text/reset`, `POST …/marks`, `POST …/purchases/{id}/repeat` и `/revise`, `GET …/carts/{id}/items/{itemId}/request-text` (`Purchases`, `PurchaseRepeats`, `OpenItemRequests`, тексты — `RequestTexts` из бандлов ru/kk; хранилище — `PurchaseStore`, JDBC) |
| `src/main/java/kz/optibuy/delivery/` | Условия доставки (`M-03`): `GET/PUT …/supplier/delivery-terms` (зоны, правило стоимости, минимальный заказ; неизвестное остаётся `UNKNOWN`). Публичные `DeliveryTermsDirectory`, `DeliveryCoverage` |
| `src/main/java/kz/optibuy/identity/` | Публичный контракт: `OrganizationAccess`, `AuthenticatedUser`, `Permission`, `MembershipRole`, `OrganizationType`; внутри — `api/`, `service/`, `persistence/` |
| `src/main/java/kz/optibuy/{reference,files,supplier,delivery,catalog,relationships,optimization,procurement}/` | `package-info.java` с границей модуля и разрешёнными зависимостями; `optimization` — решатель `Solver.solve` (перебор наборов поставщиков, целые упаковки, неизвестное ≠ 0), алгоритм в `optimization/engine` |
| `src/main/resources/application.yml` | Конфигурация; секреты только из окружения |
| `src/main/resources/db/migration/` | Flyway: `V001__spring_session.sql`, `V002__identity.sql`, `V003__idempotency.sql`, `V004__rate_limit.sql`, `V005__outbound_message.sql`, `V006__outbound_message_request_id.sql`, `V007__core_domain.sql` (схема всех бизнес-модулей, `M-00a`). Правила — `backend/README.md` |
| `src/test/java/kz/optibuy/` | Testcontainers PostgreSQL 18; `OrganizationIsolationTests`, `AuthFlowTests`, `MembershipTests`, `RealServerTests`, `ModularityTests`, `architecture/` (карта модулей, правила ArchUnit), `migration/` (проверки Flyway)… |
| `src/test/java/idempotencyprobe/` | Тестовые операции с `Idempotency-Key`. Вне `kz.optibuy`, чтобы сканирование компонентов не подхватило их в других контекстах. Заведомо неверные реализации для проверки действенности — `kz/optibuy/shared/idempotency/BrokenIdempotency` |
| `src/test/java/archfixture/` | Заведомо неверный код: проверки архитектуры обязаны на нём сработать. В приложение не входит |

### Инфраструктура
| Путь | Что |
|---|---|
| `compose.yaml`, `.env.example` | Локальный стенд; `.env` не коммитится |
| `frontend/Dockerfile`, `backend/Dockerfile` | Многоступенчатые сборки, запуск не от root |
| `.github/workflows/ci.yml`, `.github/scripts/` | CI: фронтенд (lint/typecheck/test/build) и бэкенд (`mvnw verify`, неизменность влитых миграций) |
| `frontend/app/utils/route-guard.ts`, `app/pages/soon.vue` | Правила кабинетов вынесены из middleware и покрыты тестами: оператор (`me.staffRole`) открывает `/admin/**` при любой организации; экраны на макетных данных вне `NUXT_PUBLIC_DEV_PAGES` ведут на «Раздел появится позже» |
| `.claude/launch.json` | Превью: `frontend-dev` (3001), `stand` (3000) |

## Открытые вопросы и решения
Полный список — `docs/product/DECISIONS.md`. Кратко:
- Решено, не реализовано: казахский язык (`D-17`), вход по e-mail/SMS/OAuth (`D-06`), филиалы кафе (`D-13`), роли по наименьшим привилегиям (`D-14`), файлы в S3 (`D-11`), тест-стенд в интернете (`D-02`), закрепление версии Node (`D-19`).
- Ждут команды: рейтинг поставщика против контракта (`K-1`), порядок способов входа и бюджет (`K-3`), хостинг пилота (`K-4`), модель аккаунтов (`K-5`), выбор S3 (`K-6`), подтверждение Java для оптимизатора (`D-05`).
- Ждут данных: формат импорта по реальным накладным (`D-20`).
- Прочее: приглашения в организацию, rate limiting входа, PWA, финальная навигация (`OPEN-08`), аудит контраста тёмной темы.
- Перед настоящим запуском убрать демо-слой: `app/mocks/`, переключатель ролей в меню аккаунта, `?demoRole=`, плашку «Макет», демо-переключатели исхода расчёта.
