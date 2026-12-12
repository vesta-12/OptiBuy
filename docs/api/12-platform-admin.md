# 12. Закрытая регистрация и панель администратора (`D-42`)

Дополняет [08-admin.md](08-admin.md). При расхождении для перечисленных здесь маршрутов действует этот файл. Роль одна — `OPERATOR` («администратор»).
Не сотрудник получает `404 NOT_FOUND` на любой `/api/admin/**`, без входа — `401`. Списки — `Page<T>` (`page`, `size`, `sort`). Изменения несут `version`, устаревшая → `409 CONCURRENT_MODIFICATION`. Каждое изменение пишет запись журнала в той же транзакции (`StaffJournal`); телефоны, e-mail и пароли в журнал и логи не попадают, только имена полей.

## Закрытая регистрация
- `optibuy.registration.open` (`REGISTRATION_OPEN`), по умолчанию `false`. При `false` `POST /api/auth/register` и `POST /api/organizations` → `403 REGISTRATION_CLOSED`. `true` — только тесты и локальная разработка.

| Метод и путь | Тело → ответ |
|---|---|
| `POST /api/public/applications` (без входа, с CSRF) | `{phone, email, organizationName, clientType: 'CAFE'\|'SUPPLIER', website?}` → `202` без тела |

`phone` — казахстанский номер в любом привычном виде, хранится как `+7XXXXXXXXXX`; `website` — ловушка для ботов: непустое → `202`, но ничего не сохраняется. Повторная заявка с тем же e-mail, пока прежняя `NEW`, обновляет её, новой строки нет; ответ одинаковый всегда, в том числе если аккаунт с таким e-mail уже есть. Лимиты: `applications-ip` 30 в час, `applications-email` 5 в сутки → `429 RATE_LIMITED`.

## Свой аккаунт
| Метод и путь | Тело → ответ |
|---|---|
| `PATCH /api/auth/me` | `{displayName?, phone?}` → `Me` |
| `POST /api/auth/me/password` | `{currentPassword, newPassword}` → `204`; неверный текущий → `400 VALIDATION_FAILED` на `currentPassword`; остальные сессии пользователя закрываются, `mustChangePassword` снимается |

`Me` дополнен: `phone: string \| null`, `mustChangePassword: boolean`. Вход заблокированного с верным паролем → `403 ACCOUNT_BLOCKED`; с неверным — обычный `401 INVALID_CREDENTIALS`.

## Заявки
```ts
type AdminApplication = {
  id: Uuid; phone: string; email: string; organizationName: string; clientType: 'CAFE' | 'SUPPLIER'
  status: 'NEW' | 'APPROVED' | 'REJECTED'; rejectionReason: string | null
  emailTaken: boolean                 // аккаунт с таким e-mail уже есть
  createdAt: Instant; handledAt: Instant | null; handledBy: UserRef | null
  createdUserId: Uuid | null; version: number
}
type CreatedAccount = { account: AdminAccount; temporaryPassword: string }   // пароль показывается один раз; Cache-Control: no-store
```
| Метод и путь | Тело → ответ |
|---|---|
| `GET /api/admin/applications` | `status`, `clientType`, `q`, `sort=createdAt` (по умолчанию `createdAt,desc`) → `Page<AdminApplication>` |
| `GET /api/admin/applications/{applicationId}` | → `AdminApplication` |
| `POST /api/admin/applications/{applicationId}/approve` | `{email, displayName, organizationName, phone, version}` → `201 CreatedAccount`; создаёт пользователя, организацию `clientType` и владельца; не `NEW` → `409 APPLICATION_HANDLED`; `409 EMAIL_TAKEN` |
| `POST /api/admin/applications/{applicationId}/reject` | `{reason?, version}` → `AdminApplication` |
| `POST /api/admin/applications/{applicationId}/reopen` | `{version}` → `AdminApplication`; только из `REJECTED` |

Организация поставщика, созданная сотрудником, сразу получает профиль `VERIFIED` и опубликованный: проверку провёл администратор (событие `identity.OrganizationCreatedByStaff`, слушает `supplier`).

## Аккаунты
```ts
type AdminAccount = {
  id: Uuid; email: string; displayName: string; phone: string | null
  kind: 'CAFE' | 'SUPPLIER' | 'STAFF' | 'NONE'     // STAFF, если есть служебная роль, иначе тип первой организации
  organizations: { id: Uuid; name: string; type: 'CAFE' | 'SUPPLIER'; role: 'OWNER' | 'MEMBER'; version: number }[]
  blocked: boolean; blockedAt: Instant | null; blockedReason: string | null
  mustChangePassword: boolean; lastLoginAt: Instant | null; createdAt: Instant; version: number
}
type AdminAccountDetails = AdminAccount & {
  organizationDetails: { id: Uuid; members: { userId: Uuid; email: string; displayName: string; role: string }[]; branches: { id: Uuid; name: string; address: string; archived: boolean }[] }[]
}
```
| Метод и путь | Тело → ответ |
|---|---|
| `GET /api/admin/accounts` | `q` (e-mail, имя, телефон, организация), `kind`, `blocked`, `sort=createdAt\|email\|displayName\|lastLoginAt` → `Page<AdminAccount>` |
| `POST /api/admin/accounts` | `{email, displayName, phone?, kind: 'CAFE'\|'SUPPLIER'\|'STAFF', organizationName?}` → `201 CreatedAccount`; `organizationName` обязательно, кроме `STAFF` |
| `GET /api/admin/accounts/{userId}` | → `AdminAccountDetails` |
| `PATCH /api/admin/accounts/{userId}` | `{email?, displayName?, phone?, version}` → `AdminAccount`; смена e-mail закрывает сессии |
| `POST …/{userId}/block` | `{reason?}` → `AdminAccount`; сессии закрываются сразу; себя нельзя → `409 SELF_ACTION` |
| `POST …/{userId}/unblock` | → `AdminAccount` |
| `POST …/{userId}/reset-password` | → `{temporaryPassword}`; сессии закрываются, `mustChangePassword = true`; себя нельзя → `409 SELF_ACTION` |
| `PATCH /api/admin/organizations/{organizationId}` | `{name, version}` → `{id, name, type, version}` |

Первый администратор создаётся при запуске из `ADMIN_EMAIL` и `ADMIN_PASSWORD`, только если служебных пользователей ещё нет. Корзины, закупки и личные условия кафе служебный API не отдаёт.

## Настройки и журнал
| Метод и путь | Тело → ответ |
|---|---|
| `GET /api/admin/settings` | → `{showDemoData: boolean, updatedAt, updatedBy: UserRef \| null, version}` |
| `PUT /api/admin/settings` | `{showDemoData, version}` → то же |
| `GET /api/admin/audit-log` | `entityType`, `entityId`, `actorId`, `sort=at` (по умолчанию `at,desc`) → `Page<{id, at, actor: UserRef \| null, action, entityType, entityId, entityLabel, details: object}>` |

`showDemoData = false`: кафе не видит тестовых поставщиков, их предложения и тестовые товары, у которых нет видимого предложения настоящего поставщика. Кабинеты и панель администратора видят всё.

## Поставщики
```ts
type AdminSupplier = {
  id: Uuid; organizationId: Uuid | null; name: string; legalName: string | null; bin: string | null
  description: LocalizedText | null; contacts: SupplierContact[]; address: SupplierAddress | null   // формы — как в 06-supplier.md
  categoryIds: Uuid[]; verificationStatus: 'UNVERIFIED' | 'PENDING' | 'VERIFIED' | 'REJECTED'
  publishedAt: Instant | null; isDemo: boolean; createdAt: Instant; updatedAt: Instant; version: number
}
```
| Метод и путь | Тело → ответ |
|---|---|
| `GET /api/admin/suppliers` | `q`, `published`, `demo`, `organizationId`, `sort=name\|createdAt\|updatedAt` → `Page<AdminSupplier>` |
| `GET /api/admin/suppliers/{supplierId}` | → `AdminSupplier` |
| `PATCH /api/admin/suppliers/{supplierId}` | `{name?, legalName?, bin?, description?, contacts?, address?, categoryIds?, version}` → `AdminSupplier` |
| `POST …/{supplierId}/publish` | → `AdminSupplier`: `VERIFIED` и опубликован |
| `POST …/{supplierId}/hide` | → `AdminSupplier`: снят с публикации, предложения кафе не видны |

## Товары
К `AdminProduct`, списку, `verify` и `merge` из 08-admin.md:
| Метод и путь | Тело → ответ |
|---|---|
| `GET /api/admin/products/{productId}` | → `AdminProduct` |
| `POST /api/admin/products` | `{name, categoryId, brand, baseUnit, attributes?, synonyms?, description?}` → `201 AdminProduct`, сразу `VERIFIED` |
| `PATCH /api/admin/products/{productId}` | те же поля по желанию (без `baseUnit`, если есть предложения → `409 PRODUCT_IN_USE`) + `version` → `AdminProduct` |
| `POST …/{productId}/image` | multipart `file` (правила `PRODUCT_IMAGE`) → `AdminProduct` |
| `POST …/{productId}/archive`, `…/restore` | → `AdminProduct`; объединённый товар не восстановить → `409 ARCHIVED_REFERENCE` |
| `POST …/{productId}/merge` | `{intoProductId, version, allowBrandMismatch?}`; разные бренды без флага → `409 BRAND_MISMATCH`, разные базовые единицы → `409 UNIT_MISMATCH`. Если источник не тестовый, цель перестаёт быть тестовой |

## Предложения
```ts
type AdminOffer = {
  id: Uuid; supplierId: Uuid; supplierName: string; productId: Uuid | null; productName: string | null
  title: string; brand: string | null; sku: string | null; pack: PackSpec; price: Price
  availability: string; status: 'DRAFT' | 'PUBLISHED' | 'ARCHIVED'; isDemo: boolean; updatedAt: Instant; version: number
}
```
| Метод и путь | Тело → ответ |
|---|---|
| `GET /api/admin/offers` | `q`, `supplierId`, `productId`, `status`, `problem=PRICE_UNKNOWN\|AVAILABILITY_UNKNOWN\|UNMATCHED`, `sort=title\|updatedAt` → `Page<AdminOffer>` |
| `GET /api/admin/offers/{offerId}` | → `AdminOffer` |
| `PATCH /api/admin/offers/{offerId}` | `{title?, price?: {amount, currency: 'KZT'}, availability?, productId?, version}` → `AdminOffer`; только публичные предложения, личный прайс → `404` |
| `POST …/{offerId}/archive`, `…/publish` | → `AdminOffer` |
