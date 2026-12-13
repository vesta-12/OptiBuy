---
name: optibuy-stand
description: Поднять, пересобрать, проверить или остановить локальный тест-стенд OptiBuy (docker compose: PostgreSQL + Spring Boot + Nuxt). Используй, когда нужно показать UI-kit/приложение, проверить интеграцию фронта и бэка или посмотреть логи стенда.
---

# Локальный стенд OptiBuy

Стенд = `compose.yaml` в корне: `postgres` (18-alpine) → `backend` (Spring Boot, ждёт healthy БД) → `frontend` (сайт, порт 3000) и `admin` (админ-панель, порт 3002, `ADMIN_PORT`): одна Nuxt prod-сборка в двух режимах `NUXT_PUBLIC_APP_MODE` (`D-42`), обе ждут healthy backend. Рядом `minio` (локальное S3, `D-30`) и одноразовый `minio-init`. Порты слушают только `127.0.0.1`.

## Поднять / пересобрать

1. Docker Desktop должен работать: `docker info --format '{{.ServerVersion}}'`. Если ошибка `dockerDesktopLinuxEngine` — запустить `"C:\Program Files\Docker\Docker\Docker Desktop.exe"` и подождать ~30–60 с.
2. `.env` в корне: если нет — `cp .env.example .env` (пароль локальный; `.env` не коммитить). Ключ очереди писем (`B0-09`) в примере нарочно пуст: удалить строку `OUTBOUND_KEYS=` и выполнить `echo "OUTBOUND_KEYS=k1:$(openssl rand -base64 32)" >> .env`. Без ключа `docker compose` не стартует («set OUTBOUND_KEYS in .env»). Письма стенда смотреть в Mailpit: http://127.0.0.1:8025. В `.env` нужны `MINIO_ROOT_USER`/`MINIO_ROOT_PASSWORD` (плейсхолдеры в примере есть; без них compose не стартует).
3. `docker compose up --build -d` (из корня репозитория; первая сборка 3–6 минут — запускать в фоне).
4. Дождаться health: `docker compose ps` → все `healthy`/`running`.

### MinIO и картинки товаров (`D-30`)

- API: http://localhost:9000 (`MINIO_PORT`), консоль: http://127.0.0.1:9001 (`MINIO_CONSOLE_PORT`), вход — `MINIO_ROOT_USER`/`MINIO_ROOT_PASSWORD` из `.env`. Бакет `product-images`, публичное чтение: `curl -I http://localhost:9000/product-images/milk.webp` → 200 `image/webp`.
- Картинки попадают туда так: `minio-init` (одноразовый контейнер `minio/mc`) при каждом `up` создаёт бакет, включает публичное чтение и зеркалит `frontend/public/product-images/` (смонтирована только для чтения). Новую картинку положить в эту папку и `docker compose up -d minio-init`.
- URL в `product.image_url` ставит `DemoDataLoader` при старте бэкенда (профиль `demo`) из `DEMO_IMAGE_BASE_URL`; по умолчанию compose подставляет адрес MinIO. Если порт MinIO сменён, `DEMO_IMAGE_BASE_URL` в `.env` должен указывать на него (браузер ходит прямо в MinIO).
- Образы `minio/minio` и `minio/mc` закреплены релизными тегами; если Docker Hub их не отдаёт, взять локально имеющиеся или заменить реестр/тег в `compose.yaml`.

## Проверить

- `curl -s -o /dev/null -w '%{http_code}' http://localhost:3000/` → 200
- `curl -s -o /dev/null -w '%{http_code}' http://localhost:3000/dev/ui-kit` → 200 (при `NUXT_PUBLIC_DEV_PAGES=true`)
- `curl -s http://localhost:3000/api/auth/csrf` → JSON с `token` (прокси Nuxt → backend работает)
- `curl -s -o /dev/null -w '%{http_code}' http://localhost:3000/api/organizations` → 401 (доступ закрыт без сессии)
- Actuator наружу не опубликован: `curl http://localhost:8080/actuator/health` не должен отдавать статус.
- Открыть в браузерной панели: `preview_start` с именем `stand` из `.claude/launch.json` (http://localhost:3000).

Регистрация закрыта (`D-42`): первый администратор создаётся при старте из `ADMIN_EMAIL`/`ADMIN_PASSWORD`, тестовые кафе и поставщики — из `DEMO_ACCOUNTS_PASSWORD` (профиль `demo`). Сценарий ниже и `scripts/demo-setup.sh` требуют `REGISTRATION_OPEN=true` в `.env`.

Полный сценарий через прокси (регистрация → вход → организация → me → выход): получить cookie `XSRF-TOKEN` через `GET /api/auth/csrf`, затем слать JSON с заголовком `X-XSRF-TOKEN` и cookie-jar (`curl -b jar -c jar`). Ожидание: 201 → 200 → 201 → 200 (членство OWNER) → 204 → `me` 401. После входа токен перевыпускается — перечитать его из jar.

## Логи и отладка

- `ports are not available ... 5432` — на машине уже работает свой PostgreSQL: поставить в `.env` `POSTGRES_PORT=55432` (на этой машине так и сделано) и повторить `docker compose up -d`.
- `Bind for 0.0.0.0:8080 failed: port is already allocated` — порт занят другим проектом (на этой машине — контейнеры `vympel-*`, их не останавливать): поставить в `.env` `BACKEND_PORT=8081` (так и сделано с 2026-11-16).
- `Found non-empty schema(s) "public" but no schema history table` и данные терять нельзя — не делать `down -v`, а создать рядом пустую базу: `docker compose exec -T postgres psql -U optibuy -d optibuy -c "CREATE DATABASE optibuy_v2 OWNER optibuy"`, в `.env` поставить `POSTGRES_DB=optibuy_v2`, затем `docker compose up -d`. Старая база `optibuy` остаётся нетронутой. На этой машине стенд работает на `optibuy_v2` с 2026-11-16.
- `POST /api/organizations` требует заголовок `Idempotency-Key: <uuid>` (`D-21`), иначе `400 BAD_REQUEST`.
- Кириллица в `curl -d '…'` из Git Bash на Windows приходит искажённой (сервер честно отвечает 400). Тело с кириллицей писать в файл и отправлять `--data-binary @file.json`.

- `docker compose logs -f backend` / `frontend` / `postgres`
- Миграции Flyway падают → смотреть `docker compose logs backend | grep -i flyway`.
- `Found non-empty schema(s)` в логах backend — volume создан до перехода на Flyway. Сброс ниже — только с согласия владельца данных.
- Полный сброс данных БД: `docker compose down -v` (удаляет volume `pgdata` — только для локального стенда).

## Остановить

`docker compose down` (данные сохраняются).
