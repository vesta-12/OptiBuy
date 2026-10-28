# Проверки пакета v1.0

Дата: 28.10.2026. Это smoke-проверка передачи UI, не production-сертификация.

## Выполнено

| Проверка | Результат | Условия |
|---|---|---|
| 25 groups / only C | PASS | — |
| component search | PASS | — |
| unknown delivery does not produce final total | PASS | — |
| dialog / Escape / return focus | PASS | — |
| theme switch light/dark/system | PASS | — |
| no horizontal overflow | PASS | 390/768/1440px; two themes; fallback fonts |
| reduced motion | PASS | — |
| no JS runtime exceptions in kit | PASS | — |
| screen reference: catalog / quantity input / add 20L | PASS | — |
| screen reference: product / dark | PASS | — |
| no JS runtime exceptions in first-screen checks | PASS | — |
| all JSON parse | PASS | — |
| three original sources byte-identical | PASS | — |
| no font binaries | PASS | — |


Отдельно проверен синтаксис встроенных JavaScript-блоков командой `node --check`. Просмотрены снимки верхней части UI-kit и блока кнопок/поиска. Относительные ссылки пакета проверены по наличию файлов.

## Ограничения проверки

Браузер: установленный Chromium через Playwright, HTML загружался непосредственно в документ (`set_content`). Переходы к локальному HTTP/file URL были запрещены политикой среды, поэтому открытие через настоящий локальный сервер здесь не проверено. Относительные ссылки проверялись статически, а не кликом по HTTP.

Внешние Google Fonts были отключены в browser smoke-test: геометрия проверялась с fallback-шрифтами. Onest/Unbounded следует перепроверить в браузере команды с сетью. Файлы шрифтов не добавлены.

Проверены ширины 390/768/1440, обе темы и выбранные взаимодействия; это не аудит Safari/iPhone, не проверка всех ассистивных технологий и не полный прогон всех 25 компонентов. Локальное хранение между перезапусками, clipboard, установка PWA, работа service worker, сеть, API, серверные права и GitHub-операции не тестировались. В пакете нет production-приложения и npm build.

Источники `screens-part1.html`, JSON выбора и сценарный контракт сохранили исходные байты. Возможные продуктовые ограничения прототипов не исправлялись скрытно.
