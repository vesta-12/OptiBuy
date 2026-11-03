# 04 · Закупка: потребность, расчёт, запросы, отметки, история

Модули BE: `procurement` (владелец), `optimization` (расчёт, вызывается из `procurement`). Функции: F-PRC-*, F-OPT-*, F-REQ-*, F-HIS-*. Истории: `C-01`…`C-04`, `C-06`…`C-08`, `C-10`…`C-12`, T-01…T-06.

Пути: `/api/organizations/{cafeOrgId}/…`.
- Чтение — право `PURCHASES_READ`, изменение — `PURCHASES_EDIT`.
- Права действуют в пределах `branchScope`: закупки чужого филиала для участника с ограниченной ролью — `404`.

## Жизненный цикл
```
Потребность (cart)                          Закупка (purchase)
DRAFT ──расчёт──▶ CALCULATED ──оформление──▶ подзаказы по поставщикам
  ▲                    │                       PREPARED → AWAITING_CONFIRMATION → CONFIRMED_BY_USER
  └── любое изменение ─┘                                                        ↘ CHANGED_BY_USER
     (RECALCULATION_REQUIRED)                                                   ↘ DECLINED_BY_USER
```
- Оформление (`checkout`) **ничего не отправляет поставщику**. Оно фиксирует выбранный вариант и готовит отдельный текст запроса для каждого поставщика (`C-10`).
- После оформления потребность становится `CHECKED_OUT` и только для чтения.
- Статусы подзаказов меняет только пользователь своими отметками (§7.2).

## Потребность
```ts
type CartStatus = 'DRAFT' | 'CALCULATED' | 'RECALCULATION_REQUIRED' | 'CHECKED_OUT'

type CartItem = {
  id: Uuid
  kind: 'CATALOG' | 'CUSTOM'
  productId: Uuid | null                   // для CATALOG
  name: string                             // для CATALOG — название товара; для CUSTOM — введено пользователем
  categoryId: Uuid | null
  quantity: Quantity                       // потребность, а НЕ фасовка: 20 л, а не «2 коробки»
  requiredBrands: string[]                 // пусто — бренд не важен
  requiredAttributes: { key: string; value: string }[]
  allowAnalogs: boolean                    // по умолчанию false (C-06)
  allowOverbuy: boolean                    // по умолчанию false (C-06, C-08)
  maxOverbuy: Quantity | null              // предел лишнего объёма; null — без предела, если allowOverbuy
  note: string | null
  coverage: 'COVERED' | 'OPEN' | 'NOT_CALCULATED'   // OPEN — нет подходящего предложения (C-03)
  version: number
}

type CartConstraints = {
  desiredDeliveryDate: LocalDate | null
  supplierMode: 'ANY' | 'MY_SUPPLIERS_ONLY' | 'SELECTED_ONLY'
  selectedSupplierIds: Uuid[]              // для SELECTED_ONLY
  excludedSupplierIds: Uuid[]
  maxSuppliers: number | null
}

type Cart = {
  id: Uuid
  title: string | null
  branch: { id: Uuid; name: string; deliveryZoneId: Uuid | null } | null   // null допустим в DRAFT (C-01)
  status: CartStatus
  items: CartItem[]
  constraints: CartConstraints
  missingForCalculation: ('BRANCH' | 'DELIVERY_ZONE' | 'DELIVERY_DATE' | 'ITEMS')[]   // чего не хватает до расчёта
  latestCalculation: { id: Uuid; outcome: CalculationOutcome; createdAt: Instant; stale: boolean } | null
  repeatedFromPurchaseId: Uuid | null
  purchaseId: Uuid | null                  // после оформления
  createdBy: UserRef
  createdAt: Instant
  updatedAt: Instant
  version: number
}
type CartSummary = Pick<Cart, 'id' | 'title' | 'branch' | 'status' | 'updatedAt' | 'createdBy'> & { itemsCount: number; openItemsCount: number }
```

| Метод и путь | Тело → ответ | Статус | Функция |
|---|---|---|---|
| `GET …/carts` | `status` (повторяемый), `branchId`, `page`, `size`, `sort=updatedAt,desc\|createdAt` → `Page<CartSummary>` | план | F-HIS-01, 04 |
| `POST …/carts` | `{branchId?: Uuid, title?: string}` → `201 Cart` | план | F-PRC-01 |
| `GET …/carts/{cartId}` | → `Cart` | план | F-PRC-01 |
| `PATCH …/carts/{cartId}` | `{title?, branchId?, version}` → `Cart` | план | F-PRC-01 |
| `PUT …/carts/{cartId}/constraints` | `CartConstraints & {version}` → `Cart` | план | F-PRC-06 |
| `DELETE …/carts/{cartId}` | → `204`; только не оформленная потребность | план | F-PRC-01 |
| `POST …/carts/{cartId}/items` | `{kind, productId?, name?, categoryId?, quantity, requiredBrands?, requiredAttributes?, allowAnalogs?, allowOverbuy?, maxOverbuy?, note?, cartVersion}` → `201 Cart` | план | F-PRC-02, 03 |
| `PATCH …/carts/{cartId}/items/{itemId}` | частичный `CartItem` + `cartVersion` → `Cart` | план | F-PRC-04, 07 |
| `DELETE …/carts/{cartId}/items/{itemId}?cartVersion=` | → `Cart` | план | F-PRC-04 |

Правила:
- Любое изменение позиций, филиала или ограничений у `CALCULATED` переводит потребность в `RECALCULATION_REQUIRED`; `latestCalculation.stale` становится `true` (`C-02`, `C-06`).
- Все изменения элементов передают `cartVersion` и возвращают весь `Cart` с новым `version`. Фронтенд хранит один источник правды.
- Количество должно быть больше 0, а единица — допустимой для категории. Иначе `400 VALIDATION_FAILED`.
- Добавление того же товара каталога второй раз → `409 ITEM_ALREADY_IN_CART`; в ответе поле `itemId` — существующая позиция.
- Изменение оформленной потребности → `409 CART_CHECKED_OUT`.

## Расчёт
```ts
type CalculationOutcome = 'COMPLETE' | 'PARTIAL' | 'NO_FEASIBLE_OPTION'
type Strategy = 'LOWEST_CONFIRMED_TOTAL' | 'FEWEST_SUPPLIERS' | 'SELECTED_SUPPLIERS_ONLY'
type UnknownPart = 'PRICE' | 'DELIVERY' | 'AVAILABILITY' | 'MINIMUM_ORDER'

type DeliveryCost =
  | { kind: 'KNOWN'; cost: Money }
  | { kind: 'FREE' }                       // явно подтверждено правилом поставщика
  | { kind: 'UNKNOWN'; reason: 'NOT_SPECIFIED' | 'BY_AGREEMENT' | 'ZONE_UNKNOWN' }

type VariantLine = {
  itemId: Uuid
  offerId: Uuid
  offerSnapshot: Offer                     // снимок на момент расчёта
  match: { status: MatchStatus; differences: MatchDifference[] }
  packs: number                            // целое число упаковок
  purchasedQuantity: Quantity              // 24 л
  neededQuantity: Quantity                 // 20 л
  overbuy: Quantity | null                 // 4 л
  overbuyCost: Money | null
  lineTotal: Money | null                  // null при неизвестной цене
}

type SupplierPart = {
  supplier: SupplierRef
  lines: VariantLine[]
  goodsTotal: Money | null                 // null, если в части есть неизвестная цена
  delivery: DeliveryCost
  minimumOrder: { rule: MinimumOrder; met: Tri; shortfall: Money | null }
  total: Money | null                      // null, если что-то неизвестно
  unknownParts: UnknownPart[]
}

type Variant = {
  id: Uuid
  strategies: Strategy[]                   // одно решение может отвечать нескольким стратегиям — тогда оно одно
  preliminary: boolean                     // есть неподтверждённые обязательные условия (C-07)
  supplierCount: number
  parts: SupplierPart[]
  totals: {
    goodsKnown: Money                      // сумма известных цен товаров
    deliveryKnown: Money                   // сумма известной доставки
    total: Money | null                    // полный итог; null, если есть неизвестные части
    overbuyCost: Money | null
  }
  unknownParts: UnknownPart[]
  uncoveredItemIds: Uuid[]                 // позиции, не покрытые этим вариантом (PARTIAL)
  differenceFrom: { variantId: Uuid; amount: Money } | null   // разница с другим вариантом, а не «экономия»
}

type InfeasibilityReason = {
  code:
    | 'NO_OFFERS_FOR_ITEM' | 'ZONE_NOT_COVERED' | 'DELIVERY_DATE_UNREACHABLE'
    | 'OVERBUY_NOT_ALLOWED' | 'OVERBUY_LIMIT_EXCEEDED' | 'BRAND_REQUIREMENT'
    | 'ANALOG_NOT_ALLOWED' | 'MINIMUM_ORDER_NOT_MET' | 'MAX_SUPPLIERS_EXCEEDED'
    | 'SUPPLIER_EXCLUDED' | 'OUT_OF_STOCK'
  itemIds: Uuid[]
  supplierIds: Uuid[]
  message: string                          // для человека, по Accept-Language
  suggestion: 'ALLOW_OVERBUY' | 'ALLOW_ANALOGS' | 'RAISE_MAX_SUPPLIERS' | 'CHANGE_DATE' | 'CHANGE_SUPPLIERS' | null
}

type Calculation = {
  id: Uuid
  cartId: Uuid
  cartVersion: number
  outcome: CalculationOutcome
  variants: Variant[]                      // пусто при NO_FEASIBLE_OPTION; не дополняется искусственно до трёх
  reasons: InfeasibilityReason[]
  openItemIds: Uuid[]                      // позиции без предложений (C-03)
  createdAt: Instant
  stale: boolean
}
```

| Метод и путь | Тело → ответ | Статус | Функция |
|---|---|---|---|
| `POST …/carts/{cartId}/calculations` | `{cartVersion}` → `201 Calculation` | план | F-OPT-01…07 |
| `GET …/carts/{cartId}/calculations/latest` | → `Calculation`; `404`, если расчёта не было | план | F-OPT-* |
| `GET …/carts/{cartId}/calculations/{calculationId}` | → `Calculation` | план | F-OPT-07 |

Правила (§8):
- Расчёт синхронный, ориентир — до 5 секунд. Если понадобится асинхронный режим, появится `202` и поле `status: 'RUNNING'`. Это будет изменение контракта с новой версией.
- Неполные входные данные → `409 CALCULATION_PRECONDITION`; поле `missing` повторяет `Cart.missingForCalculation`.
- `outcome = COMPLETE`, если все позиции покрыты и обязательные условия известны и выполнены. `PARTIAL` — есть незакрытые позиции или неподтверждённые условия. `NO_FEASIBLE_OPTION` — допустимого распределения нет, тогда заполнен `reasons`.
- Сервер **не ослабляет** ограничения сам. `suggestion` — только подсказка для кнопки на фронтенде, которая меняет ограничение и запускает новый расчёт.
- Неизвестная доставка даёт `total: null` и `preliminary: true`. Фронтенд показывает «Известная стоимость товаров» и «Итог не подтверждён» (T-02).
- Данные T-06 из контракта — обязательный тест бэкенда и обязательный мок фронтенда.

## Оформление
| Метод и путь | Тело → ответ | Статус | Функция |
|---|---|---|---|
| `POST …/carts/{cartId}/checkout` | заголовок `Idempotency-Key`; `{calculationId, variantId, cartVersion}` → `201 Purchase` | план | F-REQ-01, 02 |

Правила:
- Одна транзакция: проверка версии, повторная проверка цен, условий и ограничений по **текущим** данным, создание закупки и подзаказов со снимками строк.
- Ошибки:
  - `409 RECALCULATION_REQUIRED` — расчёт устарел;
  - `409 OFFERS_CHANGED` — при проверке изменились цены или условия; поле `changedOfferIds`, нужен пересчёт;
  - `409 CART_CHECKED_OUT` — уже оформлено; поле `purchaseId`;
  - `409 CONCURRENT_MODIFICATION`.
- `NO_FEASIBLE_OPTION` оформить нельзя. Вариант с `preliminary: true` оформить можно: неизвестные условия попадут в вопросы запроса (T-02).

## Закупка и запросы поставщикам
```ts
type RequestStatus = 'PREPARED' | 'AWAITING_CONFIRMATION' | 'CONFIRMED_BY_USER' | 'CHANGED_BY_USER' | 'DECLINED_BY_USER'

type MarkType = 'SENT' | 'CONFIRMED' | 'CHANGED' | 'DECLINED'
type TermsChange = {
  lines: { lineId: Uuid; price?: Price; packs?: number; availability?: Availability }[]
  delivery?: DeliveryCost
  deliveryDate?: LocalDate | null
  minimumOrder?: MinimumOrder
}
type SubOrderEvent = {
  id: Uuid
  type: 'CREATED' | 'TEXT_EDITED' | 'MARKED_SENT' | 'MARKED_CONFIRMED' | 'MARKED_CHANGED' | 'MARKED_DECLINED'
  at: Instant
  by: UserRef
  markedByUser: true                       // C-11: каждая отметка — действие пользователя, не ответ поставщика
  comment: string | null
  previousTerms: TermsChange | null        // для MARKED_CHANGED: что было
  newTerms: TermsChange | null             // для MARKED_CHANGED: что стало
}

type SubOrderLine = {
  id: Uuid; itemId: Uuid; name: string
  pack: PackSpec; packs: number
  purchasedQuantity: Quantity; neededQuantity: Quantity; overbuy: Quantity | null
  price: Price; lineTotal: Money | null
  match: { status: MatchStatus; differences: MatchDifference[] }
}

type SubOrder = {
  id: Uuid
  supplier: SupplierRef
  contacts: Contact[]                      // только реальные каналы из профиля или личной записи кафе
  lines: SubOrderLine[]
  goodsTotal: Money | null
  delivery: DeliveryCost
  minimumOrder: { rule: MinimumOrder; met: Tri }
  total: Money | null
  openQuestions: string[]                  // неизвестные условия, вынесенные в вопросы (T-02)
  status: RequestStatus
  requestText: string
  requestTextEdited: boolean
  termsChanged: boolean                    // есть отметка CHANGED, условия отличаются от расчёта
  events: SubOrderEvent[]
  version: number
}

type Purchase = {
  id: Uuid
  cartId: Uuid
  branch: { id: Uuid; name: string; address: Address }   // снимок
  desiredDeliveryDate: LocalDate | null
  variantSnapshot: { strategies: Strategy[]; preliminary: boolean; totals: Variant['totals'] }
  subOrders: SubOrder[]
  statusCounts: Record<RequestStatus, number>   // сводка; «вся закупка подтверждена» не выводится из одного поставщика
  needsRecalculation: boolean              // хотя бы в одном подзаказе изменились условия
  createdBy: UserRef
  createdAt: Instant
}
type PurchaseSummary = Pick<Purchase, 'id' | 'branch' | 'desiredDeliveryDate' | 'statusCounts' | 'needsRecalculation' | 'createdAt' | 'createdBy'> & {
  supplierNames: string[]
  totalKnown: Money
  total: Money | null
}
```

| Метод и путь | Тело → ответ | Статус | Функция |
|---|---|---|---|
| `GET …/purchases` | `branchId`, `supplierId`, `status` (`RequestStatus`, повторяемый), `from`, `to`, `page`, `size`, `sort=createdAt,desc` → `Page<PurchaseSummary>` | план | F-HIS-01 |
| `GET …/purchases/{purchaseId}` | → `Purchase` | план | F-HIS-02, F-REQ-07 |
| `PUT …/purchases/{purchaseId}/sub-orders/{subOrderId}/request-text` | `{text, version}` → `SubOrder` | план | F-REQ-03 |
| `POST …/purchases/{purchaseId}/sub-orders/{subOrderId}/request-text/reset` | → `SubOrder` (вернуть сгенерированный текст) | план | F-REQ-03 |
| `POST …/purchases/{purchaseId}/sub-orders/{subOrderId}/marks` | `{type: MarkType, comment?, newTerms?: TermsChange, version}` → `SubOrder` | план | F-REQ-05, 06 |
| `POST …/purchases/{purchaseId}/revise` | → `201 Cart` — новый черновик с изменёнными условиями для пересчёта | план, **уточнить с Дашей** | F-REQ-06 |
| `POST …/purchases/{purchaseId}/repeat` | `{branchId?}` → `201 Cart` — новый черновик: потребность и ограничения, без цен и подтверждений | план | F-HIS-03 |

**Допустимые переходы** (иначе `409 INVALID_TRANSITION`):
| Из | `SENT` | `CONFIRMED` | `CHANGED` | `DECLINED` |
|---|:-:|:-:|:-:|:-:|
| `PREPARED` | → AWAITING_CONFIRMATION | | | |
| `AWAITING_CONFIRMATION` | | → CONFIRMED_BY_USER | → CHANGED_BY_USER | → DECLINED_BY_USER |
| `CHANGED_BY_USER` | | → CONFIRMED_BY_USER (подтверждена **новая** версия условий) | → CHANGED_BY_USER | → DECLINED_BY_USER |
| `CONFIRMED_BY_USER` | | | → CHANGED_BY_USER | → DECLINED_BY_USER |

Правила:
- **Текст запроса** генерирует сервер на языке `Accept-Language` в момент оформления. Он содержит позиции, количества, фасовки, желаемую дату и адрес филиала, вопросы по неподтверждённым условиям — и **никаких цен других поставщиков** (`C-10`).
- **Ссылки на каналы** (`wa.me`, `tel:`, `mailto:`, `t.me`) строит фронтенд из `contacts` и `requestText`. Открытие ссылки **не вызывает** `marks` (`C-10`). Кнопка «Скопировать» есть всегда.
- **Отметка `CHANGED`** требует `newTerms`. Сервер сохраняет прежние условия в `previousTerms`; публичный прайс поставщика не меняется (`C-11`, T-04).
- **История неизменяема.** Подзаказ нельзя удалить; закупку нельзя удалить через API.
- **`repeat`** копирует позиции и ограничения. Старые цены, наличие, подтверждения и дату доставки не копирует: дата сбрасывается в `null` (`C-04`, T-03).
