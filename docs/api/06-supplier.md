# 06 · Кабинет поставщика

Модули BE: `identity` (организация), `supplier` (профиль, верификация), `catalog` (предложения, импорт, документы), `delivery` (условия). Функции: F-SUP-*. Истории: `S-01`…`S-04`. Решения: `D-07`, `D-08`, `D-09`, `D-11`, `D-20`, `G-9`, `K-1`, `U-05`.

Пути: `/api/organizations/{supplierOrgId}/…`. Если организация — кафе, ответ `404`. Права указаны в таблицах. Чтение всех разделов — `SUPPLIER_DATA_READ`.

## Профиль и обзор
```ts
type SupplierProfile = {
  organizationId: Uuid
  description: LocalizedText | null
  categoryIds: Uuid[]
  contacts: Contact[]
  address: Address | null                  // D-37: склад или офис, тот же тип, что у филиала (01); видят кафе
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
| `PATCH …/supplier/profile` | `{description?, categoryIds?, contacts?, address?, logoFileId?, version}` → `SupplierProfile` | `PROFILE_MANAGE` | план | F-SUP-01 |

**Адрес поставщика (D-37).** `address` — фактический адрес склада или офиса в Алматы (`city: 'ALMATY'`, улица и дом обязательны, офис и комментарий — по желанию), его видят кафе в блоке поставщика на странице товара и на странице поставщика (текстом и на карте). При регистрации поставщик указывает его сразу после создания организации. `location` клиент может не присылать: сервер сам ищет координаты адреса в геокодере 2ГИС (если задан `TWOGIS_API_KEY`), точка вне Алматы отбрасывается; не нашлось — `location: null`, карта ищет по строке адреса. Присланный `location` (точка, поставленная на карте) сервер принимает, если она в пределах Алматы, иначе `400 VALIDATION_FAILED`. `address: null` очищает адрес. Юридический адрес организации (`legalAddress`, 01) — отдельное поле, кафе его не видят.

Реквизиты (название, юридическое название, БИН, юридический адрес) меняются через `PATCH /api/organizations/{orgId}` из [01](01-identity.md#организации). Правка профиля или контактов **не обновляет** даты подтверждения цен и наличия (`S-03`).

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
- **Присоединение профиля** (`G-9`, решение команды от 2026-11-06). Одобрение `CLAIM_PROFILE` выполняется в одной транзакции, заявка и профиль заблокированы. Организация получает существующий профиль с его `id`, историей и ссылками: предложения, документы и условия остаются на месте. Источник сведений сохраняется. Собственный пустой профиль организации архивируется.
- Если данные (предложения или документы) есть и в своём профиле организации, и в присоединяемом → `409 PROFILE_HAS_DATA`. Автоматического слияния нет: случай разбирает оператор.
- Профиль, который уже присоединила другая организация → `409 PROFILE_ALREADY_CLAIMED`. Он автоматически не передаётся.
- Оба кода возвращает создание заявки (`POST …/verification-requests`) и решение оператора (см. [08](08-admin.md)): состояние может измениться между подачей и решением.
- Одновременно открыта только одна `PENDING`-заявка каждого вида; повтор → `409 REQUEST_ALREADY_PENDING`.
- До верификации поставщик может готовить данные, но кафе их не видят: `publishedAt = null`. Это относится и к товарам, которые он создал (см. ниже): они скрыты от кафе, пока профиль не опубликован.

**Ошибки заявок:**
| `code` | HTTP | Когда |
|---|---|---|
| `REQUEST_ALREADY_PENDING` | 409 | Уже есть открытая заявка этого вида |
| `PROFILE_HAS_DATA` | 409 | Данные есть и в профиле организации, и в присоединяемом; слияние только через оператора |
| `PROFILE_ALREADY_CLAIMED` | 409 | Присоединяемый профиль уже принадлежит другой организации |

## Товары, созданные поставщиком
Если нужного товара в каталоге нет, поставщик создаёт его сам (`U-05`, решение команды; ответ 15 от 2026-11-06). Оператор заранее товар не заводит.
- Новый товар имеет `reviewStatus: 'UNREVIEWED'` («не проверен оператором», см. [03](03-catalog.md)). **D-32:** кафе не видят его вообще, пока модератор не проверит (`verify`) или не объединит (`merge`) товар; до этого товар видят только сам поставщик и операторы. Создавать товары можно и неверифицированному поставщику: они нужны, чтобы загрузить первый прайс; отдельного кода ошибки для этого нет. `UNREVIEWED` остаётся до проверки оператором.
- Другие поставщики не могут привязывать к нему предложения, пока оператор его не проверит. Оператор проверяет, правит или объединяет товар с существующим (см. [08](08-admin.md)).
- Права на общие справочники это не даёт: категория выбирается из существующих, единицы — из `MeasureUnit`.

```ts
type SupplierProductInput = {
  categoryId: Uuid
  name: LocalizedText                      // ru обязателен, kk — по возможности
  brand?: string | null                    // D-34: обязателен, если не unbranded; часть идентичности товара
  unbranded?: boolean                      // D-34: товар без бренда (свежие овощи, фрукты, зелень, мясо на развес); тогда brand = null
  attributes?: { key: string; value: string }[]   // по AttributeDef категории
  baseUnit: MeasureUnit
  description?: LocalizedText | null
  imageFileId: Uuid                        // D-32: обязательно; файл назначения PRODUCT_IMAGE этой организации, см. [07](07-files.md)
}
/** D-32: найденный товар каталога для выбора при добавлении предложения. */
type ProductPick = { id: Uuid; name: string; displayName: string; brand: string | null; categoryId: Uuid; baseUnit: MeasureUnit; imageUrl: string | null; reviewStatus: ProductReviewStatus }
```
| Метод и путь | Тело → ответ | Право | Статус | Функция |
|---|---|---|---|---|
| `GET …/supplier/products/search` | `q` (от 2 символов), `categoryId`, `size` (≤ 20) → `ProductPick[]`; проверенные товары и непроверенные товары этого поставщика, архивные — нет | `SUPPLIER_DATA_READ` | изменение (D-32) | F-SUP-04 |
| `POST …/supplier/products` | `SupplierProductInput` → `201 ProductDetail` (`reviewStatus: 'UNREVIEWED'`, `offers.count = 0`; кафе его не видят до проверки оператором, D-32) | `CATALOG_MANAGE` | план | F-SUP-04, F-OPS-01 |

Ошибки: `400 VALIDATION_FAILED` (нет `categoryId`, `name.ru` или `baseUnit`, неизвестный ключ характеристики, единица не подходит категории; **D-34:** нет `brand` и не `unbranded: true`, или `brand` вместе с `unbranded: true`); `404 NOT_FOUND` — категории нет.

**Бренд — часть товара (D-34).** Товары одного вида разных брендов — разные товары («Сметана 20 % 400 г» «Ферма Алатау» и «Сметана 20 % 400 г» «Простоквашино»).
- Если в той же категории уже есть живой (не архивный) товар с тем же названием и брендом (сравнение без регистра, лишних пробелов и кавычек; оба без бренда тоже совпадают) — `409 PRODUCT_ALREADY_EXISTS` с полем `productId`: поставщик добавляет предложение к нему. Непроверенный чужой товар в этот поиск не входит (его поставщик всё равно не может использовать) — такие дубли находит оператор при проверке.
- `ProductPick` и поиск возвращают бренд; клиент показывает его в названии (`displayName`, см. [03](03-catalog.md)).

## Предложения
```ts
type OfferStatus = 'DRAFT' | 'PUBLISHED' | 'ARCHIVED'
type SupplierOffer = Omit<Offer, 'supplier' | 'zoneCoverage' | 'visibility' | 'imageUrl' | 'supplierAddress' | 'pickupAvailable'> & {
  status: OfferStatus
  sku: string | null
  categoryId: Uuid | null
  matchReview: 'AUTO' | 'PENDING_REVIEW' | 'CONFIRMED'   // сопоставление проверяет команда данных / оператор
  productReviewStatus: ProductReviewStatus | null        // D-32: UNREVIEWED — товар на модерации, кафе предложение не видят
  missingDocuments: string[]               // типы документов, обязательные для категории (D-08)
  soldByWeight: boolean                    // D-33: «на развес»
  weightStep: Decimal | null               // D-33: null, если не на развес
  weightMin: Decimal | null
  version: number
}
type OfferInput = {
  title: string; categoryId?: Uuid | null   // D-32: sku не передаётся, его генерирует сервер
  brand?: string | null                    // D-34: только для предложения без товара каталога (productId = null, например строка импорта);
                                           // у предложения с productId бренд — бренд товара, поле brand в запросе → 400 VALIDATION_FAILED
  productId?: Uuid | null                  // предложенное поставщиком сопоставление; статус совпадения выставляет система
  attributes?: { key: string; value: string }[]
  pack: PackSpec
  price: Price                             // amount: null допустим — «цена по запросу», в расчёте неизвестна
  priceValidUntil?: LocalDate | null       // срок актуальности (D-09)
  availability: Availability
  soldByWeight?: boolean                   // D-33: «на развес»; тогда price.per — KG или L. По умолчанию false
  weightStep?: Decimal | null              // D-33: шаг количества для развеса (> 0, по умолчанию 0.1)
  weightMin?: Decimal | null               // D-33: минимум для развеса (≥ шага, по умолчанию = шагу)
}
// SupplierOffer дополнительно содержит saleUnit и saleUnitPrice (04-procurement, «Единица продажи»), а также soldByWeight, weightStep, weightMin.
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
- `OfferInput.productId` может указывать на товар `UNREVIEWED` только если его создал этот же поставщик. Иначе `409 PRODUCT_NOT_REVIEWED` (при `POST` и `PATCH` предложения, при `PATCH` строки импорта). Такие товары не предлагаются кандидатами сопоставления в импорте.
- **D-32, добавление предложения:** поставщик сначала ищет товар (`GET …/supplier/products/search`) и создаёт предложение с его `productId`. Если товара нет — создаёт новый (`POST …/supplier/products`, фото обязательно), получает `UNREVIEWED`-товар и создаёт предложение с его `productId`. Такое предложение можно опубликовать, но кафе его не видят, пока модератор не проверит или не объединит товар ([08](08-admin.md)); в списке поставщика у него отметка «На модерации» (`SupplierOffer.productReviewStatus = 'UNREVIEWED'`).
- **D-32, артикул:** `sku` генерирует сервер при создании и больше не меняет: транслит названия, затем бренд (до 12 символов; не повторяется, если уже есть в названии), затем фасовка — например `SMETANA-20-FERMA-ALATAU-400G-X12`, без бренда `SMETANA-20-400G-X12`; объём из названия, совпадающий с фасовкой, не дублируется; только `A–Z`, `0–9` и `-`, до 40 символов; при совпадении у этого поставщика добавляется `-2`, `-3`… Переданный клиентом `sku` игнорируется. У старых предложений артикул остаётся прежним.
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
/** D-38: самовывоз со склада или офиса поставщика (адрес — `SupplierProfile.address`, D-37). */
type PickupTerms = {
  available: boolean                       // false — самовывоза нет (по умолчанию)
  note: LocalizedText | null               // «с 9:00 до 18:00, звонить за час»
}
type DeliveryTerms = {
  zones: ZoneTerms[]
  minimumOrder: MinimumOrder
  pickup: PickupTerms                      // D-38
  notes: LocalizedText | null
  updatedAt: Instant | null
  version: number
}
```
| Метод и путь | Тело → ответ | Право | Статус | Функция |
|---|---|---|---|---|
| `GET …/supplier/delivery-terms` | → `DeliveryTerms` | `SUPPLIER_DATA_READ` | план | F-SUP-07 |
| `PUT …/supplier/delivery-terms` | `{zones: Omit<ZoneTerms,'zoneName'>[], minimumOrder, notes, pickup?, version}` → `DeliveryTerms`; `pickup` не передан — не меняется | `DELIVERY_MANAGE` | план | F-SUP-07 |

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
