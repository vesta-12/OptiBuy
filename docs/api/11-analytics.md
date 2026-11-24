# 11 · Статистика: поставщик, итоги года кафе, анонимная аналитика продукта, оценка

Модуль BE: `analytics` (новый). Решение: `D-40`. Экраны FE: `/supplier/analytics` (поставщик), `/purchases/insights` (кафе, «Итоги»), карточка оценки после оформления, переключатель «Анонимная статистика» в аккаунте.

Три вида данных, и правила у них разные:

| Данные | Кто видит | Связь с аккаунтом |
|---|---|---|
| Статистика поставщика | поставщик — только агрегаты по себе | считается на сервере по действиям кафе; **кафе поставщику не называются** (§10) |
| Итоги кафе | сама организация-кафе | обычные данные организации |
| Аналитика продукта и оценки | только команда OptiBuy (база, позже — служебный отчёт) | **псевдоним** `analytics_subject`, без id пользователя, организации, IP |

## Статистика поставщика
Пути: `/api/organizations/{supplierOrgId}/supplier/analytics`. Право `SUPPLIER_DATA_READ`; организация-кафе — `404`.

```ts
type AnalyticsPeriod = { from: LocalDate; to: LocalDate }          // включительно, по Алматы; не длиннее 366 дней

/** Число кафе; null — меньше порога 3 (k-анонимность: по маленьким числам нельзя узнать конкретное кафе). */
type CafeCount = number | null

type SupplierAnalytics = {
  period: AnalyticsPeriod
  funnel: {
    profileViews: number          // просмотры страницы поставщика кафе (одно кафе — не чаще 1 раза в день)
    offerViews: number            // показы его предложений на странице товара (одно кафе × предложение — 1 раз в день)
    cartAdds: number              // добавления его предложений в корзину
    orders: number                // запросы (SubOrder), оформленные кафе к этому поставщику
    confirmedOrders: number       // из них кафе отметило «Подтверждено» (CONFIRMED_BY_USER)
  }
  cafes: {
    viewed: CafeCount             // разных кафе, открывших профиль или увидевших предложение
    ordered: CafeCount            // разных кафе, оформивших запрос
    new: CafeCount                // впервые оформили запрос этому поставщику в периоде
    returning: CafeCount          // оформляли и раньше периода
  }
  revenueKnown: Money             // сумма известных строк запросов периода (неизвестные цены не входят)
  averageOrderKnown: Money | null // revenueKnown / orders с известной суммой; null — таких нет
  daily: { date: LocalDate; profileViews: number; offerViews: number; cartAdds: number; orders: number }[]
  topOffers: { offerId: Uuid; name: string; brand: string | null; orders: number; quantity: Decimal; saleUnitName: string;
               revenueKnown: Money }[]                              // до 10, по числу запросов
  pairs: { a: { offerId: Uuid; name: string }; b: { offerId: Uuid; name: string }; together: number }[]
                                  // до 10: два его предложения в одном запросе; показываются при together ≥ 3
  updatedAt: Instant              // когда пересчитаны агрегаты (не чаще раза в 15 минут)
}
```
| Метод и путь | Тело → ответ | Право |
|---|---|---|
| `GET …/supplier/analytics?from=&to=` | → `SupplierAnalytics`; без параметров — последние 30 дней | `SUPPLIER_DATA_READ` |

- `from > to`, период длиннее 366 дней — `400 VALIDATION_FAILED`.
- Просмотры и добавления считает **сервер**, когда кафе (не поставщик, не оператор) читает `GET …/catalog/suppliers/{id}`, `GET …/catalog/products/{id}/offers` и кладёт строку в корзину. Счётчики пишутся в дневные агрегаты; чтение каталога не замедляется заметно (одна запись `on conflict do nothing` на кафе × объект × день).
- Демо-поставщики (`isDemo`) статистику копят так же.

## Итоги года кафе
Пути: `/api/organizations/{cafeOrgId}/insights`. Только кафе.

```ts
type ActivityArea = 'CATALOG' | 'PRODUCT' | 'SUPPLIERS' | 'CART' | 'CHECKOUT' | 'PURCHASES' | 'SOURCING'

type CafeYearInsights = {
  year: number
  purchases: number                       // оформленных закупок
  subOrders: number                       // запросов поставщикам
  suppliersUsed: number                   // разных поставщиков
  spentKnown: Money                       // известная сумма товаров и доставки
  medianPurchaseMinutes: number | null    // от первой строки корзины до оформления, медиана; null — нет данных
  activeMinutes: number                   // время на экранах закупки (сумма активного времени, см. activity)
  activeMinutesByArea: { area: ActivityArea; minutes: number }[]
  averageActiveMinutesPerPurchase: number | null
  topProducts: { productId: Uuid | null; name: string; brand: string | null; times: number }[]   // до 10, по числу закупок
  topSuppliers: { supplierId: Uuid; name: string; subOrders: number; spentKnown: Money }[]       // до 5
  byMonth: { month: number; purchases: number; spentKnown: Money }[]                             // 12 элементов
  pickupShare: number | null              // доля запросов с самовывозом (D-38), 0…1
}
```
| Метод и путь | Тело → ответ | Право |
|---|---|---|
| `GET …/insights?year=` | → `CafeYearInsights`; без `year` — последний открытый год (см. ниже) | `PURCHASES_READ` |
| `POST …/insights/activity` | `{seconds: Partial<Record<ActivityArea, number>>}` → `204` | `PURCHASES_READ` |

- `activity` присылает фронтенд пачкой (см. «Сбор на клиенте»): активное время (вкладка видима, были действия за последние 60 с) по областям экрана с прошлой отправки. Каждое значение — целое 0…3600, иначе `400`. Сервер суммирует по организации, пользователю и дню (Алматы) и не принимает больше 16 часов в день на пользователя (лишнее отбрасывается молча).
- Итоги открываются к концу года (D-40): текущий год — с 1 декабря по Алматы (`optibuy.analytics.year-opens`, `ANALYTICS_YEAR_OPENS`, `MM-dd`), прошлые годы — всегда. Год, который ещё не открыт (текущий до 1 декабря, любой будущий), — `409 INSIGHTS_NOT_READY` с полем `availableFrom` (дата `YYYY-MM-DD`). Без `year` сервер отдаёт текущий год с 1 декабря, а до этого — прошлый.
- Время закупки считается сервером: строка корзины хранит `added_at`, при оформлении в закупке сохраняется `cart_started_at` (самая ранняя строка). У закупок до `D-40` — `null`.

## Аналитика продукта (только для команды)
```ts
type AnalyticsEventName = 'PAGE_VIEW' | 'FUNNEL_STEP' | 'ACTION' | 'TIMING' | 'CLIENT_ERROR'
type FunnelStep = 'CATALOG_SEARCH' | 'PRODUCT_OPEN' | 'ADD_TO_CART' | 'CART_OPEN' | 'CHECKOUT_OPEN' | 'PLAN_CHOSEN'
                | 'CHECKOUT_DONE' | 'REQUEST_OPENED' | 'REQUEST_MARKED' | 'SOURCING_SEARCH' | 'SOURCING_WRITE'
type AnalyticsEvent = {
  name: AnalyticsEventName
  at: Instant                    // время на клиенте; сервер округляет до минуты
  page: string                   // шаблон маршрута без id: '/catalog/[product-id]'; ≤ 100 символов, только [a-z0-9/_\[\]-]; сегмент из одних цифр или в виде UUID — событие отбрасывается
  role: 'CAFE' | 'SUPPLIER' | 'OPERATOR' | 'GUEST'
  step?: FunnelStep              // FUNNEL_STEP
  key?: string                   // ACTION/TIMING/CLIENT_ERROR: [A-Z0-9_]{1,40}, например 'PLAN_RECALCULATE', 'API_409'
  durationMs?: number            // PAGE_VIEW (активное время на странице), TIMING; 0…3 600 000
  value?: number                 // число без смысла персональных данных (позиций в корзине и т. п.); 0…1 000 000
}
type AppRating = 'BAD' | 'OK' | 'GOOD'
```
| Метод и путь | Тело → ответ | Право |
|---|---|---|
| `POST /api/analytics/batch` | `{events: AnalyticsEvent[]}` (1…500) → `202 {accepted: number; rejected: number}` | вошедший пользователь |
| `POST /api/analytics/rating` | `{rating: AppRating, comment?: string, context: 'CHECKOUT'}` → `204` | вошедший пользователь |

- **Псевдоним.** При первой отправке сервер создаёт `analytics_subject` (случайный id) и запись `analytics_subject_key(key, subject_id)`, где `key = HMAC-SHA256(ANALYTICS_SUBJECT_SECRET, userId)`. События и оценки хранятся только с `subject_id`: без id пользователя, организации, филиала, IP и User-Agent. Так события одного человека группируются (и на разных устройствах), а по базе без секрета нельзя узнать, чьи они. Это **псевдонимизация**, не полная анонимность: владелец секрета, зная id пользователя, может найти его псевдоним. Секрет — только в окружении сервера.
- Журнал запросов для этих маршрутов не пишет id пользователя.
- Схема строгая, свободного текста в событиях нет. Неверное событие (неизвестное имя или шаг, `page`/`key` не по шаблону, число вне диапазона, лишние поля) **отбрасывается само по себе**, остальные принимаются: ответ `202 {accepted: number, rejected: number}`. Вся пачка отклоняется `400 VALIDATION_FAILED` только если `events` не массив, пуст или длиннее 500.
- `comment` у оценки — до 1000 символов, обрезается по краям; фронтенд предупреждает «не пишите личные данные».
- Лимит: 30 пачек и 20 оценок в час на псевдоним (`429 RATE_LIMITED`).
- Не задан секрет псевдонимов `ANALYTICS_SUBJECT_SECRET` — оба маршрута отвечают `503 ANALYTICS_UNAVAILABLE`, ничего не сохраняется; фронтенд перестаёт отправлять до перезагрузки страницы.
- Хранение: события — 400 дней, оценки — 400 дней, затем удаляются.
- **Отказ.** В аккаунте переключатель «Анонимная статистика для улучшения OptiBuy» (по умолчанию включён). Выключенный — фронтенд не копит и не отправляет события и не предлагает оценку. Итоги кафе и статистика поставщика от него не зависят (это данные организаций, а не аналитика продукта).

## Сбор на клиенте
- События копятся в **`localStorage`** (ключ `optibuy-analytics-queue`), не в cookie: cookie уходит с каждым запросом к серверу и именно увеличивает нагрузку; кроме того, в cookie помещается около 4 КБ. Очередь — не больше 1000 событий (старые вытесняются).
- Отправка пачкой: когда накопилось 100 событий, раз в 10 минут, при уходе со страницы (`visibilitychange → hidden`, `fetch` с `keepalive`). Ошибка отправки — события остаются в очереди (кроме `400`). Выход из аккаунта — очередь отправляется и очищается.
- Активное время для итогов кафе копится так же (`optibuy-activity`) и уходит в `POST …/insights/activity` раз в 10 минут и при уходе со страницы.
- Оценка: после оформления закупки на странице закупки — карточка «Как вам оформление заказа?» с тремя кнопками «Плохо / Средне / Хорошо» и «Не сейчас». «Плохо» раскрывает поле «Что не понравилось?» (необязательно). Не чаще одного раза в 14 дней на устройство и никогда повторно для той же закупки.
