---
name: optibuy-demo
description: Подготовить и отрепетировать показ MVP OptiBuy — аккаунты для демо (скрипт scripts/demo-setup.sh), стенд без макетного слоя, репетиция по docs/DEMO_SCRIPT.md на собственном compose-проекте. Используй перед показом и при проверке, что на пути кафе/поставщика/оператора нет макетных данных.
---

# Показ MVP

1. Стенд: `optibuy-stand`, но с `SPRING_PROFILES_ACTIVE=demo` и `NUXT_PUBLIC_DEV_PAGES=false`. Для репетиции — свой проект `docker compose -p q02 -f compose.yaml -f <override>.yaml` (свои порты, подсеть, `POSTGRES_DB`); `TRUSTED_PROXIES` и `ipv4_address` frontend должны совпасть с подсетью override (`networks.stand.ipam.config: !override`).
2. Аккаунты: `BASE_URL=http://localhost:<порт> COMPOSE="docker compose -p q02 -f ..." scripts/demo-setup.sh`. Идемпотентен; пароли случайные, в `scripts/.demo-credentials` (git-ignored). Лимит регистрации — 10 в час с адреса: не заводите лишних аккаунтов.
3. Сценарий и ограничения — `docs/DEMO_SCRIPT.md`; файл для оператора — `docs/demo/price-list-sample.csv`.
4. Что должно быть скрыто при `DEV_PAGES=false`: роль «посмотреть как», плашка «Макет», `?state=`, `?demoRole=`, `/dev/**`; экраны на макетных данных (`MOCK_ONLY_PREFIXES` в `frontend/app/utils/route-guard.ts`) ведут на `/soon`, их пункты меню скрыты (`demo: true` в `utils/navigation.ts`).
5. Репетиция через Playwright: системный Chrome (`C:/Program Files/Google/Chrome/Application/chrome.exe`; встроенный chromium из `ms-playwright` на этой машине не запускается). Клики по чекбоксам и Reka-меню — настоящие (`mouse.down/up` или `click`), не `check()`.
6. Дымовой проход: по каждой роли открыть маршруты и проверить: один `<h1>`, нет «Макет», нет сырых i18n-ключей, нет горизонтального переполнения.
