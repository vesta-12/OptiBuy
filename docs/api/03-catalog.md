# 03 · Каталог и поставщики — сторона кафе

Модули BE: `catalog`, `supplier`, `delivery`, `relationships` (отметки «мой поставщик» и чёрный список, через `SupplierMarksLookup`, D-35). Функции: F-CAT-*. Истории: `C-02`, `C-03`, `C-05`, `C-08`, `C-09`. Решения: `D-08`, `D-09`, `K-1`, `U-05`.

Все пути — внутри кафе: `/api/organizations/{cafeOrgId}/…`, право `CATALOG_READ`. Так сервер знает, чьи **личные** предложения можно показать: публичные плюс личные этого кафе (T-05). Параметр `branchId` (необязательный) — филиал кафе. По нему сервер считает покрытие зоной доставки; чужой `branchId` → `404`.

## Типы
```ts
type AttributeValue = { key: string; name: string; value: string; display: string }   // display: «3,2 %»

type VerificationStatus = 'UNVERIFIED' | 'PENDING' | 'VERIFIED' | 'REJECTED'
type SupplierRef = {
  id: Uuid
  name: string
  verificationStatus: VerificationStatus   // подтверждено право управления профилем (D-07), а НЕ качество
  managed: boolean                         // профилем управляет сам поставщик; false — запись создана оператором или кафе
  isMySupplier: boolean
  isPrivateRecord: boolean                 // личная запись кафе, вне платформы (C-05)
}

/** D-37: адрес склада или офиса поставщика для кафе. Строку собирает сервер на языке запроса. */
type SupplierAddressView = {
  line: string                             // «Алматы, ул. Абая, 10, офис 5»
  comment: string | null                   // как найти вход, где забирать
  location: { lat: number; lng: number } | null   // null — адрес не удалось найти на карте; карта ищет по line
}

type MatchStatus = 'EXACT' | 'ALLOWED_ANALOG' | 'NEEDS_CONFIRMATION' | 'UNSUITABLE'
type MatchDifference = { key: string; name: string; expected: string | null; actual: string | null }

type PriceStatus = 'CONFIRMED_BY_SUPPLIER' | 'FROM_SOURCE' | 'NEEDS_UPDATE' | 'UNKNOWN'
type Availability = 'CONFIRMED' | 'UNKNOWN' | 'ABSENT'
type Tri = 'YES' | 'NO' | 'UNKNOWN'

type Offer = {
  id: Uuid
  supplier: SupplierRef
  productId: Uuid | null                   // null — предложение ещё не сопоставлено с товаром каталога
  title: string                            // как называет поставщик
  brand: string | null                     // D-34: у сопоставленного предложения — бренд товара (поставщик его не задаёт)
  imageUrl: string | null                 // изображение товара каталога; null — предложение не сопоставлено с товаром или у товара нет изображения
  attributes: AttributeValue[]
  match: { status: MatchStatus; differences: MatchDifference[] } | null   // относительно товара каталога
  pack: PackSpec
  price: Price                             // как указал поставщик: за упаковку или за единицу
  unitPrice: { amount: Money; per: MeasureUnit } | null   // посчитано сервером; null, если цена неизвестна
  priceStatus: PriceStatus
  priceUpdatedAt: Instant | null
  priceValidUntil: LocalDate | null        // срок актуальности задаёт поставщик (D-09); после него — NEEDS_UPDATE
  availability: Availability
  availabilityUpdatedAt: Instant | null
  zoneCoverage: Tri | null                 // для branchId; null — филиал не передан
  visibility: 'PUBLIC' | 'PRIVATE'         // PRIVATE — личный прайс этого кафе
  source: DataSource
  isDemo: boolean
  saleUnit: SaleUnit                       // D-33, см. 04-procurement
  saleUnitPrice: Money | null              // D-33: цена одной единицы продажи
  supplierAddress: SupplierAddressView | null   // D-37: адрес поставщика; null — не указан
  pickupAvailable: boolean                 // D-38: поставщик разрешает самовывоз
}

/**
 * Проверка товара оператором (U-05). UNREVIEWED — товар создал поставщик, оператор его ещё не проверил.
 * Остальные товары каталога — VERIFIED.
 */
type ProductReviewStatus = 'VERIFIED' | 'UNREVIEWED'

/**
 * D-33/D-34: бренд — часть товара; товары разных брендов — разные товары. Бренд обязательно виден в названии:
 * `displayName` = название + « «Бренд»», например «Сметана 20 % 400 г «Ферма Алатау»». Если название уже содержит бренд
 * (без учёта регистра) или бренда нет — `displayName` = `name`. Клиент показывает `displayName` везде, где виден товар.
 */
type ProductSummary = {
  id: Uuid
  name: string
  displayName: string                      // D-34
  categoryId: Uuid
  categoryName: string
  brand: string | null
  attributes: AttributeValue[]
  baseUnit: MeasureUnit
  imageUrl: string | null
  reviewStatus: ProductReviewStatus        // UNREVIEWED — данные от поставщика, не проверены оператором
  isDemo: boolean
  offers: {
    count: number
    inZoneCount: number | null             // при branchId
    priceFrom: { amount: Money; per: MeasureUnit; offerId: Uuid } | null   // «от …», только по известным ценам
    hasPrivate: boolean
  }
}
type ProductDetail = ProductSummary & { description: string | null; attributeDefs: AttributeDef[] }
```

Правила для фронтенда:
- `priceFrom` подписывается «от …», а не «лучшая цена».
- **D-32 (заменяет правило ниже):** `UNREVIEWED`-товар и предложения по нему кафе **не видят вообще**, пока модератор не решит: проверить как новый товар (`verify`) или объединить с существующим (`merge`, предложения переходят к целевому товару). Прямые запросы кафе к такому товару — `404 NOT_FOUND`. Остальной текст пункта — история до D-32.
- (История до D-32, не действует.) `reviewStatus: 'UNREVIEWED'` — товар создал поставщик, оператор его ещё не проверил. Кафе видят его, **только когда опубликован профиль поставщика-создателя** (то же правило, что у предложений, `D-07`); пока профиль не опубликован, товар виден лишь этому поставщику и операторам, а в каталоге и поиске кафе его нет. Прямой запрос кафе к такому товару — `GET …/catalog/products/{productId}` и `GET …/catalog/products/{productId}/offers` — отвечает `404 NOT_FOUND`, как для любого объекта, который кафе видеть не вправе (существование товара не раскрывается). Когда профиль опубликован, товар из поиска не скрывается. Интерфейс показывает отметку «Не проверено оператором» и подпись «Данные от поставщика» на карточке и в списке. Такой товар можно добавить в потребность; соответствие предложений по нему расчёт оценивает как обычно. Отметка исчезает, когда оператор проверит товар (`VERIFIED`).
- У `UNREVIEWED`-товара предложения только от поставщика, который его создал: другие поставщики не могут привязывать к нему предложения до проверки (`409 PRODUCT_NOT_REVIEWED`, см. [06](06-supplier.md)). Оператор проверяет, правит или объединяет такой товар с существующим (см. [08](08-admin.md)).
- Неизвестная цена (`price.amount === null`) показывается через `OPrice` как «Цена не указана» и никогда не становится 0.
- `priceStatus`, `availability` и `zoneCoverage` — три независимых факта. Их нельзя сводить в один зелёный значок (§7.3).

## Товары и предложения
| Метод и путь | Параметры → ответ | Статус | Функция |
|---|---|---|---|
| `GET …/catalog/products` | `q`, `categoryId`, `brand` (повторяемый), `attr.<key>=<value>`, `branchId`, `onlyWithOffers`, `onlyMySuppliers`, `page`, `size`, `sort=relevance\|name,asc` → `Page<ProductSummary>` | план | F-CAT-01 |
| `GET …/catalog/products/{productId}` | `branchId` → `ProductDetail` | план | F-CAT-02 |
| `GET …/catalog/products/{productId}/similar` | `branchId`, `size` (≤ 12, по умолчанию 8) → `ProductSummary[]` — «Похожие товары» (D-35) | D-35 | F-CAT-06 |
| `GET …/catalog/products/{productId}/offers` | `branchId`, `includeUnsuitable=false`, `onlyMySuppliers`, `sort=unitPrice\|supplierName\|priceUpdatedAt` → `Page<Offer>` | план | F-CAT-02, 03 |
| `GET …/catalog/offers/{offerId}` | `branchId` → `Offer` | план | F-CAT-03 |

Поиск:
- Ищет по названию на ru и kk, бренду и синонимам, без учёта регистра и «ё/е».
- Не запускает внешний или интернет-поиск (`C-02`).
- Пустой результат приходит как пустая страница, не как ошибка.

Сортировка по `unitPrice`:
- Предложения с неизвестной ценой — в конце.
- Предложения с единицами другого измерения (кг вместо л) не смешиваются: сервер сортирует внутри измерения базовой единицы товара, остальные идут после.

## Похожие товары и чёрный список (D-35)
- **Похожие товары** — другие проверенные товары той же категории и той же базовой единицы с похожим названием: совпадают слова вида товара без бренда, чисел фасовки и единиц (например, «Сметана 20 % 400 г «Ферма Алатау»» → «Сметана 20 % 350 г «Простоквашино»»). Совпадающие значения характеристик, важных для сопоставления (`matchRelevant`, например жирность), поднимают товар выше; товар с другим значением такой характеристики не похож. Сам товар в список не входит. Только товары, у которых есть видимые кафе предложения. Порядок — по сходству, затем по названию. Тот же список — «альтернативы» оптимизатора (04, `allowAlternatives`).
- **Чёрный список** кафе (05): предложения поставщиков из него не показываются этому кафе нигде — ни в каталоге (`offers.count`, «цена от»), ни на странице товара, ни в списке поставщиков, ни в похожих товарах — и не участвуют в расчёте. Профиль такого поставщика открывается по прямой ссылке (чтобы убрать его из списка). Скрытие проверяет сервер.
- `onlyMySuppliers=true` (товары, предложения, поставщики) — только поставщики из «Моих поставщиков» кафе (05). Без «Моих поставщиков» — пустой ответ.

## Поставщики
```ts
type Contact = {
  kind: 'WHATSAPP' | 'PHONE' | 'EMAIL' | 'TELEGRAM' | 'WEBSITE' | 'INSTAGRAM'
  value: string                            // телефон в E.164, e-mail, @username или URL
  label: string | null                     // «Отдел продаж»
  preferred: boolean
}

type DeliveryCostRule =
  | { kind: 'FIXED'; cost: Money }
  | { kind: 'FREE' }                       // бесплатно — только при явно указанном условии
  | { kind: 'FREE_FROM'; threshold: Money; otherwise: Money | null }   // otherwise null = ниже порога неизвестно
  | { kind: 'BY_AGREEMENT' }               // в расчёте = неизвестно, попадает в вопросы запроса
  | { kind: 'UNKNOWN' }
type Weekday = 'MON' | 'TUE' | 'WED' | 'THU' | 'FRI' | 'SAT' | 'SUN'
type ZoneTerms = {
  zoneId: Uuid; zoneName: string
  cost: DeliveryCostRule
  leadTimeDays: number | null              // минимум дней от заказа до доставки
  deliveryDays: Weekday[] | null
  cutoffTime: string | null                // "14:00" — заказ до этого времени
}
type MinimumOrder =
  | { kind: 'NONE' }                       // явно указано, что минимума нет
  | { kind: 'AMOUNT'; amount: Money; includesDelivery: Tri }
  | { kind: 'UNKNOWN' }
type DeliveryTermsView = {
  zones: ZoneTerms[]
  minimumOrder: MinimumOrder
  pickup: { available: boolean; note: string | null }   // D-38: самовывоз; адрес — SupplierProfileView.address
  notes: string | null
  updatedAt: Instant | null
  source: DataSource
  forBranch: { coverage: Tri; terms: ZoneTerms | null } | null   // при branchId
}

type SupplierSummary = {
  supplier: SupplierRef
  categories: { id: Uuid; name: string }[]
  logoUrl: string | null
  offersCount: number
  zoneCoverage: Tri | null
  updatedAt: Instant | null
  isDemo: boolean
  mine: boolean                            // D-35: в «Моих поставщиках» кафе (05)
}

/** Факты об актуальности сведений вместо рейтинга (K-1, вариант «а»). Показываются только после решения команды. */
type SupplierDataFacts = {
  priceListUpdatedAt: Instant | null
  offersTotal: number
  offersWithKnownPrice: number
  offersNeedingUpdate: number
  deliveryTermsUpdatedAt: Instant | null
  documentsProvided: number
  documentsVerified: number
}

type SupplierProfileView = {
  supplier: SupplierRef
  legalName: string | null
  bin: string | null
  description: string | null
  categories: { id: Uuid; name: string }[]
  logoUrl: string | null
  contacts: Contact[]                      // только реально указанные; пустой список — «контакты не указаны»
  address: SupplierAddressView | null      // D-37: текстом и на карте; null — не указан
  deliveryTerms: DeliveryTermsView
  dataFacts: SupplierDataFacts | null      // null до решения K-1
  source: DataSource
  updatedAt: Instant | null
  isDemo: boolean
}

type DocumentView = {
  id: Uuid
  title: string
  type: string; typeName: string
  categories: { id: Uuid; name: string }[]
  offerIds: Uuid[]
  issuedAt: LocalDate | null
  validUntil: LocalDate | null
  status: 'PROVIDED' | 'VERIFIED' | 'EXPIRED'   // VERIFIED — только после проверки оператором (D-11)
  verification: { checkedAt: Instant; registry: string } | null
  visibility: 'PUBLIC' | 'ON_REQUEST'
  file: FileRef | null                     // null — файл недоступен (ON_REQUEST): кафе запрашивает его у поставщика
}
```

| Метод и путь | Параметры → ответ | Статус | Функция |
|---|---|---|---|
| `GET …/catalog/suppliers` | `q`, `categoryId`, `branchId`, `onlyMySuppliers`, `verifiedOnly`, `page`, `size`, `sort=name\|updatedAt` → `Page<SupplierSummary>` | план | F-CAT-05 |
| `GET …/catalog/suppliers/{supplierId}` | `branchId` → `SupplierProfileView` | план | F-CAT-06 |
| `GET …/catalog/suppliers/{supplierId}/offers` | `q`, `categoryId`, `branchId`, `page`, `size` → `Page<Offer>` | план | F-CAT-06 |
| `GET …/catalog/suppliers/{supplierId}/documents` | → `DocumentView[]` | план | F-CAT-06 |

Правила:
- `VERIFIED` у поставщика означает «подтверждено право управления профилем». Это не значок «Надёжный» и не проверка качества (`C-09`).
- Документ `PROVIDED` подписывается «Предоставлено поставщиком», не «Проверено».
- Документ `ON_REQUEST` виден в списке, но файл не скачивается. Адресное открытие документа конкретному кафе — позже: для него поставщику нужно знать кафе, а это противоречит §10 без согласия кафе.
- Пустые условия (`UNKNOWN`) показываются как «не указано», а не «условий нет» и не «бесплатно».
