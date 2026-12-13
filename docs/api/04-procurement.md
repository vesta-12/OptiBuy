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
  | { kind: 'PICKUP' }                     // D-38: кафе забирает само — доставки нет, в итоге 0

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
  locked: boolean                          // D-35: «Только этот товар» — оптимизатор не заменяет строку альтернативой (обязательный бренд)
  need: { value: Decimal; unit: MeasureUnit } | null   // D-35: потребность строки в базовой единице (quantity × содержимое)
  addedAt: Instant
}

type CartGroup = {                         // одна будущая доставка
  supplier: SupplierRef
  lines: CartLine[]
  goodsTotal: Money | null
  delivery: DeliveryCost                   // по зоне филиала; PICKUP — выбран самовывоз
  minimumOrder: { rule: MinimumOrder; met: Tri; shortfall: Money | null }
  total: Money | null
  pickupAvailable: boolean                 // D-38: поставщик разрешает самовывоз
  pickup: boolean                          // D-38: кафе выбрало самовывоз у этого поставщика (только если pickupAvailable)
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
| `PUT …/cart/lines/{offerId}?branchId=` | `{quantity, locked?}` → `Cart`; добавляет или задаёт количество; `locked` (D-35) не передан — не меняется (у новой строки false) | `PURCHASES_EDIT` | F-CRT-02, 03 |
| `DELETE …/cart/lines/{offerId}?branchId=` | → `Cart` | `PURCHASES_EDIT` | F-CRT-03 |
| `DELETE …/cart?branchId=` | → `Cart` (пустая) | `PURCHASES_EDIT` | F-CRT-03 |
| `PUT …/cart/suppliers/{supplierId}/pickup?branchId=` | `{pickup: boolean}` → `Cart`; D-38: флажок «Самовывоз» у группы поставщика | `PURCHASES_EDIT` | D-38 |

Правила:
- `branchId` обязателен; филиал своей организации и в `branchScope`, иначе `404`; архивный филиал — `409 BRANCH_ARCHIVED`.
- В корзину кладётся только предложение, **видимое этому кафе** (опубликовано, поставщик опубликован, публичное или личное для этого кафе, товар `VERIFIED`), иначе `404`. Предложение с `availability = ABSENT` — `409 OFFER_UNAVAILABLE`.
- Количество проверяет сервер по `saleUnit`: нарушение — `400 VALIDATION_FAILED` на `quantity`. `quantity = 0` в `PUT` — то же, что удаление.
- Последняя запись побеждает: версии у строки нет, ответ всегда — вся корзина.
- **Самовывоз (D-38).** Флажок хранится у корзины по поставщику. `pickup: true` у поставщика без самовывоза — `409 PICKUP_NOT_AVAILABLE`; поставщик без строк в корзине — `404`. Если поставщик позже выключил самовывоз, флажок не применяется (`pickup: false`) и снова включается сам, если самовывоз вернулся. Выбранный самовывоз: `delivery = {kind: 'PICKUP'}` (в итоге 0, это не «неизвестно»), зона доставки и срок поставки к этому поставщику не применяются; минимальный заказ поставщика действует как обычно. Оформление очищает флажки вместе с корзиной.
- Цены, наличие и доставка в ответе — **текущие** (корзина не снимок). Строка, предложение которой стало невидимым или `ABSENT`, остаётся с `problem: 'UNAVAILABLE'` и не входит в группы и итоги.

## Оформление
D-35: оформление — это расчёт вариантов закупки математическим оптимизатором (OR-Tools CP-SAT, не LLM) по потребности из корзины.

**Потребность** строки корзины = количество × содержимое единицы продажи в базовой единице товара: «2 × ящик 12 × 1 л» → 24 л; «2,5 кг» на развес → 2,5 кг. Оптимизатор может закрыть потребность любым подходящим предложением (другая фасовка, другой поставщик, при разрешении — альтернативный товар), целыми упаковками или развесом по шагу и минимуму поставщика. План «Как в корзине» берёт строки ровно как в корзине.

```ts
/** Условия расчёта, задаются на экране оформления. Все по умолчанию false / null. */
type CheckoutOptions = {
  allowAlternatives: boolean               // искать альтернативы: похожий товар другого бренда (см. 03 «Похожие товары»), если так дешевле
  allowOverbuy: boolean                    // разрешить лишний объём из-за фасовки (купить 24 л при потребности 20 л)
  desiredDeliveryDate: LocalDate | null    // учитывается срок поставки поставщика (lead time) — поставщик, не успевающий к дате, не допускается
}
// D-38: самовывоз берётся из флажков корзины (CartGroup.pickup), в CheckoutOptions его нет. В плане у поставщика с выбранным
// самовывозом PlanPart.delivery = {kind: 'PICKUP'}, NO_DELIVERY_TO_ZONE и TOO_LATE_FOR_DATE к нему не применяются; строка,
// перенесённая планом к другому поставщику, едет с доставкой этого поставщика. Флажки входят в fingerprint.

// Quantity — из README; в PlanLine/CartLine.need — в базовой единице товара

type PlanLine = {
  offerId: Uuid
  cartOfferId: Uuid                        // строка корзины, чью потребность закрывает эта строка
  productId: Uuid | null
  name: string; brand: string | null
  saleUnit: SaleUnit
  quantity: Decimal                        // единиц продажи (как в корзине)
  need: Quantity | null                    // потребность строки корзины; null — у предложения не задано содержимое
  purchased: Quantity | null               // сколько получится
  overbuy: Quantity | null                 // purchased − need, если > 0; иначе null
  unitPrice: Money | null; lineTotal: Money | null
  change: null | 'SUPPLIER' | 'PACK' | 'ALTERNATIVE'   // чем строка отличается от корзины: другой поставщик, другая фасовка, альтернативный товар
}
type PlanPart = { supplier: SupplierRef; mine: boolean; lines: PlanLine[]; goodsTotal: Money | null; delivery: DeliveryCost;
                  minimumOrder: { rule: MinimumOrder; met: Tri; shortfall: Money | null }; total: Money | null
                  why: ('CHEAPEST_FOR_LINES' | 'ONLY_OPTION' | 'SAVES_DELIVERY' | 'AS_IN_CART' | 'MY_SUPPLIER')[] }   // почему выбран поставщик

type PlanKind = 'AS_IS' | 'CHEAPEST' | 'FEWER_DELIVERIES' | 'MY_SUPPLIERS'
type ExclusionReason = 'MINIMUM_NOT_MET' | 'NO_DELIVERY_TO_ZONE' | 'TOO_LATE_FOR_DATE' | 'PRICE_UNKNOWN' | 'ABSENT'
                     | 'BLOCKED' | 'NOT_MY_SUPPLIER' | 'OVERBUY_NOT_ALLOWED' | 'ALTERNATIVES_NOT_ALLOWED' | 'LOCKED_LINE'
type Clarification = { kind: 'DELIVERY_UNKNOWN' | 'MINIMUM_UNKNOWN' | 'ZONE_UNKNOWN' | 'AVAILABILITY_UNKNOWN' | 'PRICE_ON_REQUEST';
                       supplier: SupplierRef; offerId: Uuid | null }

type CheckoutPlan = {
  kind: PlanKind
  feasible: boolean                        // false — допустимой комбинации нет; parts пуст, причины — в unmet
  parts: PlanPart[]
  deliveriesCount: number
  totals: { goodsKnown: Money; deliveryKnown: Money; total: Money | null; overbuyLines: number }
  confirmed: boolean                       // total известен полностью и не зависит от уточнений; иначе итог не выдаётся за подтверждённый
  differenceFromAsIs: Money | null         // итог минус итог AS_IS; null у AS_IS или если какой-то итог неизвестен
  replacements: number                     // строк с change ≠ null
  clarifications: Clarification[]          // что нужно уточнить у поставщика
  excluded: { supplier: SupplierRef; reason: ExclusionReason }[]   // поставщики, которые могли бы участвовать, но не допущены
  unmet: { cartOfferId: Uuid; name: string; reasons: ExclusionReason[] }[]   // строки, которые план не смог закрыть (feasible = false)
}
type CheckoutPreview = {
  options: CheckoutOptions                 // с которыми посчитано
  plans: CheckoutPlan[]                    // порядок: AS_IS, CHEAPEST, FEWER_DELIVERIES, MY_SUPPLIERS; AS_IS есть всегда; другой план может быть feasible: false, а план дороже AS_IS не возвращается (D-44)
  recommended: PlanKind | null             // допустимый план с наименьшим подтверждённым итогом; null — такого нет
  fingerprint: string                      // отпечаток строк, цен, наличия, условий доставки, отметок поставщиков и options
  calculatedAt: Instant
  cartUpdatedAt: Instant                   // клиент сравнивает с Cart.updatedAt: если корзина менялась — расчёт устарел
  blockedOfferIds: Uuid[]                  // строки с problem = UNAVAILABLE: их нужно убрать до оформления
}
```

| Метод и путь | Тело → ответ | Право | Функция |
|---|---|---|---|
| `POST …/cart/checkout-preview?branchId=` | `CheckoutOptions` (тело можно не передавать — все false/null) → `CheckoutPreview`; пустая корзина — `409 CART_EMPTY` | `PURCHASES_READ` | F-CRT-04, F-OPT-10, D-35 |
| `POST …/cart/checkout?branchId=` | заголовок `Idempotency-Key`; `{plan: PlanKind, options: CheckoutOptions, fingerprint, desiredDeliveryDate, deliveryAddress?: Address \| null, supplierDeliveryAddresses?: {supplierId: Uuid; address: Address}[]}` → `201 Purchase` | `PURCHASES_EDIT` | F-REQ-01, 02 |

Правила допустимости (D-35) — для CHEAPEST, FEWER_DELIVERIES, MY_SUPPLIERS:
- Участвует только предложение, видимое кафе, не `ABSENT`, с известной ценой, от поставщика не из чёрного списка кафе, доставляющего в зону филиала (`zoneCoverage = NO` исключает; `UNKNOWN` допускается и попадает в `clarifications`), успевающего к `desiredDeliveryDate` (по `leadTimeDays`, если он задан).
- Поставщик в плане обязан выполнить свой минимальный заказ (известный итог товаров ≥ минимума с учётом `includesDelivery`); неизвестный минимум допускается и попадает в `clarifications`. Невыполненный минимум — поставщик в плане не появляется (`excluded` с `MINIMUM_NOT_MET`).
- Потребность каждой строки закрывается полностью. Без `allowOverbuy` купленное количество равно потребности (только точные комбинации фасовок); с `allowOverbuy` — не меньше потребности, лишнее показывается в `overbuy`.
- Замена на другой товар — только при `allowAlternatives` и если строка не отмечена «Только этот товар» (`CartLine.locked`). Альтернатива — товар из «Похожих товаров» (03) той же категории и базовой единицы.
- CHEAPEST: минимум известного итога (товары + известная доставка с учётом бесплатной доставки от суммы); при равенстве — меньше поставщиков, затем меньше замен. FEWER_DELIVERIES: минимум поставщиков; при равенстве — меньший известный итог. MY_SUPPLIERS: как CHEAPEST, но только поставщики из «Моих поставщиков» (05); нет ни одного — `feasible: false`, `unmet` с `NOT_MY_SUPPLIER`.
- **Дороже корзины не предлагаем (D-44).** План, у которого известная сумма больше известного итога AS_IS, в `plans` не попадает, оформить его нельзя (`409 PLAN_NOT_AVAILABLE`). FEWER_DELIVERIES в этом случае ищет меньше поставщиков в пределах итога AS_IS и пропадает, только если таких вариантов нет. Итог AS_IS неизвестен — сравнивать не с чем, план остаётся.
- AS_IS: строки как в корзине, без проверки допустимости; невыполненный минимум показывается (`met = NO`), но не исключает. Это прежнее поведение D-33.
- Если допустимой комбинации нет — `feasible: false`, в `unmet` по каждой незакрытой строке причины (например, единственный поставщик не выполняет минимум, не доставляет в зону или не успевает к дате).
- Неизвестная доставка или неизвестный минимум: `total` = известная часть, `confirmed: false`; итог не выдаётся за подтверждённый (T-02). `recommended` выбирается только среди `confirmed` планов; если таких нет — среди допустимых по известному итогу с пометкой на клиенте «требует уточнения».
- Сервер ничего не заменяет сам: план выбирает пользователь. Изменение корзины или условий делает расчёт устаревшим: клиент показывает «Расчёт устарел — пересчитать» и пересчитывает только по действию пользователя.
- Расчёт детерминирован: одинаковые данные дают одинаковый план. Ограничение времени решателя — 2 с; если за это время оптимум не доказан, берётся лучший найденный план, а в ответе это не скрывается (`clarifications` не затрагивает, но план помечается в журнале сервера).

Правила оформления:
- **Адрес доставки (D-39).** По умолчанию доставка — на адрес филиала (`Branch.address`, обязателен при создании филиала). На экране оформления кафе может задать другой адрес для всех поставщиков сразу (`deliveryAddress`) или для отдельного поставщика (`supplierDeliveryAddresses`); приоритет: адрес поставщика → общий → адрес филиала. Адрес — тип `Address` (01), проверяется так же, как адрес филиала (`400 VALIDATION_FAILED`, путь поля — `deliveryAddress.street`, `supplierDeliveryAddresses[0].address.building`). `supplierId`, которого нет в выбранном плане, — `400 VALIDATION_FAILED`. Для поставщика с самовывозом (D-38) адрес доставки не применяется. Стоимость доставки считается по зоне филиала; если адрес изменён, в вопросы запроса добавляется «Доставка по другому адресу — подтвердите стоимость и срок». Использованный адрес сохраняется в `SubOrder.deliveryAddress` и попадает в текст запроса. Адреса в `fingerprint` не входят: они не меняют расчёт.
- Пустая корзина — `409 CART_EMPTY`; есть строки `UNAVAILABLE` — `409 CART_HAS_UNAVAILABLE_LINES` (поле `offerIds`); выбранный план недопустим — `409 PLAN_NOT_AVAILABLE`.
- `desiredDeliveryDate` обязательна, не раньше сегодняшнего дня (Алматы) — иначе `400 VALIDATION_FAILED`.
- Сервер заново строит выбранный план по текущим данным и тем же `options`. Если отпечаток не совпал — `409 OFFERS_CHANGED`, нужен новый предпросмотр.
- Одна транзакция: закупка, подзаказ на каждого поставщика плана со снимками строк (включая `need`, `purchased`, `overbuy`, `change`) и текстом запроса; корзина филиала очищается. Повтор с тем же `Idempotency-Key` возвращает ту же закупку (`201`).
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
  need?: Quantity | null; purchased?: Quantity | null; overbuy?: Quantity | null; change?: null | 'SUPPLIER' | 'PACK' | 'ALTERNATIVE'   // D-35: снимок плана; нет у закупок до D-35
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
  fulfillment: 'DELIVERY' | 'PICKUP'       // D-38: снимок выбора при оформлении; у закупок до D-38 — DELIVERY
  pickupAddress: string | null             // D-38: строка адреса поставщика при самовывозе (снимок), иначе null
  deliveryAddress: Address | null          // D-39: куда везти (снимок); null — самовывоз; у старых закупок — адрес филиала
  deliveryAddressChanged: boolean          // D-39: адрес отличается от адреса филиала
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
  plan: PlanKind | 'LEGACY'                               // LEGACY — оформлена до D-33 через расчёт вариантов
  options: CheckoutOptions | null                         // D-35: с какими условиями посчитан план; null у закупок до D-35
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
- **Текст запроса** генерирует сервер на языке `Accept-Language` в момент оформления. Он содержит позиции, количества, фасовки, желаемую дату и адрес филиала, вопросы по неподтверждённым условиям — и **никаких цен других поставщиков** (`C-10`). D-38: текст явно говорит, как забирают заказ: при самовывозе — «Самовывоз: заберём сами» и адрес поставщика (если указан), без адреса филиала; при доставке — «Нужна доставка» с адресом филиала и желаемой датой.
- **Ссылки на каналы** (`wa.me`, `tel:`, `mailto:`, `t.me`) строит фронтенд из `contacts` и `requestText`. Открытие ссылки **не вызывает** `marks` (`C-10`). Кнопка «Скопировать» есть всегда.
- **Отметка `CHANGED`** требует `newTerms`. Сервер сохраняет прежние условия в `previousTerms`; публичный прайс поставщика не меняется (`C-11`, T-04).
- **История неизменяема.** Подзаказ нельзя удалить; закупку нельзя удалить через API.
- **`repeat`** (D-33) добавляет строки закупки в активную корзину филиала (по умолчанию — филиала закупки): то же предложение и количество, цена — текущая. Строка, которая уже есть в корзине, получает количество из закупки. Старые цены, подтверждения и дата не переносятся (`C-04`, T-03). Недоступные предложения и строки до D-33 — в `skipped`.
- **Сохранённые корзины** (D-33) — это оформленные закупки с названием (`saved`). Список — `GET …/purchases?saved=true&sort=savedAt,desc`; «Повторить» на сохранённой — тот же `repeat`.
- Прежние маршруты потребности, расчёта и `revise` удалены (D-33). Закупки, оформленные до D-33, читаются (`plan: 'LEGACY'`), отметки и тексты по ним работают.
