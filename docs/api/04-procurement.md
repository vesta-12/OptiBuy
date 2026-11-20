# 04 · Закупка: потребность, расчёт, запросы, отметки, история

Модули BE: `procurement` (владелец), `optimization` (план «Меньше доставок», вызывается из `procurement`). Функции: F-CRT-*, F-OPT-10, F-REQ-*, F-HIS-* (D-33 заменил F-PRC-*, F-OPT-01…07). Истории: `C-01`…`C-04`, `C-06`…`C-08`, `C-10`…`C-12`, T-01…T-06. Решения: `G-4`, `G-5`.

Пути: `/api/organizations/{cafeOrgId}/…`.
- Чтение — право `PURCHASES_READ`, изменение — `PURCHASES_EDIT`.
- Права действуют в пределах `branchScope`: закупки чужого филиала для участника с ограниченной ролью — `404`.
- Черновик без филиала виден только участникам с `branchScope.all = true`. Для остальных его нет: `404` по id, в списках его не бывает (`G-4`).

## Жизненный цикл (D-33)
```
Корзина филиала (одна активная)                       Закупка (purchase)
строки = предложения поставщиков × количество   ──оформление──▶ подзаказы по поставщикам
   │                                                   PREPARED → AWAITING_CONFIRMATION → CONFIRMED_BY_USER
   └─ «Оформить заказ» → предпросмотр: «Как в корзине»                              ↘ CHANGED_BY_USER
                         и «Меньше доставок» (если есть)                           ↘ DECLINED_BY_USER
```
- D-33 заменяет «потребность в кг/л → расчёт вариантов» (прежние F-PRC-*, F-OPT-01…07): кафе кладёт в корзину **конкретное предложение конкретного поставщика** и указывает, **сколько единиц продажи** берёт (бутылок, блоков, упаковок; килограммов — только у предложений «на развес»). Сервер не подбирает фасовку и лишний объём.
- У филиала одна активная корзина. Оформление переносит её в историю (закупка), после чего у филиала снова пустая корзина.
- Оформление (`checkout`) **ничего не отправляет поставщику**: оно фиксирует строки и готовит отдельный текст запроса для каждого поставщика (`C-10`). Статусы подзаказов меняет только пользователь (§7.2).
- Права: чтение — `PURCHASES_READ`, изменение и оформление — `PURCHASES_EDIT`; филиал вне `branchScope` — `404`.

## Единица продажи
```ts
/** Как предложение продаётся кафе (D-33). Задаёт поставщик в предложении. */
type SaleUnit =
  | { kind: 'PACK'; label: string }                       // целые штуки: «1,5 л», «6 × 1,5 л», «250 г» (число штук и содержимое, собирается сервером из чисел)
  | { kind: 'WEIGHT'; unit: 'KG' | 'L'; step: Decimal; min: Decimal; label: string }   // на развес: «кг», шаг 0,5, минимум 1

// Дополнение к Offer из 03-catalog и к SupplierOffer из 06-supplier:
//   saleUnit: SaleUnit
//   saleUnitPrice: Money | null           // цена одной единицы продажи; null — цена неизвестна
// Ввод поставщика (OfferInput, 06-supplier): soldByWeight: boolean (по умолчанию false), weightStep: Decimal | null, weightMin: Decimal | null
```
- `PACK`: количество — целое `1…9999`. Цена единицы — цена упаковки (`price.per = PACK`) или цена за единицу измерения × содержимое упаковки.
- `WEIGHT`: предложение отмечено поставщиком «на развес» (`soldByWeight`); цена тогда обязательно за `KG` или `L`, `weightStep` > 0 (по умолчанию 0,1), `weightMin` ≥ `weightStep` (по умолчанию = шагу). Количество — кратно `step`, не меньше `min`, до 3 знаков после запятой, не больше 9999.
- Неизвестная цена остаётся неизвестной: строка без цены, итог `null` (T-02).

## Корзина
```ts
/** Стоимость доставки части заказа по зоне филиала. Неизвестная — никогда не 0 и не «бесплатно». */
type DeliveryCost =
  | { kind: 'KNOWN'; cost: Money }
  | { kind: 'FREE' }                       // явно подтверждено правилом поставщика
  | { kind: 'UNKNOWN'; reason: 'NOT_SPECIFIED' | 'BY_AGREEMENT' | 'ZONE_UNKNOWN' }

type CartLine = {
  offerId: Uuid
  product: { id: Uuid | null; name: string; brand: string | null; imageUrl: string | null }
  supplier: SupplierRef
  saleUnit: SaleUnit
  unitPrice: Money | null                 // за одну единицу продажи
  quantity: Decimal                       // штук для PACK, кг/л для WEIGHT
  lineTotal: Money | null
  availability: Availability
  priceStatus: PriceStatus
  problem: 'UNAVAILABLE' | null           // предложение снято, скрыто или ABSENT; оформить с такой строкой нельзя
  addedAt: Instant
}

type CartGroup = {                         // одна будущая доставка
  supplier: SupplierRef
  lines: CartLine[]
  goodsTotal: Money | null
  delivery: DeliveryCost                   // по зоне филиала
  minimumOrder: { rule: MinimumOrder; met: Tri; shortfall: Money | null }
  total: Money | null
}

type Cart = {
  id: Uuid | null                          // null — в корзину филиала ещё ничего не клали
  branch: { id: Uuid; name: string; deliveryZoneId: Uuid | null }
  lines: CartLine[]                        // в порядке добавления
  groups: CartGroup[]                      // строки с problem в группы не входят
  totals: { goodsKnown: Money; deliveryKnown: Money; total: Money | null; linesCount: number; deliveriesCount: number }
  updatedAt: Instant | null
}
```

| Метод и путь | Тело → ответ | Право | Функция |
|---|---|---|---|
| `GET …/cart?branchId=` | → `Cart` (пустая, если строк нет) | `PURCHASES_READ` | F-CRT-01 |
| `PUT …/cart/lines/{offerId}?branchId=` | `{quantity}` → `Cart`; добавляет или задаёт количество | `PURCHASES_EDIT` | F-CRT-02, 03 |
| `DELETE …/cart/lines/{offerId}?branchId=` | → `Cart` | `PURCHASES_EDIT` | F-CRT-03 |
| `DELETE …/cart?branchId=` | → `Cart` (пустая) | `PURCHASES_EDIT` | F-CRT-03 |

Правила:
- `branchId` обязателен; филиал своей организации и в `branchScope`, иначе `404`; архивный филиал — `409 BRANCH_ARCHIVED`.
- В корзину кладётся только предложение, **видимое этому кафе** (опубликовано, поставщик опубликован, публичное или личное для этого кафе, товар `VERIFIED`), иначе `404`. Предложение с `availability = ABSENT` — `409 OFFER_UNAVAILABLE`.
- Количество проверяет сервер по `saleUnit`: нарушение — `400 VALIDATION_FAILED` на `quantity`. `quantity = 0` в `PUT` — то же, что удаление.
- Последняя запись побеждает: версии у строки нет, ответ всегда — вся корзина.
- Цены, наличие и доставка в ответе — **текущие** (корзина не снимок). Строка, предложение которой стало невидимым или `ABSENT`, остаётся с `problem: 'UNAVAILABLE'` и не входит в группы и итоги.

## Оформление
```ts
type PlanLine = { offerId: Uuid; fromOfferId: Uuid | null; name: string; brand: string | null; saleUnit: SaleUnit;
                  quantity: Decimal; unitPrice: Money | null; lineTotal: Money | null }
//   fromOfferId — строка корзины, которую заменило это предложение (только в FEWER_DELIVERIES; иначе null)
type PlanPart = { supplier: SupplierRef; lines: PlanLine[]; goodsTotal: Money | null; delivery: DeliveryCost;
                  minimumOrder: { rule: MinimumOrder; met: Tri; shortfall: Money | null }; total: Money | null }
type CheckoutPlan = {
  kind: 'AS_IS' | 'FEWER_DELIVERIES'
  parts: PlanPart[]
  deliveriesCount: number
  totals: { goodsKnown: Money; deliveryKnown: Money; total: Money | null }
  differenceFromAsIs: Money | null        // FEWER_DELIVERIES: итог минус итог AS_IS; null, если какой-то итог неизвестен или это AS_IS
  replacements: number                    // сколько строк заменено (0 у AS_IS)
}
type CheckoutPreview = {
  plans: CheckoutPlan[]                    // всегда AS_IS первым; FEWER_DELIVERIES — только если доставок меньше
  fingerprint: string                      // отпечаток строк, цен, наличия и условий доставки; передаётся в checkout
  blockedOfferIds: Uuid[]                  // строки с problem = UNAVAILABLE: их нужно убрать до оформления
}
```

| Метод и путь | Тело → ответ | Право | Функция |
|---|---|---|---|
| `POST …/cart/checkout-preview?branchId=` | → `CheckoutPreview`; пустая корзина — `409 CART_EMPTY` | `PURCHASES_READ` | F-CRT-04, F-OPT-10 |
| `POST …/cart/checkout?branchId=` | заголовок `Idempotency-Key`; `{plan: 'AS_IS' \| 'FEWER_DELIVERIES', fingerprint, desiredDeliveryDate}` → `201 Purchase` | `PURCHASES_EDIT` | F-REQ-01, 02 |

Правила оптимизации «Меньше доставок» (базовая, D-33):
- Строку можно перенести только на **тот же товар** (`productId`) с **той же единицей продажи** (тот же вид упаковки, содержимое и число вложений; для развеса — та же единица измерения) у другого поставщика, видимого кафе, доставляющего в зону филиала (`zoneCoverage ≠ NO`), не `ABSENT`, с известной ценой.
- Ищется набор поставщиков наименьшего размера, покрывающий все строки; при равенстве — меньший известный итог (товары + известная доставка), затем больше строк остаётся у исходных поставщиков. Количество строки не меняется. Строка без товара каталога не переносится.
- Если доставок не меньше, чем в `AS_IS`, плана `FEWER_DELIVERIES` нет. Сервер не применяет замену сам: выбирает пользователь.

Правила оформления:
- Пустая корзина — `409 CART_EMPTY`; есть строки `UNAVAILABLE` — `409 CART_HAS_UNAVAILABLE_LINES` (поле `offerIds`); плана `FEWER_DELIVERIES` нет — `409 PLAN_NOT_AVAILABLE`.
- `desiredDeliveryDate` обязательна, не раньше сегодняшнего дня (Алматы) — иначе `400 VALIDATION_FAILED`.
- Сервер заново строит выбранный план по текущим данным. Если отпечаток не совпал (изменились строки, цены, наличие или условия доставки) — `409 OFFERS_CHANGED`, нужен новый предпросмотр.
- Одна транзакция: закупка, подзаказ на каждого поставщика плана со снимками строк и текстом запроса; корзина филиала очищается. Повтор с тем же `Idempotency-Key` возвращает ту же закупку (`201`).
- Невыполненный минимальный заказ (`met = NO`) оформлению не мешает: фронтенд показывает, сколько не хватает, а решает пользователь.
- Неизвестные цена, доставка или минимальный заказ попадают в вопросы текста запроса (T-02). Текст запроса: «Название (бренд) — N × единица продажи» или «Название — 2,5 кг»; без цен других поставщиков (`C-10`).

## Закупка и запросы поставщикам
```ts
type RequestStatus = 'PREPARED' | 'AWAITING_CONFIRMATION' | 'CONFIRMED_BY_USER' | 'CHANGED_BY_USER' | 'DECLINED_BY_USER'

type MarkType = 'SENT' | 'CONFIRMED' | 'CHANGED' | 'DECLINED'
type TermsChange = {
  lines: {
    lineId: Uuid
    quantity?: Decimal        // строки D-33: новое количество в единицах продажи (проверяется по saleUnit строки, как в корзине)
    unitPrice?: Money         // строки D-33: новая цена одной единицы продажи
    price?: Price             // только устаревшие (legacy) строки
    packs?: number            // только устаревшие (legacy) строки
    availability?: Availability
  }[]
  delivery?: DeliveryCost
  deliveryDate?: LocalDate | null
  minimumOrder?: MinimumOrder
}
// Для строк D-33 `packs`/`price` → 400 VALIDATION_FAILED; для legacy-строк `quantity`/`unitPrice` → 400 VALIDATION_FAILED.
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

/** D-33: строка закупки — предложение × количество единиц продажи. */
type SubOrderLine = {
  id: Uuid; offerId: Uuid; productId: Uuid | null
  name: string; brand: string | null
  saleUnit: SaleUnit; quantity: Decimal
  unitPrice: Money | null; lineTotal: Money | null
}
/** Строки закупок, оформленных до D-33, отдаются в прежнем виде с `legacy: true`:
 *  { id, itemId, name, pack, packs, purchasedQuantity, neededQuantity, overbuy, price, lineTotal, match, legacy: true } */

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
  plan: 'AS_IS' | 'FEWER_DELIVERIES' | 'LEGACY'          // LEGACY — оформлена до D-33 через расчёт вариантов
  totals: { goodsKnown: Money; deliveryKnown: Money; total: Money | null }
  saved: { title: string; savedAt: Instant; savedBy: UserRef } | null   // «Сохранённые корзины»
  subOrders: SubOrder[]
  statusCounts: Record<RequestStatus, number>   // сводка; «вся закупка подтверждена» не выводится из одного поставщика
  needsRecalculation: boolean              // хотя бы в одном подзаказе изменились условия
  createdBy: UserRef
  createdAt: Instant
}
type PurchaseSummary = Pick<Purchase, 'id' | 'branch' | 'desiredDeliveryDate' | 'statusCounts' | 'needsRecalculation' | 'createdAt' | 'createdBy' | 'saved'> & {
  supplierNames: string[]
  linesCount: number
  totalKnown: Money
  total: Money | null
}
```

| Метод и путь | Тело → ответ | Статус | Функция |
|---|---|---|---|
| `GET …/purchases` | `branchId`, `supplierId`, `status` (`RequestStatus`, повторяемый), `saved=true`, `q` (по названию сохранённой), `from`, `to`, `page`, `size`, `sort=createdAt,desc\|savedAt,desc` → `Page<PurchaseSummary>` | план | F-HIS-01, 05 |
| `GET …/purchases/{purchaseId}` | → `Purchase` | план | F-HIS-02, F-REQ-07 |
| `PUT …/purchases/{purchaseId}/sub-orders/{subOrderId}/request-text` | `{text, version}` → `SubOrder` | план | F-REQ-03 |
| `POST …/purchases/{purchaseId}/sub-orders/{subOrderId}/request-text/reset` | → `SubOrder` (вернуть сгенерированный текст) | план | F-REQ-03 |
| `POST …/purchases/{purchaseId}/sub-orders/{subOrderId}/marks` | `{type: MarkType, comment?, newTerms?: TermsChange, version}` → `SubOrder` | план | F-REQ-05, 06 |
| `POST …/purchases/{purchaseId}/repeat` | `{branchId?}` → `RepeatResult` — строки закупки кладутся в активную корзину филиала по **текущим** ценам | D-33 | F-HIS-03 |
| `PUT …/purchases/{purchaseId}/saved` | `{title}` → `Purchase` — сохранить корзину под названием (1–80 символов) или переименовать | D-33 | F-HIS-05 |
| `DELETE …/purchases/{purchaseId}/saved` | → `Purchase` — убрать из сохранённых | D-33 | F-HIS-05 |

```ts
type RepeatResult = {
  cart: Cart
  added: number
  skipped: { name: string; reason: 'UNAVAILABLE' | 'LEGACY_LINE' }[]   // предложение снято/скрыто/ABSENT; строка закупки до D-33
}
```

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
- **`repeat`** (D-33) добавляет строки закупки в активную корзину филиала (по умолчанию — филиала закупки): то же предложение и количество, цена — текущая. Строка, которая уже есть в корзине, получает количество из закупки. Старые цены, подтверждения и дата не переносятся (`C-04`, T-03). Недоступные предложения и строки до D-33 — в `skipped`.
- **Сохранённые корзины** (D-33) — это оформленные закупки с названием (`saved`). Список — `GET …/purchases?saved=true&sort=savedAt,desc`; «Повторить» на сохранённой — тот же `repeat`.
- Прежние маршруты потребности, расчёта и `revise` удалены (D-33). Закупки, оформленные до D-33, читаются (`plan: 'LEGACY'`), отметки и тексты по ним работают.
