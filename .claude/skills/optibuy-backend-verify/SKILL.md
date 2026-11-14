---
name: optibuy-backend-verify
description: Собрать и протестировать бэкенд OptiBuy (Java 25, Maven wrapper, интеграционные тесты на PostgreSQL через Testcontainers) на Windows с Docker Desktop. Используй перед коммитом изменений в backend/ и при разборе падающих тестов.
---

# Сборка и тесты бэкенда

## Окружение (Windows, Git Bash)

```bash
export JAVA_HOME="/c/Users/kyrlu/.jdks/openjdk-25.0.2"   # JDK 25 LTS; на другой машине — свой путь
export PATH="$JAVA_HOME/bin:$PATH"
docker info --format '{{.ServerVersion}}'                # Docker Desktop должен работать (Testcontainers)
```

Если Docker не отвечает (`dockerDesktopLinuxEngine`), запустить `"C:\Program Files\Docker\Docker\Docker Desktop.exe"` и подождать.

## Команды (из `backend/`)

| Задача | Команда |
|---|---|
| Все тесты + сборка | `./mvnw -B clean verify` (первый запуск качает зависимости и образ `postgres:18-alpine`, запускать в фоне) |
| Один класс | `./mvnw -B test -Dtest=OrganizationIsolationTests` |
| Только юнит-тесты денег | `./mvnw -B test -Dtest='Money*Tests'` |
| Проверка границ модулей | `./mvnw -B test -Dtest='ModularityTests,ModuleMapTests,ArchitectureRules*Tests'` |
| Только язык и тексты | `./mvnw -B test -Dtest='ApiLocaleResolverTests,ApiMessagesTests,MessageBundleTests,LocalizedErrorResponseTests,ProfileLocaleStepTests'` |
| Только миграции | `./mvnw -B test -Dtest='*Migration*,FlywayStartupTests'` |
| Без тестов | `./mvnw -B -DskipTests package` |
| Локальный запуск | `docker compose up -d postgres`, затем `DB_URL=jdbc:postgresql://localhost:5432/optibuy DB_USERNAME=optibuy DB_PASSWORD=<из .env> SESSION_COOKIE_SECURE=false RATE_LIMIT_SECRET=<из .env, ≥ 32 байт> ./mvnw spring-boot:run` |

Итог смотреть в строке `Tests run: N, Failures: 0, Errors: 0, Skipped: 0` и `BUILD SUCCESS`; отчёты — `target/surefire-reports/`.

## Как устроены тесты

- `@IntegrationTest` (`src/test/java/kz/optibuy/IntegrationTest.java`) — полный контекст + MockMvc на настоящей цепочке фильтров + PostgreSQL 18 из Testcontainers + боевые миграции Flyway. Один общий контекст на все классы.
- `IntegrationTestSupport` / `ApiClient` — регистрация, логин с настоящей сессионной cookie и настоящим CSRF-токеном (без `@WithMockUser` и `csrf()`-подстановок).
- `RealServerTests` — запуск на случайном порту: actuator доступен только на management-порту.
- `Route*Tests` — реестр маршрутов и матрица доступа (`B0-06`): `./mvnw -B test -Dtest='Route*Tests'`. Сообщение называет маршрут и сценарий; `positive control` значит, что неверна сама запись.
- `Idempotency*Tests` — `Idempotency-Key` (`B0-07`): `./mvnw -B test -Dtest='Idempotency*Tests'`. Тестовые операции — `idempotencyprobe.IdempotencyProbe`, вне сканирования приложения. Гонки сначала доказывают перекрытие через `pg_locks` (ожидание `transactionid`) и падают с «proves nothing», если его не было. Таймаут ожидания в тестах 3 с, поэтому класс гонок идёт около 25 с. Фоновая очистка в тестах выключена (`src/test/resources/application.properties`).
- `RateLimit*Tests`, `AuthRateLimitHttpTests`, `ClientAddressTests`, `RequestBodyLimitTests` — лимиты частоты и предел тела (`B0-08`): `./mvnw -B test -Dtest='RateLimit*Tests,AuthRateLimitHttpTests,ClientAddressTests,RateLimiterTests,RequestBodyLimitTests'`. Лимиты проверяются в отдельном контексте с боевыми значениями; в общем тестовом контексте они подняты до 1 000 000, потому что сотни пользователей регистрируются с 127.0.0.1.
- `Outbound*Tests`, `SmtpEmailSenderTests` — очередь писем и SMS (`B0-09`): `./mvnw -B test -Dtest='Outbound*Tests,SmtpEmailSenderTests'`. Нужен Docker: Mailpit (`axllent/mailpit:v1.27.0`) поднимается в Testcontainers. Воркер и очистка в общем контексте выключены; `OutboundWorkerMailpitTests` поднимает свой контекст с воркером и закрывает его после класса.
- `RequestLogging*Tests`, `LogMasking*Tests`, `RequestLogFilterTests`, `MaskedTextLogFormatterTests`, `OutboundLoggingTests` — логи и id запроса (`B0-10`): `./mvnw -B test -Dtest='kz.optibuy.shared.logging.*Tests,OutboundLoggingTests'`. Вывод тестов — JSON ECS, как в проде; тесты читают его через `OutputCaptureExtension`. Тела ответов, которые сравниваются целиком, сравнивать через `bodyWithoutRequestId` из `IntegrationTestSupport`: `requestId` у каждого запроса свой.
- `ContractShapeTests`, `JsonShapeTests` — форма ответов против эталонов `docs/api/fixtures` (`B0-13`): `./mvnw -B test -Dtest='JsonShapeTests,ContractShapeTests'`. Падение «diverges from the contract» — ответ не совпадает с эталоном: исправить код или (если это плановое расхождение) записать его в `ContractDivergences` с задачей; «now matches the contract» — расхождение закрыто, удалить запись. Эталоны читаются из `../docs/api/fixtures`.
- `JsonbExperimentTests` — опыт с JSONB (`B0-05`): настоящие Hibernate и PostgreSQL, таблица живёт только во время теста. Тестовые сущности — в пакете `persistencecheck`, вне сканирования приложения.
- `ModularityTests` — Spring Modulith `verify()`: модули не лезут во внутренние пакеты друг друга.
- `architecture/` — `ModuleMapTests` (объявленные зависимости равны карте), `ArchitectureRulesTests` (правила ArchUnit), `ArchitectureRulesEffectivenessTests` (те же проверки обязаны сработать на неверном коде из `archfixture`).
- `migration/` — миграции на отдельной пустой базе: порядок, совпадение схемы с эталоном, ограничения, запуск и перезапуск приложения, имена файлов.

## Частые проблемы

- `Could not find a valid Docker environment` — Docker Desktop не запущен.
- `liquibaseIsGone` падает — в `target/` остался старый changelog: `./mvnw clean verify`.
- `Found non-empty schema(s)` на старте — база создана до перехода на Flyway: см. `backend/README.md`, раздел «Database changes».
- `ddl-auto=validate` падает — сущность не совпадает с миграцией: менять схему новой миграцией, не правкой старой.
- `MessageBundleTests` падает — у кода, ключа `withMessage` или ограничения нет текста в `messages_ru.properties`, либо список ключей без казахского текста устарел.
- `ModuleMapTests` падает — изменён `allowedDependencies`: правка карты требует правки `backend.md` и теста вместе.
- `ModularityTests` падает — обращение к `<module>.persistence`/`service` из другого модуля; использовать публичный API модуля (базовый пакет).
