---
name: optibuy-backend-module
description: Реализовать бизнес-модуль бэкенда OptiBuy (reference, files, supplier, delivery, catalog, relationships, optimization, procurement) или новый ресурс в существующем модуле — пакеты api/service/persistence, миграция Flyway, проверка доступа через OrganizationAccess, DTO, ошибки, пагинация, тест изоляции организаций. Используй при любой новой серверной функциональности.
---

# Новый модуль / ресурс бэкенда

Прочитать: `docs/architecture/backend.md` (границы и контракт модуля), user stories модуля в `docs/product/MVP_USER_STORIES_v1.0.md`. Образец — модуль `identity`.

## Структура
```
kz.optibuy.<module>/            публичный контракт для других модулей (сервис-фасад, enum, record'ы)
  package-info.java             @ApplicationModule(displayName = ...) + Javadoc границы
  api/                          @RestController + request/response record'ы с Bean Validation
  service/                      бизнес-логика, @Transactional, проверки доступа
  persistence/                  JPA-сущности + Spring Data репозитории (видны только своему модулю)
```
Без пустых интерфейсов и «на будущее»-абстракций. Другой модуль — только через базовый пакет. Зависимости — только по карте в `docs/architecture/backend.md`; если нижнему модулю нужны данные сверху, он объявляет интерфейс в своём базовом пакете, а адаптер верхнего модуля использует узкий сервис чтения, а не вызывающий фасад. Новая зависимость — правка `package-info.java`, карты и `ModuleMapTests`.

## Шаги
1. **Миграция:** новый файл `src/main/resources/db/migration/V<NNN>__<module>_<what>.sql`, следующий номер без пропусков, обычный SQL, undo-миграций нет. Влитые миграции не редактировать, не переименовывать и не удалять (проверяют `MigrationFilesTests` и CI; правила — `backend/README.md`). Внешние ключи на `organization(id)` для данных организации, CHECK для enum, индексы под выборки.
2. **Сущности:** `@Version` для оптимистичной блокировки; количество, фасовка, цена, `Tri`, источник данных и двуязычный текст — типы из `kz.optibuy.shared.measure`, своих не заводить; деньги — `kz.optibuy.shared.money.Money` (BigDecimal + валюта); неизвестное значение — `null`, а не 0.
3. **Доступ:** первая строка каждого метода сервиса — `organizationAccess.require(orgId, user.id(), Permission.X)`. Вложенный объект искать по `(id, organizationId)`. `organizationId` из тела/пути — не доказательство доступа. Новые права — в `identity.Permission` + маппинг ролей в `MembershipRole`.
4. **API:** `@AuthenticationPrincipal AuthenticatedUser user`; ошибки — `ApiException.notFound/accessDenied/conflict/gone/of(...)`, поля контракта — `.withProperty(...)` (единый problem+json, примеры в `backend.md`). Текст клиенту — только из `messages_ru.properties` и `messages_kk.properties`: новый код или ограничение требуют строки там, иначе падает `MessageBundleTests`; списки — `Pageable` + `PageRequests.restrictSort(pageable, SORTABLE, DEFAULT_SORT)` → `PageResponse.of(page)`. Каждый новый маршрут — запись в `routes/RouteRegistry` в том же PR, иначе падает сборка: `docs/architecture/backend.md`, «Реестр маршрутов». Id другого объекта в теле или параметрах — отдельный тест на IDOR. `PATCH`, `PUT`: `version` в теле и `VersionCheck.require` в пишущей транзакции. Операция с `Idempotency-Key` (контракт требует его, например оформление): `Idempotency.execute(IdempotentRequest.from(http, user.id(), "модуль.действие"), () -> access.require(...), () -> ResponseEntity...)`, без внешней транзакции и без `REQUIRES_NEW` внутри; правила — `backend.md`, «Идемпотентность».
5. **Транзакционность/идемпотентность** (procurement): оформление корзины в одной транзакции, уникальность `purchase(cart_id)`, заголовок `Idempotency-Key`, `@Version` на корзине; цены, доставку и ограничения пересчитывает сервер.
6. **Лимит частоты** (вход, коды, письма, дорогие операции): политика в `application.yml` (`optibuy.rate-limit.policies.<name>`, лимит и окно через переменные окружения), `rateLimiter.policy("<name>")` в конструкторе, `rateLimiter.acquire(policy.subject(...))` первой строкой метода контроллера — вне транзакции и до работы, а для идемпотентных операций до `Idempotency.execute`. IP — `ClientAddress.of(request)`, e-mail — нормализованный. Тесты — по образцу `AuthRateLimitHttpTests` (`B0-08`, `D-22`).
7. **Письмо или SMS** (код, приглашение, уведомление): `outboundMessages.enqueue(OutboundMessage.email(…)/sms(…))` внутри транзакции операции, никогда не вызывать провайдера напрямую. Текст готовый, на языке адресата; `category` без персональных данных; `timeToLive` не дольше срока кода или ссылки. `ChannelDisabledException` → откат и `PROVIDER_DISABLED`. Секрет (код, токен) в БД — только HMAC или хеш, открыто — лишь в теле сообщения, которое шифрует очередь. Тест: откат операции не оставляет сообщения (`B0-09`, `D-23`).
6. **Тесты** (`@IntegrationTest`, `IntegrationTestSupport`): обязательно — пользователь чужой организации получает 404 на чтение/изменение/вложенные ресурсы, участник без права — 403; валидация → 400 `VALIDATION_FAILED`; основной сценарий.
7. **Проверить** скиллом `optibuy-backend-verify` (включая `ModularityTests`), обновить `docs/architecture/backend.md` и `docs/PROJECT_MAP.md`.
