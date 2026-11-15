# Ход работ по бэкенду

Читать перед любой работой в `backend/`. Обновляется при каждом изменении статуса задачи. Порядок работы — скилл [`optibuy-backend-task`](../../.claude/skills/optibuy-backend-task/SKILL.md).

| Что | Сейчас |
|---|---|
| Этап | 0 — фундамент |
| Текущая задача | нет: [`B1-00`](tasks/B1-00.md) — `DONE`, [PR #15](https://github.com/vesta-12/OptiBuy/pull/15) ждёт ревью; цепочка #12 → #13 → #14 → #15 не влита. Следующая задача **не начата** |
| Разрешённые исключения | `B0-03`, `B0-04`, `B0-05` и `B0-06` начаты при `B0-02` в статусе `VERIFYING` и при незавершённом ревью прежних PR: Женя разрешил это в поручениях от 2026-11-05. Критерии и статусы прежних задач от этого не меняются |
| Завершено | [`B0-01`](tasks/B0-01.md) — Flyway вместо Liquibase, [PR #1](https://github.com/vesta-12/OptiBuy/pull/1) влит в `main` (`0816794`). **Исключение:** независимое ревью PR отложено по решению Жени (поручение `B0-02`, 2026-11-05) и не проводилось. [`B0-03`](tasks/B0-03.md) — `ApiException` и коды ошибок, [PR #3](https://github.com/vesta-12/OptiBuy/pull/3) влит в `main` (`75c2ebf`) [`B0-04`](tasks/B0-04.md) — язык запроса и локализованные ошибки, [PR #4](https://github.com/vesta-12/OptiBuy/pull/4) влит в `main` (`36d608a`); перевод не утверждён (`K-2`). [`B0-05`](tasks/B0-05.md) — общие типы, [PR #5](https://github.com/vesta-12/OptiBuy/pull/5) влит в `main` (`98e31e8`); открыты `K-7` и допущения. [`B0-06`](tasks/B0-06.md) — проверка версии и реестр маршрутов, [PR #6](https://github.com/vesta-12/OptiBuy/pull/6) влит в `main` (`38bb6a5`). [`B0-07`](tasks/B0-07.md) — идемпотентность, [PR #9](https://github.com/vesta-12/OptiBuy/pull/9) влит в `main` (`58a0bde`), решения `G-11` → `D-21`. [`B0-08`](tasks/B0-08.md) — лимиты частоты в PostgreSQL, [PR #11](https://github.com/vesta-12/OptiBuy/pull/11) влит в `main` (`fc511ab`), решение `D-22`. [`B0-09`](tasks/B0-09.md) — зашифрованная очередь писем и SMS, [PR #12](https://github.com/vesta-12/OptiBuy/pull/12), решение `D-23`. [`B0-10`](tasks/B0-10.md) — логи и id запроса, [PR #13](https://github.com/vesta-12/OptiBuy/pull/13), решение `D-24`. [`B0-13`](tasks/B0-13.md) — эталонные ответы контрактов, [PR #14](https://github.com/vesta-12/OptiBuy/pull/14), решение `D-25`. [`B1-00`](tasks/B1-00.md) — контракт служебного API этапа 1, [PR #15](https://github.com/vesta-12/OptiBuy/pull/15), решение `D-26`. |
| Ожидают проверки | Контракт `D-21` — [PR #10](https://github.com/vesta-12/OptiBuy/pull/10), ревью команды. `B0-02`: подтверждение команды по `A-1` и `A-3`. Код, проверки, аудит и CI готовы, [PR #2](https://github.com/vesta-12/OptiBuy/pull/2) влит в `main` (`73eca1c`) по разрешению независимого ревью; подтверждения команды это не заменяет |
| Заблокировано | 0 задач по редакции v0.3 [дорожной карты](BACKEND_ROADMAP.md); K-4 и K-6 нужны только для M-11 |
| Следующее разрешённое действие | По [плану v0.4 на 16–22.11](MVP_7DAY_PLAN.md): день 1 — `M-00` (влить PR #10, решение по PR #8, `D-27`, закрыть `B0-02`) и `M-00a` (схема домена `V007`); параллельно Даша — модель решателя, София — клиент API (`F-01`) |
| Последний проверенный коммит | `ad45649` (`B0-10`), 1473 запуска, 0 ошибок |
| Дата последней проверки | 2026-11-14 |

## Текущие блокеры
- Команда ещё не утвердила контракты v0.1 и предложения `A-1…A-6`, `G-1…G-13`: см. [решения](BACKEND_DECISIONS_PENDING.md). `A-1` и `A-3` разрешены к реализации Женей, но подтверждения команды нет, поэтому `B0-02` не может быть `DONE`.
- `B0-02` стоит на невлитой `B0-01`: её PR зависит от PR #1, базу нужно обновить после его влития.

## Последние проверки
| Команда | Результат |
|---|---|
| `./mvnw -B verify` на `main` до `B0-01` | 104 теста, 0 ошибок |
| `./mvnw -B clean verify` на `2bac26d` | 136 тестов (104 прежних и 32 новых), 0 ошибок, 0 пропусков |
| Запуск, перезапуск, сравнение схем, отказ на старой базе, скрипт CI, compose на `2bac26d` | Все прошли, см. [вывод](tasks/B0-01-evidence.txt) |
| `./mvnw -B clean verify` на `c75927d` (изменён только комментарий в тесте) | 136 тестов, 0 ошибок, 0 пропусков |
| [CI по PR на `f933a88`](https://github.com/vesta-12/OptiBuy/actions/runs/41890950408) | `frontend` и `backend` прошли |
| `./mvnw -B clean verify` на `d04beba` | 340 запусков, 0 ошибок, 0 пропусков, см. [вывод](tasks/B0-03-evidence.txt) |
| [CI на `5ae60f3`](https://github.com/vesta-12/OptiBuy/actions/runs/41998495367), вершина `B0-03` | Прошёл, запись `DONE` у `B0-03` подтверждена |
| `./mvnw -B clean verify` и стенд через прокси на `cee077f` | 514 запусков, 0 ошибок, 0 пропусков, см. [вывод](tasks/B0-04-evidence.txt) |
| [CI на `9f1f676`](https://github.com/vesta-12/OptiBuy/actions/runs/42036770489), вершина `B0-04` | Прошёл, запись `DONE` у `B0-04` подтверждена |
| `./mvnw -B clean verify` и опыт с JSONB на PostgreSQL 18, `96e3a08` | 902 запусков, 0 ошибок, 0 пропусков, опыт прошёл, см. [вывод](tasks/B0-05-evidence.txt) |
| [CI на `e25afae`](https://github.com/vesta-12/OptiBuy/actions/runs/42048024446), вершина `B0-05` | Прошёл, запись `DONE` у `B0-05` подтверждена |
| `./mvnw -B clean verify`, матрица на MockMvc и Tomcat, `56d6694` | 1061 запусков, 0 ошибок, 0 пропусков, см. [вывод](tasks/B0-06-evidence.txt) |
| `./mvnw -B clean verify` и стенд на `514e4d0` | 173 теста, 0 ошибок, 0 пропусков, см. [вывод](tasks/B0-02-evidence.txt) |
| [CI на `514e4d0`](https://github.com/vesta-12/OptiBuy/actions/runs/41904821182) | `frontend` и `backend` прошли |

Подробности — в [чек-листе B0-01](tasks/B0-01.md).
| `./mvnw -B clean verify` на `main` `38bb6a5` перед `B0-07` | 1063 запуска, 0 ошибок |
| `./mvnw -B clean verify` на `94f5048` (`B0-07`) | 1165 запусков, 0 ошибок, 0 пропусков, см. [вывод](tasks/B0-07-evidence.txt) |
| `./mvnw -B clean verify` на `c3b1d9a` (`B0-07`, усиления финального аудита) | 1165 запусков, 0 ошибок, 0 пропусков |
| [CI на `8add586`](https://github.com/vesta-12/OptiBuy/actions/runs/43000652701), вершина `B0-07` | `frontend` и `backend` прошли, запись `DONE` у `B0-07` подтверждена |
| `./mvnw -B clean verify` на `main` `58a0bde` перед `B0-08` | 1165 запусков, 0 ошибок |
| `./mvnw -B clean verify` на `af4318b` (`B0-08`) | 1260 запусков, 0 ошибок, 0 пропусков, см. [вывод](tasks/B0-08-evidence.txt) |
| `./mvnw -B clean verify` на `5639ffd` (`B0-08`, исправления аудита) | 1261 запуск, 0 ошибок, 0 пропусков |
| `./mvnw -B clean verify` на `main` `fc511ab` перед `B0-09` | 1261 запуск, 0 ошибок |
| `./mvnw -B clean verify` на `9e1876f` (`B0-09`, после аудита и двух повторных проверок) | 1349 запусков, 0 ошибок, 0 пропусков, см. [вывод](tasks/B0-09-evidence.txt) |
| `./mvnw -B clean verify` на `b62627b` перед `B0-10` | 1349 запусков, 0 ошибок |
| `./mvnw -B clean verify` на `ad45649` (`B0-10`, после аудита) | 1473 запуска, 0 ошибок, 0 пропусков, см. [вывод](tasks/B0-10-evidence.txt); фронтенд — 351 тест |
| `./mvnw -B clean verify` на вершине `B0-13` | 1504 запуска, 0 ошибок, 0 пропусков, см. [вывод](tasks/B0-13-evidence.txt); фронтенд — 370 тестов |
| [CI на `55a45ef`](https://github.com/vesta-12/OptiBuy/actions/runs/43592351948), вершина `B1-00` | `frontend` и `backend` прошли, запись `DONE` у `B1-00` подтверждена |
| [CI на `b6c89bf`](https://github.com/vesta-12/OptiBuy/actions/runs/43566487880), вершина `B0-13` | `frontend` и `backend` прошли, запись `DONE` у `B0-13` подтверждена |
| [CI на `dbf6eed`](https://github.com/vesta-12/OptiBuy/actions/runs/43561438785), вершина `B0-10` | `frontend` и `backend` прошли, запись `DONE` у `B0-10` подтверждена; первый CI на `02c7534` упал на нестабильной проверке, разбор в `tasks/B0-10.md` |
| [CI на `4b1864d`](https://github.com/vesta-12/OptiBuy/actions/runs/43548464029), вершина `B0-09` | `frontend` и `backend` прошли, запись `DONE` у `B0-09` подтверждена |
| [CI на `8de5b71`](https://github.com/vesta-12/OptiBuy/actions/runs/43048517531), вершина `B0-08` | `frontend` и `backend` прошли, запись `DONE` у `B0-08` подтверждена |
