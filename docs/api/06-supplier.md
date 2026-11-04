# 06 · Кабинет поставщика

Модули BE: `identity` (организация), `supplier` (профиль, верификация), `catalog` (предложения, импорт, документы), `delivery` (условия). Функции: F-SUP-*. Истории: `S-01`…`S-04`. Решения: `D-07`, `D-08`, `D-09`, `D-11`, `D-20`, `K-1`.

Пути: `/api/organizations/{supplierOrgId}/…`. Если организация — кафе, ответ `404`. Права указаны в таблицах. Чтение всех разделов — `SUPPLIER_DATA_READ`.

## Профиль и обзор
```ts
type SupplierProfile = {
  organizationId: Uuid
  description: LocalizedText | null
  categoryIds: Uuid[]
  contacts: Contact[]
  logo: FileRef | null
  publishedAt: Instant | null              // профиль виден кафе только после верификации
  updatedAt: Instant
  version: number
}
type SupplierOverview = {
  verificationStatus: VerificationStatus
  offers: { total: number; published: number; draft: number; needsUpdate: number; unknownPrice: number; unmatched: number }
  missingRequiredDocuments: { categoryId: Uuid; categoryName: string; documentType: string; typeName: string }[]
  lastImport: { id: Uuid; status: ImportStatus; createdAt: Instant } | null
  deliveryTermsUpdatedAt: Instant | null
  dataFacts: SupplierDataFacts | null      // K-1
}
```
| Метод и путь | Тело → ответ | Право | Статус | Функция |
|---|---|---|---|---|
| `GET …/supplier/overview` | → `SupplierOverview` | `SUPPLIER_DATA_READ` | план | F-SUP-10 |
| `GET …/supplier/profile` | → `SupplierProfile` | `SUPPLIER_DATA_READ` | план | F-SUP-01 |
| `PATCH …/supplier/profile` | `{description?, categoryIds?, contacts?, logoFileId?, version}` → `SupplierProfile` | `PROFILE_MANAGE` | план | F-SUP-01 |

Реквизиты (название, юридическое название, БИН, адрес) меняются через `PATCH /api/organizations/{orgId}` из [01](01-identity.md#организации). Правка профиля или контактов **не обновляет** даты подтверждения цен и наличия (`S-03`).

## Верификация и заявка на существующий профиль
```ts
type VerificationRequest = {
  id: Uuid
  kind: 'VERIFY_ORGANIZATION' | 'CLAIM_PROFILE'
  claimedProfile: { id: Uuid; name: string; bin: string | null } | null   // для CLAIM_PROFILE
  files: FileRef[]                         // документы, подтверждающие право управления
  comment: string | null
  status: 'PENDING' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN'
  decision: { reason: string | null; decidedAt: Instant } | null   // оператор не раскрывает внутренние заметки
  submittedBy: UserRef
  submittedAt: Instant
}
```
| Метод и путь | Тело → ответ | Право | Статус | Функция |
|---|---|---|---|---|
| `GET …/supplier/verification-requests` | → `VerificationRequest[]` | `PROFILE_MANAGE` | план | F-SUP-02 |
| `POST …/supplier/verification-requests` | `{kind, claimedProfileId?, fileIds, comment?}` → `201 VerificationRequest` | `PROFILE_MANAGE` | план | F-SUP-02, 03 |
| `POST …/supplier/verification-requests/{id}/withdraw` | → `VerificationRequest` | `PROFILE_MANAGE` | план | F-SUP-02 |
| `GET /api/supplier-profiles/unmanaged?q=` | → `Page<{id, name, bin, categories, offersCount}>` — профили, созданные оператором | вход, тип аккаунта `SUPPLIER` | план | F-SUP-03 |

Правила (`D-07`, `OPEN-02`):
- Решение принимает оператор вручную. Совпадение названия или БИН само по себе управление не даёт.
- После одобрения `CLAIM_PROFILE` предложения, документы и условия профиля переходят к организации поставщика. Источник сведений сохраняется.
- Одновременно открыта только одна `PENDING`-заявка каждого вида; повтор → `409 REQUEST_ALREADY_PENDING`.
- До верификации поставщик может готовить данные, но кафе их не видят: `publishedAt = null`.

## Предложения
```ts
type OfferStatus = 'DRAFT' | 'PUBLISHED' | 'ARCHIVED'
type SupplierOffer = Omit<Offer, 'supplier' | 'zoneCoverage' | 'visibility'> & {
  status: OfferStatus
  sku: string | null
  categoryId: Uuid | null
  matchReview: 'AUTO' | 'PENDING_REVIEW' | 'CONFIRMED'   // сопоставление проверяет команда данных / оператор
  missingDocuments: string[]               // типы документов, обязательные для категории (D-08)
  version: number
}
type OfferInput = {
  title: string; sku?: string | null; brand?: string | null; categoryId?: Uuid | null
  productId?: Uuid | null                  // предложенное поставщиком сопоставление; статус совпадения выставляет система
  attributes?: { key: string; value: string }[]
  pack: PackSpec
  price: Price                             // amount: null допустим — «цена по запросу», в расчёте неизвестна
  priceValidUntil?: LocalDate | null       // срок актуальности (D-09)
  availability: Availability
}
```
| Метод и путь | Тело → ответ | Право | Статус | Функция |
|---|---|---|---|---|
| `GET …/supplier/offers` | `q`, `status`, `categoryId`, `needsUpdate`, `unmatched`, `page`, `size`, `sort=title\|priceUpdatedAt\|status` → `Page<SupplierOffer>` | `SUPPLIER_DATA_READ` | план | F-SUP-04 |
| `POST …/supplier/offers` | `OfferInput` → `201 SupplierOffer` (`DRAFT`) | `CATALOG_MANAGE` | план | F-SUP-04 |
| `GET …/supplier/offers/{offerId}` | → `SupplierOffer` | `SUPPLIER_DATA_READ` | план | F-SUP-04 |
| `PATCH …/supplier/offers/{offerId}` | частичный `OfferInput` + `version` → `SupplierOffer` | `CATALOG_MANAGE` | план | F-SUP-04 |
| `POST …/supplier/offers/publish` | `{offerIds}` → `{published: Uuid[], rejected: {offerId, code}[]}` | `CATALOG_MANAGE` | план | F-SUP-04 |
| `POST …/supplier/offers/archive` | `{offerIds}` → `{archived: Uuid[]}` | `CATALOG_MANAGE` | план | F-SUP-04 |
| `POST …/supplier/offers/confirm-actuality` | `{offerIds, availability?: Availability, priceValidUntil?: LocalDate}` → `{confirmed: Uuid[]}` | `CATALOG_MANAGE` | план | F-SUP-05 |

Правила:
- Изменение цены, фасовки или наличия обновляет `priceUpdatedAt` или `availabilityUpdatedAt`. Правка названия или описания — нет.
- `confirm-actuality` — явное «данные актуальны на сегодня»: обновляет даты без изменения значений (`S-03`).
- Публикация отклоняется с кодами:
  - `PRICE_BASIS_MISSING` — у цены нет единицы;
  - `PACK_INVALID` — некорректная фасовка;
  - `CATEGORY_REQUIRED` — не указана категория;
  - `NOT_VERIFIED` — организация не верифицирована.
  Неизвестная цена публикацию **не** блокирует: предложение видно как «цена по запросу».
- Уже сохранённые расчёты кафе не меняются: у них снимки (`S-03`).

## Импорт
Один и тот же поток для поставщика (`target: 'SUPPLIER_PUBLIC'`) и для личного прайса кафе (`target: 'CAFE_PRIVATE'`, пути под `…/my-suppliers/{id}/`).

```ts
type ImportStatus = 'UPLOADED' | 'PARSING' | 'NEEDS_MAPPING' | 'READY_FOR_REVIEW' | 'PUBLISHING' | 'PUBLISHED' | 'FAILED' | 'CANCELLED'
type ColumnRef = number                    // индекс колонки с 0
type ColumnMapping = {
  title: ColumnRef
  sku?: ColumnRef; brand?: ColumnRef; category?: ColumnRef
  packText?: ColumnRef                     // свободный текст «6х1 л», «мешок 25 кг» — разбирает сервер
  packKind?: ColumnRef; innerCount?: ColumnRef; contentValue?: ColumnRef; contentUnit?: ColumnRef
  price: ColumnRef
  pricePer?: ColumnRef | { fixed: 'PACK' | MeasureUnit }   // за что цена — колонка или одно значение на весь файл
  availability?: ColumnRef
  attributes?: { key: string; column: ColumnRef }[]
}
type PriceImport = {
  id: Uuid
  target: 'SUPPLIER_PUBLIC' | 'CAFE_PRIVATE'
  status: ImportStatus
  file: FileRef
  sheets: string[]; sheet: string | null; headerRow: number | null
  columns: { index: number; header: string; samples: string[] }[]
  mapping: ColumnMapping | null            // сервер предлагает автоматически, пользователь подтверждает
  stats: { total: number; valid: number; warnings: number; errors: number; excluded: number; published: number }
  failure: { code: string; message: string } | null
  createdBy: UserRef; createdAt: Instant; publishedAt: Instant | null
  version: number
}
type RowIssueCode =
  | 'PRICE_MISSING' | 'PRICE_NOT_NUMBER' | 'PRICE_BASIS_AMBIGUOUS'   // «цена за коробку или за штуку?»
  | 'PACK_UNPARSED' | 'UNIT_UNKNOWN' | 'CATEGORY_UNKNOWN'
  | 'DUPLICATE_ROW' | 'MATCH_UNCERTAIN' | 'VALUE_SUSPICIOUS'
type ImportRow = {
  id: Uuid
  rowNumber: number
  raw: Record<string, string>
  parsed: { title: string | null; brand: string | null; categoryId: Uuid | null; pack: PackSpec | null; price: Price | null; availability: Availability }
  status: 'VALID' | 'WARNING' | 'ERROR' | 'EXCLUDED'
  issues: { code: RowIssueCode; field: string | null; message: string }[]
  match: { productId: Uuid | null; productName: string | null; status: MatchStatus; candidates: { productId: Uuid; name: string }[] }
  action: 'CREATE' | 'UPDATE' | 'SKIP'     // UPDATE — найдено существующее предложение (по sku или названию)
  existingOfferId: Uuid | null
  acknowledged: boolean                    // предупреждение просмотрено и принято
  version: number
}
```
| Метод и путь | Тело → ответ | Право | Статус | Функция |
|---|---|---|---|---|
| `GET …/supplier/price-imports` | `page`, `size` → `Page<PriceImport>` | `SUPPLIER_DATA_READ` | план | F-SUP-06 |
| `POST …/supplier/price-imports` | `multipart`: `file` (`.xlsx` или `.csv`) → `201 PriceImport` (`UPLOADED` → `PARSING`) | `CATALOG_MANAGE` | план | F-SUP-06 |
| `GET …/supplier/price-imports/{id}` | → `PriceImport`; во время `PARSING` опрашивать раз в 2 с | `SUPPLIER_DATA_READ` | план | F-SUP-06 |
| `PUT …/supplier/price-imports/{id}/mapping` | `{sheet, headerRow, mapping, version}` → `PriceImport` (повторный разбор) | `CATALOG_MANAGE` | план | F-SUP-06 |
| `GET …/supplier/price-imports/{id}/rows` | `status` (повторяемый), `issue`, `page`, `size` → `Page<ImportRow>` | `SUPPLIER_DATA_READ` | план | F-SUP-06 |
| `PATCH …/supplier/price-imports/{id}/rows/{rowId}` | `{parsed?, productId?, action?, acknowledged?, version}` → `ImportRow` (статус пересчитывается) | `CATALOG_MANAGE` | план | F-SUP-06 |
| `POST …/supplier/price-imports/{id}/rows/bulk` | `{rowIds, operation: 'EXCLUDE' \| 'INCLUDE' \| 'ACKNOWLEDGE'}` → `{updated: number}` | `CATALOG_MANAGE` | план | F-SUP-06 |
| `POST …/supplier/price-imports/{id}/publish` | заголовок `Idempotency-Key`; `{version}` → `PriceImport` (`PUBLISHED`) | `CATALOG_MANAGE` | план | F-SUP-06 |
| `DELETE …/supplier/price-imports/{id}` | → `204` (`CANCELLED`); опубликованный импорт не отменяется | `CATALOG_MANAGE` | план | F-SUP-06 |

Правила (`S-02`, §9):
- **Публикуются** строки `VALID` и строки `WARNING` с `acknowledged: true`. Строки `ERROR` и `EXCLUDED` — никогда. Публикация без единой такой строки → `409 NOTHING_TO_PUBLISH`.
- **Пропущенная цена** не становится нулём, а даёт ошибку `PRICE_MISSING`. Пользователь может принять её как «цена по запросу» (`price.amount = null`, строка `WARNING`).
- **Цена за коробку** не становится ценой за штуку. Если единица цены неясна — `PRICE_BASIS_AMBIGUOUS`.
- **Сопоставление** `MATCH_UNCERTAIN` публикуется как `matchReview: 'PENDING_REVIEW'`. До проверки в расчёте оно — `NEEDS_CONFIRMATION`.
- **Лимиты**: размер файла — в [07](07-files.md); до 5 000 строк в файле (предложение).
- **Формат шаблона** зависит от реальных накладных (`D-20`, `OPEN-03`). Шаблон для скачивания: `GET /api/reference/price-import-template` — план.

## Условия доставки
```ts
type DeliveryTerms = {
  zones: ZoneTerms[]
  minimumOrder: MinimumOrder
  notes: LocalizedText | null
  updatedAt: Instant | null
  version: number
}
```
| Метод и путь | Тело → ответ | Право | Статус | Функция |
|---|---|---|---|---|
| `GET …/supplier/delivery-terms` | → `DeliveryTerms` | `SUPPLIER_DATA_READ` | план | F-SUP-07 |
| `PUT …/supplier/delivery-terms` | `{zones: Omit<ZoneTerms,'zoneName'>[], minimumOrder, notes, version}` → `DeliveryTerms` | `DELIVERY_MANAGE` | план | F-SUP-07 |

Правила (`D-09`, `OPEN-05`):
- Условия задаёт поставщик.
- Зона, которой нет в списке, означает «не обслуживается»: `coverage: 'NO'`. Если поставщик ещё не заполнил зоны — `coverage: 'UNKNOWN'`.
- `FREE` выбирается только явно; по умолчанию правило `UNKNOWN`.
- Изменение условий не меняет сохранённые расчёты кафе.

## Документы
```ts
type SupplierDocument = {
  id: Uuid
  file: FileRef
  title: string
  type: string
  categoryIds: Uuid[]
  offerIds: Uuid[]
  issuedAt: LocalDate | null
  validUntil: LocalDate | null
  visibility: 'PUBLIC' | 'ON_REQUEST'      // ON_REQUEST — кафе видят наличие документа, файл — нет
  verification: { status: 'NOT_CHECKED' | 'VERIFIED' | 'REJECTED'; registry: string | null; checkedAt: Instant | null; reason: string | null }
  archived: boolean
  createdAt: Instant
  version: number
}
```
| Метод и путь | Тело → ответ | Право | Статус | Функция |
|---|---|---|---|---|
| `GET …/supplier/documents` | `type`, `categoryId`, `archived`, `page`, `size` → `Page<SupplierDocument>` | `SUPPLIER_DATA_READ` | план | F-SUP-08 |
| `POST …/supplier/documents` | `{fileId, title, type, categoryIds, offerIds, issuedAt?, validUntil?, visibility}` → `201 SupplierDocument` | `DOCUMENTS_MANAGE` | план | F-SUP-08 |
| `PATCH …/supplier/documents/{id}` | метаданные + `version` → `SupplierDocument`; смена файла — только новым документом | `DOCUMENTS_MANAGE` | план | F-SUP-08 |
| `POST …/supplier/documents/{id}/archive` | → `SupplierDocument` | `DOCUMENTS_MANAGE` | план | F-SUP-08 |
| `GET …/supplier/documents/requirements` | → `{categoryId, categoryName, documentType, typeName, mandatory, satisfiedByDocumentIds: Uuid[]}[]` | `SUPPLIER_DATA_READ` | план | F-SUP-09 |

Правила (`S-04`, `D-11`):
- Загрузка даёт статус «Предоставлено», а не «Проверено».
- `VERIFIED` выставляет только оператор, после ручной проверки по реестру. Изменение метаданных проверенного документа сбрасывает проверку в `NOT_CHECKED`.
- Документ с истёкшим `validUntil` кафе видят как `EXPIRED`.
- Частные договоры и индивидуальные условия кафе сюда не загружаются. Они хранятся у кафе в «Моих поставщиках».
