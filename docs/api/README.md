# API OptiBuy — контракты для фронтенда и бэкенда

**Версия контрактов:** 0.1 (2026-11-03). Предложение; нужно согласование Адель (backend), Софии (frontend), Даши (optimization), Жени (data).
**Функциональная карта:** [FUNCTIONAL_SPEC.md](../product/FUNCTIONAL_SPEC.md). **Решения:** [DECISIONS.md](../product/DECISIONS.md).

По этим документам фронтенд и бэкенд разрабатываются независимо: фронтенд — на моках с этими типами, бэкенд — реализуя те же формы ответов. Порядок работы — в FUNCTIONAL_SPEC §5.

## Документы
| Файл | Область | Модуль BE |
|---|---|---|
| [01-identity.md](01-identity.md) | Вход, аккаунт, сессии, организации, филиалы, участники, приглашения, права | `identity` |
| [02-reference.md](02-reference.md) | Справочники: категории, единицы, зоны, типы документов | `reference`, `shared` |
| [03-catalog.md](03-catalog.md) | Каталог и поставщики со стороны кафе | `catalog`, `supplier`, `delivery` |
| [04-procurement.md](04-procurement.md) | Потребность, ограничения, расчёт, оформление, запросы, отметки, история, повтор | `procurement`, `optimization` |
| [05-relationships.md](05-relationships.md) | Мои поставщики, личные условия, личные прайсы | `relationships`, `catalog` |
| [06-supplier.md](06-supplier.md) | Кабинет поставщика: профиль, верификация, предложения, импорт, доставка, документы | `identity`, `supplier`, `catalog`, `delivery` |
| [07-files.md](07-files.md) | Загрузка и скачивание файлов | `files` |
| [08-admin.md](08-admin.md) | Служебный интерфейс оператора | все модули |
| [09-reports.md](09-reports.md) | Отчёты аналитика (P1) | `procurement` |

Статус эндпоинта в таблицах:
- **есть** — реализован и покрыт тестами;
- **изменение** — реализован, но контракт его меняет;
- **план** — ещё не реализован.

## Общие правила

### Транспорт
- Базовый путь `/api`. Браузер ходит на свой же origin, Nuxt проксирует `/api/**` на бэкенд. Версии в пути пока нет: ломающие изменения согласуются через этот документ.
- Формат — JSON в UTF-8, поля в `camelCase`. Загрузка файлов — `multipart/form-data`.
- Аутентификация — серверная сессия в cookie `OPTIBUY_SESSION` (HttpOnly). Фронтенд токены не хранит.
- **CSRF.** Каждый `POST`/`PUT`/`PATCH`/`DELETE` отправляет заголовок `X-XSRF-TOKEN` со значением cookie `XSRF-TOKEN`. Если cookie нет — сначала `GET /api/auth/csrf`. После входа токен меняется, его нужно перечитать. Всё это уже делает `useApi`.
- **Язык.** Заголовок `Accept-Language: ru` или `kk`. Влияет на локализованные поля ответа и тексты `detail` в ошибках. Если заголовок не выбирает поддерживаемый язык — язык профиля, затем `ru`. Язык профиля появится вместе с полем `locale` в аккаунте. Английский не выбирается; исключение — `title` в ошибках, см. раздел «Ошибки».

### Типы данных
```ts
type Uuid = string                 // UUIDv7
type Instant = string              // ISO 8601 UTC: "2026-11-03T09:15:00Z"
type LocalDate = string            // "2026-11-05"
type Decimal = string              // десятичное число строкой: "20", "1.5", "7200.00"

/** Деньги. Неизвестная сумма — null, а НЕ { amount: "0.00" }. */
type Money = { amount: Decimal; currency: 'KZT' }

/** Единицы количества. Пересчёт L↔ML и KG↔G допустим; L↔KG — никогда (§8.4). */
type MeasureUnit = 'L' | 'ML' | 'KG' | 'G' | 'PCS' | 'BUNCH' | 'BUNDLE'
type Quantity = { value: Decimal; unit: MeasureUnit }

/** Вид фасовки (D-16). */
type PackKind = 'PIECE' | 'PACK' | 'BOX' | 'CRATE' | 'BAG' | 'BOTTLE' | 'CAN' | 'JAR' | 'BUNCH' | 'BUNDLE'

/**
 * Фасовка: «ящик 6 × 1 л» → { kind: 'CRATE', innerCount: 6, content: { value: '1', unit: 'L' } }.
 * «мешок 25 кг» → { kind: 'BAG', innerCount: 1, content: { value: '25', unit: 'KG' } }.
 * Полный объём упаковки = innerCount × content.
 */
type PackSpec = { kind: PackKind; innerCount: number; content: Quantity; label: string | null }

/** Цена всегда с единицей: за упаковку или за единицу измерения. Неизвестная цена — amount: null. */
type Price = { amount: Money | null; per: 'PACK' | MeasureUnit }

/** Текст на двух языках. В ответах для чтения приходит уже выбранная по Accept-Language строка. */
type LocalizedText = { ru: string; kk: string | null }

/** Источник сведений (§7.3, O-01). */
type DataSource = {
  kind: 'SUPPLIER' | 'OPERATOR' | 'IMPORT' | 'CAFE_PRIVATE' | 'USER_MARK' | 'DEMO'
  label: string | null            // например, «Прайс поставщика от 01.11.2026»
  url: string | null
}

type Page<T> = { items: T[]; page: number; size: number; totalElements: number; totalPages: number }

type UserRef = { id: Uuid; displayName: string }
```

- **Перечисления** в API пишутся в `UPPER_SNAKE`. Фронтенд хранит словарь подписей и тонов в `app/utils/status.ts`, ключи совпадают со значениями API. Логические имена из контракта §7 (`draft`, `confirmed_by_user`…) соответствуют `DRAFT`, `CONFIRMED_BY_USER`…
- **Неизвестное — это `null` или `UNKNOWN`**, никогда не `0`, `true` или пустая строка. Фронтенд показывает такие значения через `OPrice` и `ODataStatus`.
- **Демоданные** в любом объекте каталога помечаются `isDemo: true`.

### Пагинация и сортировка
`?page=0&size=20&sort=field,asc`. Размер — до 100, по умолчанию 20. Сортировать можно только по полям из таблицы эндпоинта, иначе `400 INVALID_SORT`. Ответ — `Page<T>`.

### Параллельные изменения
У изменяемых объектов есть поле `version: number`. `PATCH`/`PUT` передают в теле последний полученный `version`. Если объект уже изменили, сервер отвечает `409 CONCURRENT_MODIFICATION` — фронтенд перечитывает объект и предлагает повторить.

### Идемпотентность
Операции, которые нельзя выполнить дважды (оформление закупки, публикация импорта), требуют заголовок `Idempotency-Key: <uuid>`. Ключ генерирует фронтенд один раз на попытку:
- повтор с тем же ключом и тем же телом возвращает тот же ответ;
- с тем же ключом и другим телом — `422 IDEMPOTENCY_KEY_REUSED`.

### Доступ
- Данные организации всегда лежат под `/api/organizations/{orgId}/…`. Сервер проверяет, что текущий пользователь — участник `orgId` с нужным правом.
- **Чужой или несуществующий объект → `404 NOT_FOUND`**: существование чужих данных не раскрывается. **Участник без права → `403 ACCESS_DENIED`**.
- Права пользователя в каждой организации приходят в `GET /api/auth/me` (`memberships[].permissions`). По ним фронтенд прячет недоступные действия. Это только удобство, проверка всё равно на сервере.

### Ошибки
RFC 9457 `application/problem+json`:
```ts
type Problem = {
  status: number
  title: string
  detail: string          // для человека, на языке Accept-Language; не парсить
  instance: string
  code: string            // стабильный UPPER_SNAKE — по нему ветвится фронтенд
  errors?: { field: string; message: string }[]   // для VALIDATION_FAILED
  [extra: string]: unknown                         // доп. поля конкретного кода, описаны в модулях
}
```

Общие коды:

| `code` | HTTP | Когда |
|---|---|---|
| `VALIDATION_FAILED` | 400 | Поля не прошли проверку; заполнен `errors[]` (`field` — путь, например `items[2].quantity.value`) |
| `MALFORMED_REQUEST` | 400 | Тело не JSON, неверный тип или значение перечисления |
| `INVALID_SORT` | 400 | Недопустимое поле сортировки |
| `UNAUTHENTICATED` | 401 | Нужен вход |
| `ACCESS_DENIED` | 403 | Нет права |
| `CSRF_INVALID` | 403 | Нет или неверный CSRF-токен |
| `NOT_FOUND` | 404 | Нет объекта или он чужой |
| `CONCURRENT_MODIFICATION` | 409 | Устаревший `version` |
| `CONFLICT` | 409 | Нарушено ограничение данных без отдельного кода |
| `PAYLOAD_TOO_LARGE` | 413 | Файл или тело больше лимита |
| `UNSUPPORTED_MEDIA_TYPE` | 415 | Неверный тип содержимого или файла |
| `IDEMPOTENCY_KEY_REUSED` | 422 | Тот же ключ с другим телом |
| `RATE_LIMITED` | 429 | Слишком часто; заголовок `Retry-After` в секундах |
| `INTERNAL_ERROR` | 500 | Непредвиденная ошибка |

Коды модулей перечислены в их документах. Код, однажды выпущенный, не меняет смысл. `null` в дополнительных полях кода не приходит.

Ошибка содержит `Content-Language` (язык, на котором реально пришёл `detail`: при отсутствии перевода на казахский это `ru`) и `Vary: Accept-Language`. `errors[].message` выбирается так же, для каждого поля отдельно. `title` — стандартная английская фраза HTTP, он не переводится и не предназначен для показа. Казахские тексты сейчас — черновик без утверждения (`K-2`).

## Моки
- Моки возвращают ровно эти типы. Списки — в виде `Page<T>`, ошибки — в виде `Problem`.
- Демонстрационные записи в моках помечены `isDemo: true`. Цены в моках не выдаются за реальные рыночные.
- Каждый мок покрывает и «трудные» состояния: неизвестную цену, неизвестную доставку, `PARTIAL`, `NO_FEASIBLE_OPTION`, пустые списки, 403 и 404.

## История версий
| Версия | Дата | Изменение |
|---|---|---|
| 0.1 | 2026-11-03 | Первая версия всех контрактов P0 и черновики P1 |
| 0.1 | 2026-11-05 | Уточнено: `null` в дополнительных полях кода не приходит (`B0-03`) |
| 0.1 | 2026-11-05 | Уточнён порядок выбора языка, добавлены `Content-Language` и `Vary` (`B0-04`) |
