# OptiBuy

Адаптивная веб-платформа (web + PWA) для кафе: собрать закупочную потребность, сравнить допустимые предложения поставщиков и подготовить отдельные запросы для внешнего согласования. Пилот — Алматы, тенге, интерфейс на русском.

**Статус:** заложена архитектура. Работают каркас приложения, UI-kit на Nuxt, минимальная аутентификация и организации с участниками. Каталог, доставка, закупки, отношения и оптимизация — описаны границами и контрактами, бизнес-логика не реализована.

> Дизайн-пакет (интерактивный UI-kit на HTML, прототипы экранов, брендборд, демоданные, UI-guide) перенесён в ветку [`design/ui-kit`](https://github.com/vesta-12/OptiBuy/tree/design/ui-kit). Это визуальный источник истины для фронтенда.

## Структура

| Путь | Что внутри |
|---|---|
| [`frontend/`](frontend) | Nuxt 4 + Tailwind 4 + Reka UI, UI-kit компонентов, формы на TanStack Form + Zod. |
| [`backend/`](backend) | Java 25 + Spring Boot 4.1 модульный монолит: PostgreSQL, Liquibase, Spring Security (сессии), Spring Modulith-проверка границ. |
| [`docs/product/`](docs/product) | Продуктовые контракты: user stories v1.0, функциональный scope v1.1. |
| [`docs/architecture/`](docs/architecture) | Архитектура фронтенда и бэкенда, контракты модулей. |
| [`docs/PROJECT_MAP.md`](docs/PROJECT_MAP.md) | Карта проекта: что где лежит и в каком состоянии. |
| [`docs/SKILLS_MAP.md`](docs/SKILLS_MAP.md) | Скиллы и агенты Claude Code, которые используются в проекте. |
| [`.claude/skills/`](.claude/skills) | Проектные скиллы: повторяющиеся процедуры (стенд, проверки, новый компонент, новый модуль). |
| [`compose.yaml`](compose.yaml) | Локальный стенд: PostgreSQL + backend + frontend. |

## Быстрый старт (локальный стенд)

Нужен Docker Desktop.

```bash
cp .env.example .env
docker compose up --build -d
```

- Приложение: http://localhost:3000
- Витрина компонентов: http://localhost:3000/dev/ui-kit (включена через `NUXT_PUBLIC_DEV_PAGES=true` в `.env`)
- API: http://localhost:3000/api/** (прокси Nuxt → backend) или напрямую http://localhost:8080/api/**
- PostgreSQL: `127.0.0.1:5432`

Остановить: `docker compose down` (данные БД остаются в volume `pgdata`; `docker compose down -v` удалит их).

## Разработка

| Задача | Команда |
|---|---|
| Frontend dev-сервер | `cd frontend && npm ci && npm run dev` |
| Frontend проверки | `cd frontend && npm run check` (lint + typecheck + tests) |
| Backend тесты (нужен Docker) | `cd backend && ./mvnw verify` |
| Backend локально | `docker compose up -d postgres`, затем `./mvnw spring-boot:run` с переменными из [`backend/README.md`](backend/README.md) |

Требования: Node `^22.22.3 || ^24.15 || >=26`, JDK 25, Docker. Подробности — в [`docs/architecture/frontend.md`](docs/architecture/frontend.md) и [`docs/architecture/backend.md`](docs/architecture/backend.md).

CI (GitHub Actions, [`.github/workflows/ci.yml`](.github/workflows/ci.yml)) запускает те же проверки на каждый push в `main` и pull request.

## Команда

| Участник | Роль | Зона |
|---|---|---|
| Adel Abdrakhmanova | Backend & Integration | Авторизация, организации, API, хранение, интеграция модулей |
| Darya Ivaikina | Optimization Engineer | Модель закупки, ограничения, расчёт вариантов |
| Yevgenii Kyrlukov | Data Lead / QA | Импорт, нормализация, master-каталог, сопоставление, QA |
| Sofiya Serbina | Frontend & UX/UI | UI-kit, экраны, адаптивность, темы, UX-приёмка |

## Продуктовые инварианты (кратко)

Потребность ≠ упаковка; каталог ≠ наличие; расчёт ≠ заказ; подготовленный запрос ≠ отправленный. Неизвестные цена, доставка и наличие никогда не становятся 0 / «бесплатно» / «в наличии». Замены и перепокупка выключены по умолчанию. Личные прайсы видит только своё кафе — проверка на сервере, не скрытием кнопки. Без встроенного чата, оплаты, звёздных рейтингов и автоматических подтверждений. Полный контракт — [`docs/product/MVP_USER_STORIES_v1.0.md`](docs/product/MVP_USER_STORIES_v1.0.md).
