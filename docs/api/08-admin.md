# 08 · Служебный интерфейс оператора

Модули BE: служебные сервисы модулей `reference`, `catalog`, `supplier`, `delivery`; роли и журнал — новый нижний модуль `staff`. Функции: F-OPS-*, F-REF-*. Истории: `O-01`, `O-02`, `U-05`. Решения: `D-07`, `D-11`, `D-14`, `D-20`. Задачи бэкенда: `B1-11`, `B1-12`, `B1-13`, `B1-14`, `B1-15`, `B1-18`.

Подробно описан этап 1: служебные роли, журнал, справочники, товары, профили поставщиков без регистрации и их предложения, импорт, условия доставки. Очереди этапа 3 — в конце, кратко.

## Доступ
Пути — `/api/admin/**`. Роль служебная и не связана с членством в организации; тип `StaffRole` и текущая роль `Me.staffRole` описаны в [01](01-identity.md).

| Роль | Что может |
|---|---|
| `OPERATOR` | Справочники, товары, профили поставщиков без регистрации и их данные |
| `PLATFORM_ADMIN` | Всё, что `OPERATOR`, а также служебные роли и журнал |

- Пользователь без служебной роли, **включая `OWNER` любой организации**, получает `404 NOT_FOUND` на любой путь `/api/admin/**`, в том числе на несуществующий: служебные пути не раскрываются. Без входа — `401 UNAUTHENTICATED`.
- `OPERATOR` на путях `PLATFORM_ADMIN` получает `403 ACCESS_DENIED`: он служебный пользователь и о существовании путей знает.
- Первый `PLATFORM_ADMIN` назначается переменной окружения при запуске, и только пока служебных пользователей нет (`B1-11`). Назначение пишется в журнал без действующего лица: у записи `actor: null`, у `StaffMember` `grantedBy: null`.

**Приватность (§10).** Служебный API **не возвращает** личные прайсы, условия, корзины и закупки кафе. Доступ оператора к ним — отдельное решение команды.

## Общие правила
```ts
/** Служебные поля каждого изменяемого объекта. */
type AdminRecord = {
  version: number                 // PATCH передаёт его; устаревший → 409 CONCURRENT_MODIFICATION
  archived: boolean
  createdAt: Instant
  updatedAt: Instant
  createdBy: UserRef | null       // null — создано миграцией или импортом без пользователя
  updatedBy: UserRef | null
}

/** Сущности, на которые ссылаются другие данные; архивную нельзя выбрать для нового (ARCHIVED_REFERENCE). */
type ReferenceEntity = 'CATEGORY' | 'DELIVERY_ZONE' | 'DOCUMENT_TYPE' | 'PRODUCT' | 'SUPPLIER_PROFILE'
```
- **Названия — полный `LocalizedText`**: `ru` обязателен, `kk` может быть `null`. Это не строка, выбранная по `Accept-Language`, как в публичном API.
- **Списки** — `Page<T>`: `q` (поиск по названиям на ru и kk), `archived` (по умолчанию `false`: только действующие; `true`: только архивные), `page`, `size`, `sort` из списка в строке эндпоинта, иначе `400 INVALID_SORT`.
- **`PATCH`** — частичное изменение: не переданное поле не меняется, `null` очищает поле, допускающее `null`. `LocalizedText` и массивы заменяются целиком. Обязательное поле `version`.
- **Удаления нет.** Справочные данные (категории, зоны, типы документов, товары, профили поставщиков) только архивируются: `POST …/{id}/archive` и `POST …/{id}/restore`, без тела, ответ — объект. Повтор того же действия возвращает `200` с текущим состоянием и не пишет нового события в журнал.
- **Архивная запись остаётся в истории и снимках**, скрыта из публичного чтения и не выбирается для нового: выбор архивной категории, зоны, типа документа, товара или профиля в любом запросе (в том числе в [01](01-identity.md), [06](06-supplier.md)) → `409 ARCHIVED_REFERENCE` с полем `entity`.
- **Служебные роли** снимаются через `DELETE /api/admin/staff/{userId}`: это назначение, а не данные.
- **Журнал.** Каждое изменение через служебный API пишет запись журнала в той же транзакции; откат изменения откатывает и запись. Повторное действие, ничего не менявшее, записи не создаёт.

### Журнал служебных действий
```ts
type AuditEntityType =
  | 'STAFF' | 'CATEGORY' | 'DELIVERY_ZONE' | 'DOCUMENT_TYPE' | 'PRODUCT'
  | 'SUPPLIER_PROFILE' | 'OFFER' | 'PRICE_IMPORT' | 'DELIVERY_TERMS'

/** Код действия: <ОБЪЕКТ>_<ГЛАГОЛ>, объект — значение AuditEntityType. Полный перечень — в таблице ниже. */
type AuditAction =
  | 'CATEGORY_CREATED' | 'CATEGORY_UPDATED' | 'CATEGORY_ARCHIVED' | 'CATEGORY_RESTORED' | 'CATEGORY_REQUIRED_DOCUMENTS_REPLACED'
  | 'DELIVERY_ZONE_CREATED' | 'DELIVERY_ZONE_UPDATED' | 'DELIVERY_ZONE_ARCHIVED' | 'DELIVERY_ZONE_RESTORED'
  | 'DOCUMENT_TYPE_CREATED' | 'DOCUMENT_TYPE_UPDATED' | 'DOCUMENT_TYPE_ARCHIVED' | 'DOCUMENT_TYPE_RESTORED'
  | 'PRODUCT_CREATED' | 'PRODUCT_UPDATED' | 'PRODUCT_ARCHIVED' | 'PRODUCT_RESTORED' | 'PRODUCT_VERIFIED' | 'PRODUCT_MERGED'
  | 'SUPPLIER_PROFILE_CREATED' | 'SUPPLIER_PROFILE_UPDATED' | 'SUPPLIER_PROFILE_ARCHIVED' | 'SUPPLIER_PROFILE_RESTORED'
  | 'OFFER_CREATED' | 'OFFER_UPDATED' | 'OFFER_PUBLISHED' | 'OFFER_ARCHIVED' | 'OFFER_ACTUALITY_CONFIRMED'
  | 'PRICE_IMPORT_CREATED' | 'PRICE_IMPORT_MAPPING_CHANGED' | 'PRICE_IMPORT_ROW_UPDATED'
  | 'PRICE_IMPORT_ROWS_BULK_UPDATED' | 'PRICE_IMPORT_PUBLISHED' | 'PRICE_IMPORT_CANCELLED'
  | 'DELIVERY_TERMS_REPLACED'
  | 'STAFF_ROLE_GRANTED' | 'STAFF_ROLE_CHANGED' | 'STAFF_ROLE_REVOKED'

type AuditValue = string | number | boolean | null | AuditValue[] | { [key: string]: AuditValue }

/**
 * Одно изменённое поле. Значения личных и контактных полей (телефоны, e-mail, контактные лица
 * поставщиков) НЕ хранятся: вместо них redacted: true, без before и after.
 */
type AuditChange =
  | { redacted: false; field: string; before: AuditValue; after: AuditValue }   // field: "name.kk", "archived"; при создании before = null
  | { redacted: true; field: string }

type AuditEntry = {
  id: Uuid
  at: Instant
  actor: UserRef | null                        // null — система при запуске: только первое назначение PLATFORM_ADMIN переменной окружения
  action: AuditAction
  entity: { type: AuditEntityType; id: Uuid }  // для DELIVERY_TERMS — id профиля поставщика
  changes: AuditChange[]
}
```
Код действия строится как `<ОБЪЕКТ>_<ГЛАГОЛ>`, объект — имя из `AuditEntityType` (`DELIVERY_ZONE_ARCHIVED`, не `ZONE_ARCHIVED`). В таблице все действия; тип `AuditAction` их перечисляет:

| Объект | Действия |
|---|---|
| `CATEGORY`, `DELIVERY_ZONE`, `DOCUMENT_TYPE`, `PRODUCT`, `SUPPLIER_PROFILE` | `_CREATED`, `_UPDATED`, `_ARCHIVED`, `_RESTORED` |
| `OFFER` | `OFFER_CREATED`, `OFFER_UPDATED`, `OFFER_ARCHIVED` (восстановления предложения нет) |
| `CATEGORY` | `CATEGORY_REQUIRED_DOCUMENTS_REPLACED` |
| `PRODUCT` | `PRODUCT_VERIFIED`, `PRODUCT_MERGED` (запись на исходном товаре; `changes` содержит `mergedIntoProductId` и число перенесённых предложений) |
| `OFFER` | `OFFER_PUBLISHED`, `OFFER_ACTUALITY_CONFIRMED` |
| `PRICE_IMPORT` | `PRICE_IMPORT_CREATED`, `PRICE_IMPORT_MAPPING_CHANGED`, `PRICE_IMPORT_ROW_UPDATED`, `PRICE_IMPORT_ROWS_BULK_UPDATED`, `PRICE_IMPORT_PUBLISHED`, `PRICE_IMPORT_CANCELLED` |
| `DELIVERY_TERMS` | `DELIVERY_TERMS_REPLACED` |
| `STAFF` | `STAFF_ROLE_GRANTED`, `STAFF_ROLE_CHANGED`, `STAFF_ROLE_REVOKED` |

Запись журнала не изменяется и не удаляется. В `changes` попадает только поле, значение которого действительно изменилось (`before` не равно `after`): неизменившееся поле, например `name.kk` со значением `null` до и после, не перечисляется. При создании `before = null`, а поле, оставшееся `null`, не перечисляется тоже.

## Служебные роли и журнал (`B1-11`)
```ts
type StaffMember = {
  user: UserRef
  role: StaffRole
  grantedAt: Instant
  grantedBy: UserRef | null        // null — назначен переменной окружения при запуске
  version: number
}
```
| Метод и путь | Тело → ответ | Роль | Статус | Функция |
|---|---|---|---|---|
| `GET /api/admin/staff` | `role`, `page`, `size`, `sort=grantedAt\|role` (по умолчанию `grantedAt,asc`) → `Page<StaffMember>` | `PLATFORM_ADMIN` | план | F-OPS-06 |
| `POST /api/admin/staff` | `{userId, role}` → `201 StaffMember` | `PLATFORM_ADMIN` | план | F-OPS-06 |
| `PATCH /api/admin/staff/{userId}` | `{role, version}` → `StaffMember` | `PLATFORM_ADMIN` | план | F-OPS-06 |
| `DELETE /api/admin/staff/{userId}` | → `204` | `PLATFORM_ADMIN` | план | F-OPS-06 |
| `GET /api/admin/audit-log` | `actor` (id пользователя), `entityType`, `entityId`, `from`, `to` (`Instant`), `page`, `size`, `sort=at` (по умолчанию `at,desc`) → `Page<AuditEntry>` | `PLATFORM_ADMIN` | план | F-OPS-06 |

Правила:
- Служебная роль привязана к существующему пользователю. Неизвестный `userId` → `404 NOT_FOUND`; пользователь уже служебный → `409 CONFLICT`.
- Снять или понизить последнего `PLATFORM_ADMIN` нельзя: `409 LAST_PLATFORM_ADMIN`. Проверка нужна при одновременных запросах: два администратора не могут снять друг друга одновременно.
- Свою роль менять нельзя ни `PATCH`, ни `DELETE`: `409 SELF_ROLE_CHANGE`. Передать права можно, назначив другого администратора.
- Сессии снятого сотрудника перестают открывать `/api/admin/**` сразу: роль проверяется на каждом запросе.

## Категории (`B1-12`)
```ts
type AdminAttributeDef = {
  key: string                      // неизменяем после создания; "fat_percent"
  name: LocalizedText
  type: 'TEXT' | 'NUMBER' | 'ENUM' | 'BOOLEAN'
  unit: string | null
  options: { value: string; label: LocalizedText }[] | null   // для ENUM
  filterable: boolean
  matchRelevant: boolean           // различие по этому атрибуту = не точное совпадение (C-08)
}
type AdminCategory = AdminRecord & {
  id: Uuid
  parentId: Uuid | null
  name: LocalizedText
  slug: string
  sortOrder: number
  attributeDefs: AdminAttributeDef[]
  requiredDocuments: RequiredDocument[]    // D-08
}
type CategoryInput = {
  parentId?: Uuid | null
  name: LocalizedText
  slug: string
  sortOrder?: number
  attributeDefs?: AdminAttributeDef[]
}
```
| Метод и путь | Тело → ответ | Роль | Статус | Функция |
|---|---|---|---|---|
| `GET /api/admin/categories` | `q`, `parentId`, `archived`, `page`, `size`, `sort=sortOrder\|name\|updatedAt` (по умолчанию `sortOrder,asc`) → `Page<AdminCategory>` | `OPERATOR` | план | F-OPS-01, F-REF-01 |
| `POST /api/admin/categories` | `CategoryInput` → `201 AdminCategory` | `OPERATOR` | план | F-OPS-01, F-REF-01 |
| `GET /api/admin/categories/{id}` | → `AdminCategory` | `OPERATOR` | план | F-REF-01 |
| `PATCH /api/admin/categories/{id}` | частичный `CategoryInput` + `version` → `AdminCategory` | `OPERATOR` | план | F-REF-01 |
| `POST /api/admin/categories/{id}/archive` | → `AdminCategory` | `OPERATOR` | план | F-REF-01 |
| `POST /api/admin/categories/{id}/restore` | → `AdminCategory` | `OPERATOR` | план | F-REF-01 |
| `PUT /api/admin/categories/{id}/required-documents` | `{documents: RequiredDocument[], version}` (`version` категории) → `AdminCategory` | `OPERATOR` | план | F-REF-04 |

Правила:
- `slug` уникален (`409 CONFLICT`). `parentId` не создаёт цикл и не указывает на архивную категорию (`409 ARCHIVED_REFERENCE`).
- Архивировать категорию с действующими дочерними нельзя: `409 CONFLICT`, сначала архивируются дочерние. Товары архивной категории остаются в каталоге; новый товар в неё не добавить.
- Ключ `AdminAttributeDef.key` не меняется. Убрать определение, значения которого уже есть у товаров, нельзя: `409 CONFLICT`.
- `PUT …/required-documents` заменяет список целиком и увеличивает `version` категории. `documentType` — `code` типа документа; неизвестный → `400 VALIDATION_FAILED`, архивный → `409 ARCHIVED_REFERENCE`.

## Зоны доставки (`B1-12`)
```ts
type AdminDeliveryZone = AdminRecord & {
  id: Uuid
  city: 'ALMATY'
  name: LocalizedText
  description: LocalizedText | null
  sortOrder: number
}
type DeliveryZoneInput = { name: LocalizedText; description?: LocalizedText | null; sortOrder?: number }
```
| Метод и путь | Тело → ответ | Роль | Статус | Функция |
|---|---|---|---|---|
| `GET /api/admin/delivery-zones` | `q`, `archived`, `page`, `size`, `sort=sortOrder\|name\|updatedAt` (по умолчанию `sortOrder,asc`) → `Page<AdminDeliveryZone>` | `OPERATOR` | план | F-REF-03 |
| `POST /api/admin/delivery-zones` | `DeliveryZoneInput` → `201 AdminDeliveryZone` | `OPERATOR` | план | F-REF-03 |
| `GET /api/admin/delivery-zones/{id}` | → `AdminDeliveryZone` | `OPERATOR` | план | F-REF-03 |
| `PATCH /api/admin/delivery-zones/{id}` | частичный `DeliveryZoneInput` + `version` → `AdminDeliveryZone` | `OPERATOR` | план | F-REF-03 |
| `POST /api/admin/delivery-zones/{id}/archive` | → `AdminDeliveryZone` | `OPERATOR` | план | F-REF-03 |
| `POST /api/admin/delivery-zones/{id}/restore` | → `AdminDeliveryZone` | `OPERATOR` | план | F-REF-03 |

Правила:
- Название зоны уникально среди действующих (`409 CONFLICT`). Город один — Алматы.
- Архивная зона остаётся в уже сохранённых условиях поставщиков, филиалах и снимках расчётов. Новый филиал и новые условия доставки её выбрать не могут (`409 ARCHIVED_REFERENCE`), а покрытие поставщика по архивной зоне в новом расчёте — `UNKNOWN`.
- Список зон Алматы временный до решения команды (`B1-12`).

## Типы документов (`B1-12`)
```ts
type AdminDocumentType = AdminRecord & {
  id: Uuid
  code: string                     // неизменяем; на него ссылаются документы и обязательные документы категорий
  name: LocalizedText
  description: LocalizedText | null
}
type DocumentTypeInput = { code: string; name: LocalizedText; description?: LocalizedText | null }
```
| Метод и путь | Тело → ответ | Роль | Статус | Функция |
|---|---|---|---|---|
| `GET /api/admin/document-types` | `q`, `archived`, `page`, `size`, `sort=code\|name\|updatedAt` (по умолчанию `code,asc`) → `Page<AdminDocumentType>` | `OPERATOR` | план | F-REF-04 |
| `POST /api/admin/document-types` | `DocumentTypeInput` → `201 AdminDocumentType` | `OPERATOR` | план | F-REF-04 |
| `GET /api/admin/document-types/{id}` | → `AdminDocumentType` | `OPERATOR` | план | F-REF-04 |
| `PATCH /api/admin/document-types/{id}` | `Omit<DocumentTypeInput, 'code'>` частично + `version` → `AdminDocumentType` | `OPERATOR` | план | F-REF-04 |
| `POST /api/admin/document-types/{id}/archive` | → `AdminDocumentType` | `OPERATOR` | план | F-REF-04 |
| `POST /api/admin/document-types/{id}/restore` | → `AdminDocumentType` | `OPERATOR` | план | F-REF-04 |

`code` — `A–Z`, цифры и `_`, уникален (`409 CONFLICT`). Архивный тип остаётся у загруженных документов, но новый документ такого типа поставщик загрузить не может (`409 ARCHIVED_REFERENCE`).

## Товары (`B1-14`, `U-05`)
Товар, созданный поставщиком, помечен как непроверенный оператором (`reviewStatus: 'UNREVIEWED'`, тип `ProductReviewStatus` из [03](03-catalog.md)). **D-32:** кафе не видят его и предложения по нему, пока оператор не проверит товар (`verify`) или не объединит его с существующим (`merge`); до этого товар видят только сам поставщик и операторы. Пока оператор товар не проверил, предложения других поставщиков к нему не привязываются. Оператор проверяет товар (`verify`), правит его или объединяет с существующим (`merge`).

```ts
/** Кто создал товар. Только в служебном API: кафе происхождение не видит. */
type ProductOrigin = { kind: 'OPERATOR' } | { kind: 'SUPPLIER'; supplierOrganizationId: Uuid }

type AdminProduct = AdminRecord & {
  id: Uuid
  name: LocalizedText
  categoryId: Uuid
  brand: string | null
  attributes: { key: string; value: string }[]
  baseUnit: MeasureUnit
  synonyms: { ru: string[]; kk: string[] }
  description: LocalizedText | null
  imageUrl: string | null
  isDemo: boolean
  reviewStatus: ProductReviewStatus
  origin: ProductOrigin
  reviewedAt: Instant | null       // когда оператор проверил; null — ещё нет
  reviewedBy: UserRef | null
  mergedIntoProductId: Uuid | null // у товара, объединённого с другим: он архивный и ссылается на целевой
  offersCount: number
}
type ProductInput = {
  name: LocalizedText
  categoryId: Uuid
  brand?: string | null
  attributes?: { key: string; value: string }[]
  baseUnit: MeasureUnit
  synonyms?: { ru: string[]; kk: string[] }
  description?: LocalizedText | null
  isDemo?: boolean
}
type ProductMergeResult = { source: AdminProduct; target: AdminProduct; movedOffers: number }
```
| Метод и путь | Тело → ответ | Роль | Статус | Функция |
|---|---|---|---|---|
| `GET /api/admin/products` | `q`, `categoryId`, `reviewStatus`, `originKind=OPERATOR\|SUPPLIER`, `archived`, `page`, `size`, `sort=name\|createdAt\|updatedAt\|offersCount` (по умолчанию `name,asc`) → `Page<AdminProduct>` | `OPERATOR` | план | F-OPS-01 |
| `POST /api/admin/products` | `ProductInput` → `201 AdminProduct` (`VERIFIED`, происхождение `OPERATOR`) | `OPERATOR` | план | F-OPS-01 |
| `GET /api/admin/products/{id}` | → `AdminProduct` | `OPERATOR` | план | F-OPS-01 |
| `PATCH /api/admin/products/{id}` | частичный `ProductInput` + `version` → `AdminProduct`; проверку не выставляет | `OPERATOR` | план | F-OPS-01 |
| `POST /api/admin/products/{id}/archive` | → `AdminProduct` | `OPERATOR` | план | F-OPS-01 |
| `POST /api/admin/products/{id}/restore` | → `AdminProduct` | `OPERATOR` | план | F-OPS-01 |
| `POST /api/admin/products/{id}/verify` | → `AdminProduct` (`VERIFIED`) | `OPERATOR` | план | F-OPS-01 |
| `POST /api/admin/products/{id}/merge` | `{intoProductId, version}` (`version` исходного товара) → `ProductMergeResult` | `OPERATOR` | план | F-OPS-04 |

Правила:
- **Очередь оператора:** `GET /api/admin/products?reviewStatus=UNREVIEWED` (`sort=createdAt` — старые сверху).
- **D-32, модерация:** реализуются `GET /api/admin/products` (с фильтром `reviewStatus`), `POST …/{id}/verify` («отдельный товар») и `POST …/{id}/merge` («привязать к существующему»; предложения переходят к целевому товару и становятся видны кафе). Пока товар `UNREVIEWED`, кафе не видят ни его, ни предложения по нему (D-32). Экран — `/admin/moderation`.
- `verify` ставит `VERIFIED`, `reviewedAt`, `reviewedBy`. Уже проверенный товар — `200` без нового события. Архивный товар проверить нельзя (`409 ARCHIVED_REFERENCE`).
- Правка товара оператором сама по себе его не проверяет. Правка товара, на который уже ссылаются предложения, не меняет сохранённые снимки расчётов и истории.
- **D-34:** объединять можно только товары с одинаковым брендом (сравнение как при создании; оба без бренда — тоже одинаковые). Иначе `409 BRAND_MISMATCH` — это разные товары, оператор выбирает `verify`.
- `merge`: предложения исходного товара переходят к целевому, `origin` исходного сохраняется в журнале, снимки истории не меняются. Исходный товар становится архивным с `mergedIntoProductId`. Порядок проверок и коды ошибок — в следующем пункте.
- **`merge` не идемпотентен**, в отличие от остальных повторных действий (они отвечают `200`), и записи в журнал при ошибке не создаёт. Порядок проверок:
  1. исходный товар не найден → `404 NOT_FOUND`;
  2. исходный товар архивный (объединён раньше или архивирован по любой причине, без слияния) → `409 ARCHIVED_REFERENCE` (`entity: PRODUCT`, товар — исходный). Эта проверка идёт **до** проверки `version`: сетевой повтор успешного слияния отправляет старую версию, но получает `ARCHIVED_REFERENCE`, а не `CONCURRENT_MODIFICATION`;
  3. `intoProductId` совпадает с исходным → `400 VALIDATION_FAILED`;
  4. целевой товар не найден → `404 NOT_FOUND`; целевой товар архивный → `409 ARCHIVED_REFERENCE` (`entity: PRODUCT`, товар — целевой);
  5. устаревшая `version` активного исходного товара → `409 CONCURRENT_MODIFICATION`: слияние не должно затереть параллельную правку (`PATCH`) этого товара.
- `baseUnit` нельзя менять у товара с предложениями: `409 CONFLICT`. Категория товара — действующая (`409 ARCHIVED_REFERENCE`), ключи `attributes` — из `attributeDefs` категории (`400 VALIDATION_FAILED`).
- Товар поставщика попадает в эту очередь с `origin.kind = 'SUPPLIER'` в момент создания, даже если профиль поставщика ещё не опубликован и кафе товара не видят; как он создаётся из кабинета — в [06](06-supplier.md). После `verify` товар обычный (`VERIFIED`) и виден кафе независимо от профиля создателя.

## Профили поставщиков без регистрации (`B1-13`)
Профиль создаёт оператор для поставщика, который ещё не зарегистрирован (`managed: false`). Его видят кафе, с указанным источником сведений. Когда организация получит профиль по заявке `CLAIM_PROFILE` ([06](06-supplier.md)), профиль станет управляемым (`managed: true`) и из служебных путей этого раздела исчезнет: они отвечают `404 NOT_FOUND`. Архивный неуправляемый профиль остаётся доступным, см. правила ниже.

```ts
type AdminSupplierProfile = AdminRecord & {
  id: Uuid
  managed: false
  name: string
  legalName: string | null
  bin: string | null
  address: string | null
  description: LocalizedText | null
  categoryIds: Uuid[]
  contacts: Contact[]              // личные данные: в журнал значения не попадают (redacted)
  source: DataSource               // откуда сведения; обязателен
  isDemo: boolean
  offersCount: number
}
type AdminSupplierInput = {
  name: string
  legalName?: string | null
  bin?: string | null
  address?: string | null
  description?: LocalizedText | null
  categoryIds?: Uuid[]
  contacts?: Contact[]
  source: DataSource
  isDemo?: boolean
}
```
| Метод и путь | Тело → ответ | Роль | Статус | Функция |
|---|---|---|---|---|
| `GET /api/admin/suppliers` | `q` (название, БИН), `categoryId`, `archived`, `page`, `size`, `sort=name\|updatedAt\|offersCount` (по умолчанию `name,asc`) → `Page<AdminSupplierProfile>` | `OPERATOR` | план | F-OPS-01 |
| `POST /api/admin/suppliers` | `AdminSupplierInput` → `201 AdminSupplierProfile` | `OPERATOR` | план | F-OPS-01 |
| `GET /api/admin/suppliers/{supplierId}` | → `AdminSupplierProfile` | `OPERATOR` | план | F-OPS-01 |
| `PATCH /api/admin/suppliers/{supplierId}` | частичный `AdminSupplierInput` + `version` → `AdminSupplierProfile` | `OPERATOR` | план | F-OPS-01 |
| `POST /api/admin/suppliers/{supplierId}/archive` | → `AdminSupplierProfile` | `OPERATOR` | план | F-OPS-01 |
| `POST /api/admin/suppliers/{supplierId}/restore` | → `AdminSupplierProfile` | `OPERATOR` | план | F-OPS-01 |

Правила:
- `bin` — 12 цифр; занятый другим профилем → `409 CONFLICT`. Неизвестные реквизиты — `null`, а не пустая строка.
- Архивный профиль скрыт от кафе; его предложения и условия остаются в снимках расчётов. Архивный неуправляемый профиль остаётся доступным оператору: `GET` и `restore` работают, любая запись (`PATCH` профиля, новые и изменяемые предложения, импорт, условия доставки) → `409 ARCHIVED_REFERENCE` с `entity: SUPPLIER_PROFILE`; сначала профиль восстанавливают. `404` бывает только у несуществующего или управляемого (`managed: true`) профиля.
- `categoryIds` — действующие категории.
- Изменения `contacts` пишутся в журнал как `{redacted: true, field: 'contacts'}`.

### Предложения, импорт и условия доставки от имени профиля (`B1-15`, `B1-18`)
Те же запросы и ответы, что в [06](06-supplier.md), под путём профиля. Типы не дублируются: `SupplierOffer`, `OfferInput`, `PriceImport`, `ImportRow`, `ColumnMapping`, `DeliveryTerms`. Правила 06 действуют, кроме указанных ниже.

```ts
/** Предложение, введённое оператором: источник можно указать явно (по умолчанию — источник профиля). */
type AdminOfferInput = OfferInput & { source?: DataSource }
```
| Метод и путь | Тело → ответ | Роль | Статус | Функция |
|---|---|---|---|---|
| `GET /api/admin/suppliers/{supplierId}/offers` | `q`, `status`, `categoryId`, `needsUpdate`, `unmatched`, `page`, `size`, `sort=title\|priceUpdatedAt\|status` → `Page<SupplierOffer>` | `OPERATOR` | план | F-OPS-01 |
| `POST /api/admin/suppliers/{supplierId}/offers` | `AdminOfferInput` → `201 SupplierOffer` (`DRAFT`) | `OPERATOR` | план | F-OPS-01 |
| `GET /api/admin/suppliers/{supplierId}/offers/{offerId}` | → `SupplierOffer` | `OPERATOR` | план | F-OPS-01 |
| `PATCH /api/admin/suppliers/{supplierId}/offers/{offerId}` | частичный `AdminOfferInput` + `version` → `SupplierOffer` | `OPERATOR` | план | F-OPS-01 |
| `POST /api/admin/suppliers/{supplierId}/offers/publish` | `{offerIds}` → `{published: Uuid[], rejected: {offerId, code}[]}` | `OPERATOR` | план | F-OPS-01 |
| `POST /api/admin/suppliers/{supplierId}/offers/archive` | `{offerIds}` → `{archived: Uuid[]}` | `OPERATOR` | план | F-OPS-01 |
| `POST /api/admin/suppliers/{supplierId}/offers/confirm-actuality` | `{offerIds, availability?: Availability, priceValidUntil?: LocalDate}` → `{confirmed: Uuid[]}` | `OPERATOR` | план | F-OPS-01 |
| `GET /api/admin/suppliers/{supplierId}/price-imports` | `page`, `size` → `Page<PriceImport>` | `OPERATOR` | план | F-OPS-05 |
| `POST /api/admin/suppliers/{supplierId}/price-imports` | `multipart`: `file` (`.xlsx` или `.csv`) → `201 PriceImport` (`UPLOADED` → `PARSING`) | `OPERATOR` | план | F-OPS-05 |
| `GET /api/admin/suppliers/{supplierId}/price-imports/{id}` | → `PriceImport`; во время `PARSING` опрашивать раз в 2 с | `OPERATOR` | план | F-OPS-05 |
| `PUT /api/admin/suppliers/{supplierId}/price-imports/{id}/mapping` | `{sheet, headerRow, mapping, version}` → `PriceImport` (повторный разбор) | `OPERATOR` | план | F-OPS-05 |
| `GET /api/admin/suppliers/{supplierId}/price-imports/{id}/rows` | `status` (повторяемый), `issue`, `page`, `size` → `Page<ImportRow>` | `OPERATOR` | план | F-OPS-05 |
| `PATCH /api/admin/suppliers/{supplierId}/price-imports/{id}/rows/{rowId}` | `{parsed?, productId?, action?, acknowledged?, version}` → `ImportRow` | `OPERATOR` | план | F-OPS-05 |
| `POST /api/admin/suppliers/{supplierId}/price-imports/{id}/rows/bulk` | `{rowIds, operation: 'EXCLUDE' \| 'INCLUDE' \| 'ACKNOWLEDGE'}` → `{updated: number}` | `OPERATOR` | план | F-OPS-05 |
| `POST /api/admin/suppliers/{supplierId}/price-imports/{id}/publish` | заголовок `Idempotency-Key`; `{version}` → `PriceImport` (`PUBLISHED`) | `OPERATOR` | план | F-OPS-05 |
| `DELETE /api/admin/suppliers/{supplierId}/price-imports/{id}` | → `204` (`CANCELLED`); опубликованный импорт не отменяется | `OPERATOR` | план | F-OPS-05 |
| `GET /api/admin/suppliers/{supplierId}/delivery-terms` | → `DeliveryTerms` | `OPERATOR` | план | F-OPS-01 |
| `PUT /api/admin/suppliers/{supplierId}/delivery-terms` | `{zones: Omit<ZoneTerms,'zoneName'>[], minimumOrder, notes, version}` → `DeliveryTerms` | `OPERATOR` | план | F-OPS-01 |

Отличия от [06](06-supplier.md):
- Право — служебная роль, а не право в организации. Несуществующего или управляемого (`managed: true`) профиля путь не открывает: `404 NOT_FOUND`. Архивный неуправляемый профиль открывается: чтение работает, записи — `409 ARCHIVED_REFERENCE` (см. правила профилей выше).
- `target` импорта всегда `SUPPLIER_PUBLIC`. Источник опубликованных предложений — `DataSource` профиля или `source` из `AdminOfferInput`; вид `DEMO` ставится только у записей с `isDemo: true`.
- Причина `NOT_VERIFIED` при публикации не применяется: у профиля без регистрации нет верификации, видимость задаёт правило профиля выше.
- Предложение привязывается к товару по правилам [03](03-catalog.md): к непроверенному товару другого поставщика предложение не привязывается (`409 PRODUCT_NOT_REVIEWED`): оператор сначала проверяет товар (`verify`) или объединяет его с проверенным.
- Архивная категория, зона или товар в теле → `409 ARCHIVED_REFERENCE`.
- В журнал пишется каждое изменение: правка строки импорта — `PRICE_IMPORT_ROW_UPDATED`, массовая операция — одна запись `PRICE_IMPORT_ROWS_BULK_UPDATED`.
- Остальное — как в 06: `Idempotency-Key` при публикации, `409 NOTHING_TO_PUBLISH`, лимиты файла из [07](07-files.md).

## Ошибки
Общие коды — в [README](README.md). Здесь — коды служебного API:

| `code` | HTTP | Когда |
|---|---|---|
| `BRAND_MISMATCH` | 409 | D-34: `merge` товаров с разными брендами — это разные товары |
| `ARCHIVED_REFERENCE` | 409 | Выбрана архивная запись для нового (категория, зона, тип документа, товар, профиль), запись в архивный профиль, `merge` архивного исходного товара (в том числе повтор по уже объединённому) или в архивный целевой. Поле `entity` — `ReferenceEntity` |
| `LAST_PLATFORM_ADMIN` | 409 | Снятие или понижение последнего `PLATFORM_ADMIN` |
| `SELF_ROLE_CHANGE` | 409 | Служебный пользователь меняет или снимает свою роль |

Кроме них, служебный API использует `NOT_FOUND` (в том числе для не служебного пользователя на любом пути `/api/admin/**`), `ACCESS_DENIED` (`OPERATOR` на пути `PLATFORM_ADMIN`), `VALIDATION_FAILED`, `INVALID_SORT`, `CONCURRENT_MODIFICATION`, `CONFLICT`. Коды импорта и предложений — в [06](06-supplier.md).

## Этап 3 — уточняется
Очереди оператора появятся с кабинетом поставщика (`B3-*`). Типы и тела здесь не фиксируются и эталонов не имеют; подробная схема будет добавлена перед началом работы. Все пути — `/api/admin/**`, роль `OPERATOR`, журнал пишется так же, как выше.

| Метод и путь | Назначение | Роль | Статус | Функция |
|---|---|---|---|---|
| `GET /api/admin/verification-requests` | Очередь заявок на верификацию и на управление профилем: `status`, `kind` | `OPERATOR` | план | F-OPS-02 |
| `POST /api/admin/verification-requests/{id}/decision` | `{decision: 'APPROVE' \| 'REJECT', reason}`; одобрение `CLAIM_PROFILE` — по `G-9` | `OPERATOR` | план | F-OPS-02 |
| `GET /api/admin/documents` | Документы на проверку: `verification=NOT_CHECKED` | `OPERATOR` | план | F-OPS-03 |
| `POST /api/admin/documents/{id}/verification` | `{result: 'VERIFIED' \| 'REJECTED', registry, comment}` — ручная проверка по реестру (`D-11`) | `OPERATOR` | план | F-OPS-03 |
| `GET /api/admin/matches` | Очередь сопоставлений: `status=NEEDS_CONFIRMATION` | `OPERATOR` | план | F-OPS-04 |
| `POST /api/admin/matches/{offerId}` | `{productId \| null, status: MatchStatus, differences}` | `OPERATOR` | план | F-OPS-04 |
| `GET /api/admin/suppliers/{supplierId}/data-quality` | Служебный показатель качества данных; ждёт решения `K-1` | `OPERATOR` | план | F-OPS-07 |

## История версий
| Версия | Дата | Изменение |
|---|---|---|
| 0.1 | 2026-11-03 | Первая версия: перечень служебных путей |
| 0.1 | 2026-11-14 | Подробный контракт этапа 1: доступ, журнал, служебные роли, справочники, товары, профили без регистрации (`B1-00`) |
| 0.1 | 2026-11-14 | Ревью PR #15 (порядок проверок `merge`: архивный исходный товар до `version`, архивный исходный без слияния тоже `409 ARCHIVED_REFERENCE`): архивный профиль (чтение и `restore` открыты, записи — `409`), `actor: null` у первого назначения, `AuditAction` и имена действий по `AuditEntityType`, товар поставщика виден кафе после публикации профиля, `merge` с `version` и не идемпотентен, неизменённые поля не попадают в журнал (`B1-00`) |
