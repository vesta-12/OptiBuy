# 02 · Справочники

Модули BE: `reference` (категории, зоны, типы документов), `shared` (единицы). Функции: F-REF-*. Решения: `D-08`, `D-16`, `D-17`.

Справочники читает любой вошедший пользователь. Они меняются редко, поэтому кешируются: ответ содержит `ETag`, а фронтенд отправляет `If-None-Match` и получает `304`. Подписи приходят на языке `Accept-Language`. Правка справочников — в [08-admin.md](08-admin.md).

```ts
type Category = {
  id: Uuid
  parentId: Uuid | null
  name: string                     // по Accept-Language
  slug: string
  sortOrder: number
  attributeDefs: AttributeDef[]    // какие характеристики важны в категории (жирность, бренд, объём…)
}
type AttributeDef = {
  key: string                      // "fat_percent", "brand", "variety"
  name: string
  type: 'TEXT' | 'NUMBER' | 'ENUM' | 'BOOLEAN'
  unit: string | null              // "%" для жирности
  options: { value: string; label: string }[] | null   // для ENUM
  filterable: boolean
  matchRelevant: boolean           // различие по этому атрибуту = не точное совпадение (C-08)
}
type UnitInfo = { code: MeasureUnit; label: string; shortLabel: string; dimension: 'VOLUME' | 'MASS' | 'COUNT'; toBase: Decimal }
type PackKindInfo = { code: PackKind; label: string }
type DeliveryZone = { id: Uuid; city: 'ALMATY'; name: string; description: string | null; sortOrder: number }
type DocumentType = { code: string; name: string; description: string | null }
type RequiredDocument = { documentType: string; mandatory: boolean; note: string | null }
```

| Метод и путь | Ответ | Статус |
|---|---|---|
| `GET /api/reference/categories` | `Category[]` — плоский список, дерево строится по `parentId` | план |
| `GET /api/reference/units` | `{units: UnitInfo[], packKinds: PackKindInfo[]}` | план |
| `GET /api/reference/delivery-zones` | `DeliveryZone[]` | план |
| `GET /api/reference/document-types` | `DocumentType[]` | план |
| `GET /api/reference/categories/{categoryId}/required-documents` | `RequiredDocument[]` (D-08) | план |

Правила:
- `toBase` пересчитывает в базовую единицу измерения: `ML → L` = `0.001`, `G → KG` = `0.001`. `COUNT`-единицы (`PCS`, `BUNCH`, `BUNDLE`) между собой не пересчитываются.
- Единицы разных измерений (`VOLUME` ↔ `MASS`) не сравниваются и не складываются (§8.4).
- Справочник единиц на фронтенде заменяет захардкоженный `QuantityUnit` в `app/utils/format.ts`. Подписи берутся из i18n по `code`, чтобы работали без сети.
