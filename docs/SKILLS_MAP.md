# Карта скиллов и агентов

Что использует Claude Code в этом репозитории и зачем. Обновлять, когда появляется новая повторяющаяся процедура (→ новый проектный скилл) или новый тип агента.

## Проектные скиллы (`.claude/skills/`, в git)

| Скилл | Когда использовать | Что внутри |
|---|---|---|
| [`optibuy-stand`](../.claude/skills/optibuy-stand/SKILL.md) | Поднять/пересобрать/проверить/остановить локальный стенд | docker compose, health-проверки, smoke-curl, логи, сброс БД |
| [`optibuy-demo`](../.claude/skills/optibuy-demo/SKILL.md) | Перед показом MVP и при проверке, что на пути показа нет макетного слоя | `scripts/demo-setup.sh`, стенд без DEV_PAGES, репетиция по `docs/DEMO_SCRIPT.md` на своём compose-проекте |
| [`optibuy-frontend-check`](../.claude/skills/optibuy-frontend-check/SKILL.md) | Перед коммитом во `frontend/`, приёмка компонентов | lint, typecheck, vitest, build, проверка витрины в обеих темах |
| [`optibuy-ui-audit`](../.claude/skills/optibuy-ui-audit/SKILL.md) | После работы над экранами, перед показом макетов | все маршруты под ролями, переполнение на телефоне, таблицы, i18n, формулировки, скриншоты в обеих темах |
| [`optibuy-ui-component`](../.claude/skills/optibuy-ui-component/SKILL.md) | Новый/изменённый компонент UI-kit | где искать образец в `design/ui-kit`, папки, токены, `tv()`, Reka, a11y, инварианты, тест, витрина |
| [`optibuy-backend-verify`](../.claude/skills/optibuy-backend-verify/SKILL.md) | Сборка и тесты бэкенда | JDK 25, Maven wrapper, Testcontainers + Docker Desktop на Windows |
| [`optibuy-backend-module`](../.claude/skills/optibuy-backend-module/SKILL.md) | Реализация бизнес-модуля (catalog, procurement…) | пакеты api/service/persistence, миграция, `OrganizationAccess`, тест изоляции, Modulith |
| [`optibuy-backend-task`](../.claude/skills/optibuy-backend-task/SKILL.md) | Любая задача `B…` из плана бэкенда | порядок работы, трекеры в `docs/development/`, что считается `DONE`, остановка после задачи |
| [`optibuy-delegate`](../.claude/skills/optibuy-delegate/SKILL.md) | Перед запуском сабагента | как резать работу, обязательные пункты брифа, проверка отчёта |

## Агенты

| Агент | Модель | Для чего применяли |
|---|---|---|
| Основной (оркестратор) | Opus | Архитектура и выбор версий, security-модель, эталонные файлы (токены, `OButton`, `OIcon`, утилиты, конфиги), инфраструктура, ревью и финальные проверки |
| `general-purpose` | sonnet | Каркас бэкенда (identity, безопасность, ошибки, тесты), группы UI-компонентов фронтенда, доменные композиты, макеты страниц по группам |

## Инструменты Claude Code, на которые опираются скиллы

| Инструмент | Для чего |
|---|---|
| Browser pane (`preview_start`, `.claude/launch.json`) | Витрина `/dev/ui-kit` (`frontend-dev`, порт 3001) и стенд (`stand`, порт 3000): скриншоты, консоль, проверка тем и мобильной ширины |
| `AskUserQuestion` | Решения, которые принадлежат команде (куда деплоить стенд, как вливать в `main`, что оставить в `docs/`) |
| Память Claude (`~/.claude/projects/E--optibuy/memory`) | Предпочтения пользователя: оркестрация через дешёвых сабагентов, ведение карт проекта и скиллов |

## Рекомендуемые встроенные скиллы для следующих задач

| Скилл | Когда |
|---|---|
| `code-review` / `security-review` | Перед вливанием модулей с доступом к данным организаций |
| `engineering:testing-strategy` | План тестов оптимизатора (T-01…T-06 из контракта) |
| `engineering:architecture` | ADR при закрытии `OPEN-01…08` |
