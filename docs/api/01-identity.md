# 01 · Identity — вход, аккаунт, организации, филиалы, участники

Модуль BE: `identity`. Функции: F-AUTH-*, F-ORG-*. Решения: `D-06`, `D-07`, `D-13`, `D-14`, `G-12`, `K-3`, `K-5`.

## Типы
```ts
type AccountType = 'CAFE' | 'SUPPLIER'
type OrganizationType = 'CAFE' | 'SUPPLIER'
type Locale = 'ru' | 'kk'
type SignInMethod = 'PASSWORD' | 'PHONE' | 'GOOGLE' | 'APPLE' | 'TELEGRAM'
type StaffRole = 'OPERATOR' | 'PLATFORM_ADMIN'

type CafeRole = 'OWNER' | 'ADMIN' | 'PURCHASER' | 'ANALYST'
type SupplierRole = 'OWNER' | 'ADMIN' | 'CATALOG_MANAGER' | 'ANALYST'
type MembershipRole = CafeRole | SupplierRole

type Permission =
  | 'ORGANIZATION_READ' | 'ORGANIZATION_UPDATE' | 'ORGANIZATION_DELETE'
  | 'MEMBERS_READ' | 'MEMBERS_MANAGE'
  | 'BRANCHES_MANAGE'                                             // кафе
  | 'CATALOG_READ' | 'PURCHASES_READ' | 'PURCHASES_EDIT'          // кафе
  | 'SUPPLIERS_READ' | 'SUPPLIERS_MANAGE'                         // кафе
  | 'PROFILE_MANAGE' | 'SUPPLIER_DATA_READ' | 'CATALOG_MANAGE'    // поставщик
  | 'DELIVERY_MANAGE' | 'DOCUMENTS_MANAGE'                        // поставщик
  | 'REPORTS_READ'

/** Роль может быть ограничена филиалами: касается PURCHASES_*. */
type BranchScope = { all: true } | { all: false; branchIds: Uuid[] }

type Membership = {
  membershipId: Uuid
  organizationId: Uuid
  organizationName: string
  organizationType: OrganizationType
  role: MembershipRole
  permissions: Permission[]      // вычислены сервером из роли; фронтенд показывает по ним действия
  branchScope: BranchScope
}

type Me = {
  id: Uuid
  displayName: string
  email: string | null
  emailVerified: boolean
  phone: string | null           // E.164: "+77011234567"
  phoneVerified: boolean
  accountType: AccountType
  locale: Locale
  signInMethods: SignInMethod[]
  staffRole: StaffRole | null
  memberships: Membership[]
  tour: TourState                // D-31: подсказки для новых пользователей
  version: number
}

/** D-31. Ключи страниц тура — строки `[a-z][a-z-]{0,39}`; сервер их не толкует. */
type TourState = {
  active: boolean                // false — тур выключен («Пропустить все подсказки») или пользователь зарегистрирован до D-31
  seen: string[]                 // страницы, тур которых пользователь уже прошёл или закрыл
}

type SignInResult =
  | { result: 'SIGNED_IN'; me: Me }
  | { result: 'REGISTRATION_REQUIRED'; source: SignInMethod; prefill: { email: string | null; phone: string | null; displayName: string | null } }
```

## Права
**Кафе**
| Право | OWNER | ADMIN | PURCHASER | ANALYST |
|---|:-:|:-:|:-:|:-:|
| `ORGANIZATION_READ` | ✓ | ✓ | ✓ | ✓ |
| `ORGANIZATION_UPDATE` | ✓ | ✓ | | |
| `ORGANIZATION_DELETE` | ✓ | | | |
| `MEMBERS_READ` | ✓ | ✓ | | |
| `MEMBERS_MANAGE` | ✓ | ✓¹ | | |
| `BRANCHES_MANAGE` | ✓ | ✓ | | |
| `CATALOG_READ` | ✓ | ✓ | ✓ | ✓ |
| `PURCHASES_READ` | ✓ | ✓ | ✓² | ✓² |
| `PURCHASES_EDIT` | ✓ | ✓ | ✓² | |
| `SUPPLIERS_READ` | ✓ | ✓ | ✓ | ✓ |
| `SUPPLIERS_MANAGE` | ✓ | ✓ | ³ | |
| `REPORTS_READ` | ✓ | ✓ | | ✓ |

**Поставщик**
| Право | OWNER | ADMIN | CATALOG_MANAGER | ANALYST |
|---|:-:|:-:|:-:|:-:|
| `ORGANIZATION_READ` | ✓ | ✓ | ✓ | ✓ |
| `ORGANIZATION_UPDATE`, `PROFILE_MANAGE` | ✓ | ✓ | | |
| `ORGANIZATION_DELETE` | ✓ | | | |
| `MEMBERS_READ` | ✓ | ✓ | | |
| `MEMBERS_MANAGE` | ✓ | ✓¹ | | |
| `SUPPLIER_DATA_READ` | ✓ | ✓ | ✓ | ✓ |
| `CATALOG_MANAGE`, `DELIVERY_MANAGE`, `DOCUMENTS_MANAGE` | ✓ | ✓ | ✓ | |
| `REPORTS_READ` | ✓ | ✓ | | ✓ |

¹ ADMIN не назначает и не исключает владельцев. ² В пределах `branchScope`. ³ Открытый вопрос: давать ли закупщику управление «Моими поставщиками». Пока нет — по наименьшим привилегиям.

Существующая роль `MEMBER` при миграции становится `ANALYST`, то есть получает минимальные права.

## Вход и регистрация
| Метод и путь | Тело → ответ | Статус | Функция |
|---|---|---|---|
| `GET /api/auth/csrf` | → `{headerName, parameterName, token}` | есть | — |
| `GET /api/auth/providers` | → `{password: boolean, google: boolean, apple: boolean, telegram: {enabled: boolean, botUsername: string \| null}, phone: {sms: boolean, whatsapp: boolean}}` | план | F-AUTH-05…08 |
| `POST /api/auth/register` | `{email, password, displayName, accountType, locale, acceptTerms: true}` → `202` | изменение | F-AUTH-01 |
| `POST /api/auth/email/verify` | `{token}` → `204` | план | F-AUTH-02 |
| `POST /api/auth/email/resend` | `{email}` → `202` всегда | план | F-AUTH-02 |
| `POST /api/auth/login` | `{email, password}` → `200 Me` | есть | F-AUTH-03 |
| `POST /api/auth/logout` | → `204` | есть | F-AUTH-03 |
| `POST /api/auth/password/forgot` | `{email}` → `202` всегда | план | F-AUTH-04 |
| `POST /api/auth/password/reset` | `{token, newPassword}` → `204` | план | F-AUTH-04 |
| `POST /api/auth/phone/code` | `{phone, channel: 'SMS' \| 'WHATSAPP', purpose: 'SIGN_IN' \| 'RESET_PASSWORD' \| 'ATTACH'}` → `202 {resendAfterSeconds, expiresInSeconds}` | план | F-AUTH-06, 08 |
| `POST /api/auth/phone/sign-in` | `{phone, code}` → `200 SignInResult` | план | F-AUTH-06 |
| `POST /api/auth/password/reset-by-phone` | `{phone, code, newPassword}` → `204` | план | F-AUTH-06 |
| `GET /api/auth/oauth/{google\|apple}/authorize?returnTo=&mode=sign-in\|link` | переход браузера, не fetch → `302` к провайдеру | план | F-AUTH-05, 08 |
| `POST /api/auth/oauth/telegram` | данные Telegram Login Widget `{id, first_name, last_name?, username?, photo_url?, auth_date, hash}` → `200 SignInResult` | план | F-AUTH-07 |
| `GET /api/auth/registration` | → `{source, prefill}` незавершённой регистрации из сессии; `404`, если её нет | план | F-AUTH-09 |
| `POST /api/auth/registration/complete` | `{displayName, accountType, locale, acceptTerms: true}` → `201 Me` | план | F-AUTH-09 |

**Как это работает:**
- **Регистрация по e-mail.** `register` → письмо со ссылкой `/auth/verify-email?token=…` → фронтенд вызывает `email/verify` → пользователь входит. До подтверждения `login` отвечает `403 EMAIL_NOT_VERIFIED`.
- **Телефон.** `phone/code` → `phone/sign-in`. Если аккаунта нет, ответ `REGISTRATION_REQUIRED`: незавершённая регистрация хранится в серверной сессии, фронтенд ведёт на `/auth/complete`.
  «Вход через WhatsApp» — это тот же поток с `channel: 'WHATSAPP'`: код приходит в WhatsApp (`K-3`, этап 3).
- **Google и Apple.** Браузер переходит на `authorize`. Обратный адрес провайдера обрабатывает бэкенд и перенаправляет на `/auth/callback?status=signed_in|registration_required|linked|error&code=<ERROR_CODE>&returnTo=<путь>`.
  - `returnTo` — только относительный путь внутри приложения; иное сервер отбрасывает.
  - Токенов в URL нет.
- **Привязка к существующему аккаунту.** Вход через провайдера с подтверждённым e-mail, который уже есть у другого аккаунта, **не** привязывает его автоматически. Ответ — ошибка `ACCOUNT_EXISTS_LINK_REQUIRED`: пользователь входит старым способом и привязывает провайдера в `/account`.
- После `login`, `sign-in` и `complete` сессия и CSRF-токен перевыпускаются.

**Ошибки:**
| `code` | HTTP | Когда |
|---|---|---|
| `INVALID_CREDENTIALS` | 401 | Неверная пара e-mail и пароль; один ответ для всех случаев |
| `EMAIL_NOT_VERIFIED` | 403 | Вход до подтверждения e-mail |
| `EMAIL_TAKEN` | 409 | E-mail уже занят |
| `TOKEN_INVALID` | 400 | Ссылка из письма неверна, использована или истекла |
| `CODE_INVALID` | 400 | Неверный или истёкший SMS-код. Поле `attemptsLeft` — сколько попыток осталось |
| `PHONE_INVALID` | 400 | Номер не в формате E.164 или не поддерживается |
| `PROVIDER_DISABLED` | 404 | Способ входа выключен на этом стенде |
| `ACCOUNT_EXISTS_LINK_REQUIRED` | 409 | См. «Привязка к существующему аккаунту» |
| `REGISTRATION_EXPIRED` | 410 | Незавершённая регистрация истекла |
| `RATE_LIMITED` | 429 | Слишком частые вход, код или письмо |

Пароль — от 12 символов, до 72 байт в UTF-8. Это ограничение bcrypt, см. `backend.md`.

## Аккаунт
| Метод и путь | Тело → ответ | Статус | Функция |
|---|---|---|---|
| `GET /api/auth/me` | → `Me` | изменение (новые поля) | F-AUTH-10 |
| `PUT /api/auth/me/tour` | `TourState` → `TourState`; последняя запись побеждает, без `version` | изменение (D-31) | F-AUTH-10 |
| `PATCH /api/auth/me` | `{displayName?, locale?, version}` → `Me` | план | F-AUTH-10 |
| `POST /api/auth/me/password` | `{currentPassword: string \| null, newPassword}` → `204`; остальные сессии завершаются | план | F-AUTH-10 |
| `POST /api/auth/me/email` | `{newEmail, currentPassword?}` → `202`; письмо на новый адрес, смена — через `email/verify` | план | F-AUTH-10 |
| `POST /api/auth/me/phone` | `{phone, code}` (код с `purpose: 'ATTACH'`) → `Me` | план | F-AUTH-10 |
| `GET /api/auth/me/identities` | → `{method: SignInMethod, label: string, linkedAt: Instant}[]` | план | F-AUTH-10 |
| `DELETE /api/auth/me/identities/{method}` | → `204`; `409 LAST_SIGN_IN_METHOD` | план | F-AUTH-10 |
| `GET /api/auth/sessions` | → `{id, current: boolean, createdAt, lastSeenAt, device: string}[]` | план | F-AUTH-11 |
| `DELETE /api/auth/sessions/{id}` | → `204` | план | F-AUTH-11 |
| `POST /api/auth/sessions/revoke-others` | → `204` | план | F-AUTH-11 |
| `DELETE /api/auth/me` | `{confirmation: 'DELETE'}` → `204`; `409 SOLE_OWNER`, если пользователь — единственный владелец организации с другими участниками | план | F-AUTH-13 |

**Подсказки (D-31):** состояние тура хранится на сервере, по одной записи на пользователя, и не зависит от браузера и устройства.
- Новый пользователь (любой способ регистрации) получает `{active: true, seen: []}`; у пользователей, зарегистрированных раньше, записи нет — `GET /api/auth/me` отдаёт `{active: false, seen: []}`.
- `PUT /api/auth/me/tour` заменяет состояние целиком. `seen` — не больше 50 уникальных ключей по шаблону выше, иначе `400 VALIDATION_FAILED`. Повторы в `seen` сервер схлопывает. Нужны вход и CSRF, как у остальных изменений; меняет только собственное состояние.

## Организации
```ts
type Organization = {
  id: Uuid
  type: OrganizationType
  name: string
  legalName: string | null
  bin: string | null              // БИН, 12 цифр
  legalAddress: string | null
  contactEmail: string | null
  contactPhone: string | null
  verificationStatus: 'NOT_REQUIRED' | 'UNVERIFIED' | 'PENDING' | 'VERIFIED' | 'REJECTED'  // у кафе NOT_REQUIRED
  myRole: MembershipRole
  myPermissions: Permission[]
  version: number
  createdAt: Instant
  updatedAt: Instant
}
```
| Метод и путь | Тело → ответ | Право | Статус |
|---|---|---|---|
| `POST /api/organizations` | `{name, type}` → `201 Organization`; **временно (D-27, Q-01)** `type` (`CAFE` / `SUPPLIER`) передаётся явно: регистрация пока не принимает `accountType` и в `Me` его нет. Целевое поведение — тип из `accountType`, `type` в теле не передаётся | вход | изменение (временно: `type` передаётся) |
| `GET /api/organizations` | → `Page<Organization>`; сортировка `name`, `createdAt`, `joinedAt` | вход | есть |
| `GET /api/organizations/{orgId}` | → `Organization` | `ORGANIZATION_READ` | есть |
| `PATCH /api/organizations/{orgId}` | `{name?, legalName?, bin?, legalAddress?, contactEmail?, contactPhone?, version}` → `Organization` | `ORGANIZATION_UPDATE` | изменение |
| `POST /api/organizations/{orgId}/transfer-ownership` | `{membershipId}` → `204` | `ORGANIZATION_DELETE` | план (P1) |
| `DELETE /api/organizations/{orgId}` | → `204` | `ORGANIZATION_DELETE` | план (P1) |

Ошибки: `BIN_INVALID` (400), `BIN_TAKEN` (409, у поставщиков БИН уникален).

## Филиалы кафе
```ts
type Address = {
  city: 'ALMATY'
  street: string
  building: string
  unit: string | null              // офис или помещение
  comment: string | null           // как найти вход, где разгрузка
  location: { lat: number; lng: number } | null
}
type Branch = {
  id: Uuid
  name: string                    // «Кафе на Абая»
  address: Address
  deliveryZoneId: Uuid | null     // зона из справочника; null → расчёт не допускается (ограничение не известно)
  deliveryZoneName: string | null
  contactName: string | null
  contactPhone: string | null
  deliveryNotes: string | null
  isDefault: boolean
  archived: boolean
  version: number
}
```
| Метод и путь | Тело → ответ | Право | Статус |
|---|---|---|---|
| `GET /api/organizations/{orgId}/branches?archived=false` | → `Branch[]` (до 100, без пагинации) | `ORGANIZATION_READ` | план |
| `POST /api/organizations/{orgId}/branches` | `Omit<Branch, 'id' \| 'deliveryZoneName' \| 'archived' \| 'version'>` → `201 Branch` | `BRANCHES_MANAGE` | план |
| `PATCH /api/organizations/{orgId}/branches/{branchId}` | частичный `Branch` + `version` → `Branch` | `BRANCHES_MANAGE` | план |
| `POST /api/organizations/{orgId}/branches/{branchId}/archive` | → `Branch` | `BRANCHES_MANAGE` | план |
| `POST /api/organizations/{orgId}/branches/{branchId}/restore` | → `Branch` | `BRANCHES_MANAGE` | план |

Правила:
- Филиалы есть только у кафе; у поставщика — `404`.
- Филиал не удаляется, а архивируется: на него ссылается история закупок.
- Архивный филиал нельзя выбрать для новой закупки — `409 BRANCH_ARCHIVED`.
- **Филиал по умолчанию** (`G-12`, решение команды от 2026-11-06). Среди активных филиалов не больше одного с `isDefault: true` (частичный уникальный индекс). Первый активный филиал становится основным сам. При установке нового `isDefault` сервер снимает флаг со старого; флаг снимается только назначением другого филиала: `PATCH` с `isDefault: false` результата не имеет и отвечает `400 VALIDATION_FAILED` (поле `isDefault`), основной филиал меняется только установкой `isDefault: true` у другого.
- **Архивирование основного.** Пока есть другие активные филиалы, основной не архивируется: `409 BRANCH_IS_DEFAULT`. Сначала назначьте основным другой филиал (`PATCH` с `isDefault: true`).
- **Последний активный** филиал архивировать можно. Тогда основного нет, пока филиал не восстановят или не создадут новый; он станет основным как первый активный. История закупок сохраняется.
- **Без активного филиала** новый расчёт невозможен: нужна активная точка доставки. Черновик потребности создавать можно, `missingForCalculation` содержит `BRANCH` (см. [04](04-procurement.md)).
- Зону пользователь выбирает из справочника. Автоопределение по координатам — позже.

## Участники и приглашения
```ts
type Member = {
  membershipId: Uuid; userId: Uuid; displayName: string
  email: string | null; phone: string | null
  role: MembershipRole; branchScope: BranchScope; joinedAt: Instant; version: number
}
type Invitation = {
  id: Uuid; email: string | null; phone: string | null
  role: MembershipRole; branchScope: BranchScope
  status: 'PENDING' | 'ACCEPTED' | 'REVOKED' | 'EXPIRED'
  invitedBy: UserRef; createdAt: Instant; expiresAt: Instant
}
```
| Метод и путь | Тело → ответ | Право | Статус |
|---|---|---|---|
| `GET /api/organizations/{orgId}/members` | → `Page<Member>`; сортировка `displayName`, `role`, `joinedAt` | `MEMBERS_READ` | изменение (+`branchScope`, `phone`, `version`) |
| `PATCH /api/organizations/{orgId}/members/{membershipId}` | `{role?, branchScope?, version}` → `Member` | `MEMBERS_MANAGE` | план |
| `DELETE /api/organizations/{orgId}/members/{membershipId}` | → `204` | `MEMBERS_MANAGE`, или сам участник при выходе из организации | есть (выход из организации — план) |
| `POST /api/organizations/{orgId}/members` | `{email, role}` → `201 Member` — прямое добавление зарегистрированного пользователя | `MEMBERS_MANAGE` | есть, **удаляется** после приглашений: раскрывает, зарегистрирован ли e-mail |
| `GET /api/organizations/{orgId}/invitations?status=PENDING` | → `Page<Invitation>` | `MEMBERS_MANAGE` | план |
| `POST /api/organizations/{orgId}/invitations` | `{email?, phone?, role, branchScope}` → `201 Invitation`; письмо или SMS со ссылкой `/invite/{token}` | `MEMBERS_MANAGE` | план |
| `DELETE /api/organizations/{orgId}/invitations/{id}` | → `204` | `MEMBERS_MANAGE` | план |
| `GET /api/invitations/{token}` | без входа → `{organizationName, organizationType, role, invitedBy: string, expiresAt, status}` | — | план |
| `POST /api/invitations/{token}/accept` | → `200 Membership` | вход | план |

**Ошибки:**
| `code` | HTTP | Когда |
|---|---|---|
| `LAST_OWNER` | 409 | Попытка исключить или понизить последнего владельца |
| `ROLE_NOT_ALLOWED` | 403 | ADMIN назначает OWNER, или роль не подходит к типу организации |
| `ALREADY_MEMBER` | 409 | Пользователь уже участник |
| `INVITATION_EXPIRED` | 410 | Приглашение истекло или отозвано |
| `INVITATION_ALREADY_USED` | 409 | Приглашение уже принято |
| `INVITATION_RECIPIENT_MISMATCH` | 403 | Подтверждённые e-mail или телефон аккаунта не совпадают с адресатом приглашения |
| `ACCOUNT_TYPE_MISMATCH` | 409 | Аккаунт кафе принимает приглашение поставщика или наоборот (`K-5`) |
