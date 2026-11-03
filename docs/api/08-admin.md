# 08 · Служебный интерфейс оператора

Модули BE: все, через служебные сервисы. Функции: F-OPS-*. Истории: `O-01`, `O-02`. Решения: `D-07`, `D-11`, `D-14`.

Пути `/api/admin/**`. Доступ — только у пользователя со служебной ролью `OPERATOR` или `PLATFORM_ADMIN` (`Me.staffRole`). Остальные получают `404`: служебные пути не раскрываются. Каждое изменение пишется в журнал служебных действий.

**Приватность (§10):** служебный API в MVP **не возвращает** личные прайсы, условия, корзины и закупки кафе. Доступ оператора к ним — отдельное решение команды.

| Метод и путь | Назначение | Роль | Функция |
|---|---|---|---|
| `GET/POST/PATCH /api/admin/categories[/{id}]` | Категории, характеристики (`AttributeDef`), названия ru/kk | `OPERATOR` | F-OPS-01, F-REF-01 |
| `PUT /api/admin/categories/{id}/required-documents` | Обязательные документы категории (`D-08`) | `OPERATOR` | F-REF-04 |
| `GET/POST/PATCH /api/admin/delivery-zones[/{id}]` | Зоны Алматы | `OPERATOR` | F-REF-03 |
| `GET/POST/PATCH /api/admin/document-types[/{id}]` | Типы документов | `OPERATOR` | F-REF-04 |
| `GET/POST/PATCH /api/admin/products[/{id}]` | Товары каталога, синонимы ru/kk, `isDemo` | `OPERATOR` | F-OPS-01 |
| `POST /api/admin/products/{id}/merge` | `{intoProductId}` — объединение дублей. Ссылки предложений переносятся, происхождение сохраняется, снимки истории не меняются | `OPERATOR` | F-OPS-04 |
| `GET/POST/PATCH /api/admin/suppliers[/{id}]` | Профили поставщиков без регистрации: реквизиты, контакты, условия, источник (`managed: false`) | `OPERATOR` | F-OPS-01 |
| `…/api/admin/suppliers/{id}/offers`, `…/price-imports`, `…/delivery-terms` | То же, что в [06](06-supplier.md), от имени незарегистрированного профиля | `OPERATOR` | F-OPS-05 |
| `GET /api/admin/verification-requests?status=PENDING&kind=` | Очередь заявок на верификацию и на управление профилем | `OPERATOR` | F-OPS-02 |
| `POST /api/admin/verification-requests/{id}/decision` | `{decision: 'APPROVE' \| 'REJECT', reason}` | `OPERATOR` | F-OPS-02 |
| `GET /api/admin/documents?verification=NOT_CHECKED` | Документы на проверку | `OPERATOR` | F-OPS-03 |
| `POST /api/admin/documents/{id}/verification` | `{result: 'VERIFIED' \| 'REJECTED', registry, comment}` — ручная проверка по государственному реестру (`D-11`) | `OPERATOR` | F-OPS-03 |
| `GET /api/admin/matches?status=NEEDS_CONFIRMATION` | Очередь сопоставлений: предложение и кандидаты-товары | `OPERATOR` | F-OPS-04 |
| `POST /api/admin/matches/{offerId}` | `{productId \| null, status: MatchStatus, differences}` | `OPERATOR` | F-OPS-04 |
| `GET /api/admin/audit-log?actor=&entity=&from=&to=` | Журнал служебных действий | `PLATFORM_ADMIN` | F-OPS-06 |
| `GET/POST/DELETE /api/admin/staff[/{userId}]` | Назначение служебных ролей | `PLATFORM_ADMIN` | F-OPS-06 |
| `GET /api/admin/suppliers/{id}/data-quality` | Служебный показатель качества данных | `OPERATOR` | F-OPS-07 — ждёт решения `K-1` |

Типы ответов повторяют типы из [02](02-reference.md), [03](03-catalog.md) и [06](06-supplier.md); дополнительно в них есть служебные поля `createdBy`, `updatedBy` и `source`. Подробная схема служебного интерфейса уточняется, когда начнётся его разработка: он нужен на этапах 1 и 3.
