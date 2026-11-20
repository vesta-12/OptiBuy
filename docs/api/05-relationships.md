# 05 · Мои поставщики, личные условия и прайсы

Модули BE: `relationships` (владелец), `catalog` (личные предложения). Функции: F-REL-*. Истории: `C-05`, T-05. Решения: `D-15`.

Пути: `/api/organizations/{cafeOrgId}/my-suppliers/…`. Чтение — `SUPPLIERS_READ`, изменение — `SUPPLIERS_MANAGE`.

**Все данные этого раздела приватны для кафе.** Поставщик не видит, что его добавили в «Мои поставщики», и не получает список кафе-клиентов (§10).

## Типы
```ts
type PrivateTerms = {
  discountNote: string | null              // «−5 % при заказе от 100 000 ₸» — текстом, в расчёт не входит
  paymentTerms: string | null              // отсрочка и т. п. — текстом
  delivery: { zones: ZoneTerms[] | null; minimumOrder: MinimumOrder | null } | null   // если задано — заменяет публичные условия для этого кафе
  validUntil: LocalDate | null
  notes: string | null
}

type MySupplier = {
  id: Uuid
  kind: 'PLATFORM' | 'PRIVATE'             // PRIVATE — личная запись о поставщике вне платформы
  supplier: SupplierRef                    // supplier.id можно передавать в ограничения закупки
  publicContacts: Contact[]                // из профиля (для PLATFORM)
  personalContacts: Contact[]              // добавлены кафе, например WhatsApp менеджера
  categories: { id: Uuid; name: string }[]
  note: string | null
  privateTerms: PrivateTerms | null
  privateOffersCount: number
  lastPurchaseAt: Instant | null
  addedBy: UserRef
  addedAt: Instant
  version: number
}
```

## Мои поставщики и чёрный список — объём D-35
В неделю MVP делается только отметка поставщиков каталога; личные поставщики, личные условия и прайсы (`PRIVATE`, `terms`, `offers`, `price-imports`) — по-прежнему план.

```ts
type SupplierMarks = { mine: Uuid[]; blocked: Uuid[] }   // supplierId каталога
```
| Метод и путь | Тело → ответ | Право | Функция |
|---|---|---|---|
| `GET …/supplier-marks` | → `SupplierMarks` | `PURCHASES_READ` | F-REL-01, D-35 |
| `PUT …/supplier-marks/{supplierId}` | `{mark: 'MINE' \| 'BLOCKED'}` → `SupplierMarks` | `PURCHASES_EDIT` | F-REL-01, D-35 |
| `DELETE …/supplier-marks/{supplierId}` | → `SupplierMarks` | `PURCHASES_EDIT` | F-REL-01, D-35 |

- У поставщика одна отметка: `MINE` или `BLOCKED`; новая заменяет прежнюю. `DELETE` без отметки — не ошибка (идемпотентно).
- `supplierId` — опубликованный поставщик каталога, иначе `404`. Отметки видит и меняет только своя организация-кафе; поставщик о них не узнаёт.
- «Мои поставщики» — это `mine` (кнопка «В мои поставщики» на карточке и странице поставщика). Тумблер «Только мои поставщики» в каталоге, на странице товара и в списке поставщиков, план `MY_SUPPLIERS` оптимизатора — по этому списку.

## Эндпоинты
| Метод и путь | Тело → ответ | Статус | Функция |
|---|---|---|---|
| `GET …/my-suppliers` | `q`, `kind`, `categoryId`, `page`, `size`, `sort=name\|lastPurchaseAt\|addedAt` → `Page<MySupplier>` | план | F-REL-01 |
| `POST …/my-suppliers` | `{supplierId}` или `{private: {name, contacts: Contact[], categoryIds: Uuid[]}}` → `201 MySupplier` | план | F-REL-01, 02 |
| `GET …/my-suppliers/{id}` | → `MySupplier` | план | F-REL-03 |
| `PATCH …/my-suppliers/{id}` | `{note?, personalContacts?, categories?, name? (только PRIVATE), version}` → `MySupplier` | план | F-REL-02, 03 |
| `PUT …/my-suppliers/{id}/terms` | `PrivateTerms & {version}` → `MySupplier` | план | F-REL-03 |
| `DELETE …/my-suppliers/{id}` | → `204`; личная запись архивируется, история закупок сохраняется | план | F-REL-01 |
| `GET …/my-suppliers/{id}/offers` | `q`, `page`, `size` → `Page<Offer>` (личные предложения, `visibility: 'PRIVATE'`) | план | F-REL-04 |
| `PATCH …/my-suppliers/{id}/offers/{offerId}` | поля предложения + `version` → `Offer` | план | F-REL-04 |
| `DELETE …/my-suppliers/{id}/offers/{offerId}` | → `204` | план | F-REL-04 |
| `POST …/my-suppliers/{id}/price-imports` | `multipart`: `file` → `201 PriceImport` с `target: 'CAFE_PRIVATE'`; дальше по [06-supplier.md#импорт](06-supplier.md#импорт), пути `…/my-suppliers/{id}/price-imports/{importId}/…` | план | F-REL-04 |
| `GET …/purchases?supplierId={supplier.id}` | история сотрудничества (см. [04](04-procurement.md)) | план | F-REL-05 |

Правила:
- Повторное добавление того же поставщика платформы → `409 ALREADY_MY_SUPPLIER`; в ответе поле `id`.
- **Личные предложения** видны только этому кафе. В каталоге они приходят с `visibility: 'PRIVATE'` и участвуют в расчёте только этого кафе (`C-05`, T-05). Объединение дублей оператором не делает их публичными.
- **Личные условия доставки** заменяют публичные в расчёте этого кафе. В варианте у условий источник `DataSource.kind = 'CAFE_PRIVATE'`.
- `discountNote` и `paymentTerms` — справочный текст. В расчёт они не входят, потому что формула не согласована.
- **Сообщения** с поставщиком — позже (`D-15`). Путь `…/my-suppliers/{id}/conversations` зарезервирован; модель `MySupplier` его не блокирует.
