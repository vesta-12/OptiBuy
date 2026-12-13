# Backend — архитектура и конвенции

**Статус:** каркас. Реализованы: безопасность (сессии, CSRF, CORS, actuator), единый формат ошибок, пагинация, тип `Money`, миграции и модуль `identity`. Остальные бизнес-модули — только границы (`package-info.java`) и контракты из этого документа.
Раздел «Контракты нереализованных модулей» — **предложение** для согласования (OPEN-08), а не принятое решение: он выведен из `docs/product/MVP_USER_STORIES_v1.0.md` и `MVP_FUNCTIONAL_SCOPE_v1.1.md` и ничего не добавляет сверх них.
Код: `backend/`. Запуск и переменные окружения — `backend/README.md`. План дальнейшей разработки — [backend-plan.md](backend-plan.md); он предлагает изменить карту модулей ниже (`A-1`).

## Стек и версии

Версии управляются BOM Spring Boot (переопределений нет), кроме Spring Modulith (его BOM подключён отдельно).

| Что | Версия | Почему |
|---|---|---|
| Java | 25 (OpenJDK 25.0.2) | Текущий LTS. Сборка и тесты проверены на 25.0.2. |
| Spring Boot | 4.1.2 | Стабильная линия 4.1, совместима с Java 17–25. Boot 4 = Spring Framework 7.0, Spring Security 7.1, Jackson 3 (пакеты `tools.jackson.*`), стартеры по технологиям. |
| Spring Data JPA / Hibernate ORM | 4.1.2 / 7.4.13 | Из Boot. Hibernate 7 маппит `record` как `@Embeddable` (проверено на `Money`). |
| Spring Session JDBC | 4.1.1 | Серверные сессии в PostgreSQL: сессия переживает перезапуск и работает на нескольких экземплярах, cookie не содержит данных пользователя. |
| Spring Modulith | 2.1.1 | В рантайме только `spring-modulith-api` (аннотации). `spring-modulith-starter-test` — проверка границ в тестах. Реестр событий, observability и actuator-интеграция не подключены: пока не нужны. |
| Flyway | 12.4.0 | Из Boot (`spring-boot-starter-flyway`, `flyway-database-postgresql`). Лицензия Apache 2.0, поддержка PostgreSQL 18 проверена тестами (`D-18`). |
| PostgreSQL | 18 (`postgres:18-alpine`) | В тестах и compose. Драйвер 42.7.14. |
| Hibernate Validator | 9.1.5 | Bean Validation 3.1 для DTO. |
| Tomcat | 11.0.27 | Из Boot. |
| Тесты | JUnit 6.0.3, Testcontainers 2.0.5 | Реальный PostgreSQL 18 и боевые миграции Flyway. |
| Maven | 3.10.0 через `./mvnw` | Глобальный Maven не нужен. |

## Модульный монолит

Одно приложение, одна БД, корневой пакет `kz.optibuy`. Бизнес-модули — прямые подпакеты; границы проверяет Spring Modulith (`ModularityTests`, `ApplicationModules.of(OptiBuyApplication.class).verify()`).

```
kz.optibuy
├─ OptiBuyApplication
├─ shared/                    @ApplicationModule(type = OPEN): все модули могут им пользоваться; сам не зависит ни от кого
│   ├─ api/                   ApiException, ApiExceptionHandler, ApiErrorController, ErrorCodes, ApiProblems,
│   │                         PageResponse, PageRequests
│   ├─ money/                 Money, разбор десятичных строк
│   ├─ measure/               единицы, количество, фасовка, цена, Tri, источник данных, тексты
│   └─ security/              SecurityConfig, SecurityProperties, ProblemSecurityHandlers, ProblemCorsProcessor
├─ identity/                  реализован минимально
│   ├─ (база)                 публичный контракт: AuthenticatedUser, Permission, MembershipRole, OrganizationType, OrganizationAccess
│   ├─ api/                   REST-контроллеры и DTO-records
│   ├─ service/               бизнес-логика, @Transactional, проверки доступа
│   └─ persistence/           JPA-сущности и Spring Data-репозитории
├─ optimization/              D-35: Optimizer (четыре плана: AS_IS, CHEAPEST, FEWER_DELIVERIES, MY_SUPPLIERS), OptimizerInput/OptimizerResult, правила доставки; engine/ — Pools (допустимость), Chooser (модель CP-SAT), Assembler, DeliveryMath
├─ files/                     D-32: картинки товаров (ProductImages, FilePurpose; api, service, persistence, storage/BlobStore)
├─ procurement/               D-33: корзина филиала (CartStore, Carts, CartCalculator), оформление (Checkouts), закупки (Purchases), повтор, тексты запросов
└─ reference, supplier, delivery, catalog, relationships    (catalog — также SaleUnit, CatalogOfferLookup; остальные — по своим разделам)
```

Правила:

1. **Базовый пакет модуля — его публичный контракт.** Подпакеты `api`, `service`, `persistence`, `engine` — внутренние: другой модуль не может ссылаться на них (Modulith это ловит и валит сборку).
2. **Чужие репозитории и сущности использовать нельзя.** Между модулями — только типы из базового пакета, идентификаторы (`UUID`) и неизменяемые записи. JPA-связей (`@ManyToOne`) между модулями нет; допустим столбец `uuid` и внешний ключ на уровне БД.
3. **Слои внутри модуля:** `api` → `service` → `persistence`. Контроллеры не обращаются к репозиториям. Бизнес-логика и проверка доступа — в `service`.
4. **Зависимости** записаны в `@ApplicationModule(allowedDependencies = …)`. Изменить их — правка `package-info.java`, таблицы ниже и `ModuleMapTests`.
5. Ни один класс не создаётся «на будущее»: пустых интерфейсов и заглушек нет. Новые модули пока состоят из описания границы. Исключение одно: `ProfileLocaleProvider` (`B0-04`), его разрешило поручение, реализация — `B1-02`.

### Карта модулей

Предложения `A-1` и `A-3` приняты командой 2026-11-15 (`D-27`).

| Модуль | Владеет | Публичная граница (базовый пакет) | Может зависеть от |
|---|---|---|---|
| `shared` | ошибки, деньги, единицы, i18n, технические средства | `api`, `money`, `measure`, `security` открыты всем | ничего |
| `staff` | служебные роли сотрудников платформы (оператор); журнал служебных действий — позже | `StaffAccess`, `StaffRole` | `shared` |
| `reference` | категории, характеристики, зоны доставки, типы документов | чтение справочников | `staff`, `shared` |
| `identity` | пользователи, сессии, организации, филиалы, участники, приглашения, служебный доступ | `OrganizationAccess`, `AuthenticatedUser`, `Permission`, роли | `reference`, `staff`, `shared` |
| `files` | метаданные файлов, хранилище байтов `BlobStore` (`optibuy.files.store=s3\|db`: MinIO или таблица `stored_file_blob`), загрузка и скачивание; первая функция — картинки товаров (`D-32`, `V009`) | `ProductImages`, `FilePurpose` (`FileAccessPolicy` для остальных назначений — позже) | `identity`, `shared` |
| `supplier` | профили поставщиков, контакты, верификация, заявки на профиль | справочник поставщиков | `identity`, `reference`, `files`, `staff`, `shared` |
| `delivery` | условия доставки и минимальный заказ | условия поставщика по зоне | `identity`, `supplier`, `reference`, `shared` |
| `catalog` | товары, предложения, сопоставление, импорт, документы поставщика; модерация товаров оператором (`verify`, `merge`), сгенерированный `sku` у товара поставщика; видимость для кафе по `D-32`: только `VERIFIED`-товары и их предложения, `UNREVIEWED` для кафе — `404` (заменяет правило `D-07`, по которому товар опубликованного поставщика был виден) | чтение товаров и предложений, `CatalogOfferLookup`, `SimilarProductLookup` и `ProductSimilarity` (похожие товары, `D-35`) | `identity`, `supplier`, `delivery`, `reference`, `files`, `staff`, `relationships`, `shared` |
| `relationships` | отметки кафе «мой поставщик» и «чёрный список» (`D-35`, `V012`, таблица `supplier_mark`); позже личные контакты и условия кафе | `SupplierMarksLookup` (`mine`, `blocked`), позже `PurchaseFacts` | `identity`, `supplier`, `delivery`, `reference`, `shared` (не `catalog`: `catalog` зависит от `relationships`, `D-35`) |
| `optimization` | оптимизатор оформления `Optimizer` (D-35), его неизменяемые входные и выходные записи | эти записи и `Optimizer.optimize` / `Optimizer.asIs` | `shared` |
| `procurement` | корзина филиала (D-33), предпросмотр и оформление, закупки, подзаказы, запросы, отметки, сохранённые закупки, повтор | идентификаторы закупок и подзаказов | все, кроме `files` |
| `sourcing` | поиск поставщика вне платформы (`D-36`, `V014`): заявки кафе, кандидаты, отметка «Написать», список приглашённых (HMAC), одно анонимное приглашение | нет: только REST (`docs/api/10-sourcing.md`) | `identity`, `reference`, `catalog`, `shared` (никто от него не зависит) |
| `analytics` | статистика и аналитика (`D-40`, `V017`): дневные факты о просмотрах и добавлениях в корзину, активное время кафе, псевдонимы, события продукта, оценки | нет: только REST (`docs/api/11-analytics.md`); слушает события `catalog` и `procurement` | `identity`, `supplier`, `catalog`, `procurement`, `reference`, `shared` (никто от него не зависит; вершина графа) |

`ModularityTests` сравнивает код с этой картой, `ModuleMapTests` закрепляет сами объявления и проверяет, что в них нет циклов. Большинство модулей пока пусты, поэтому фактических зависимостей мало: `identity` и `shared` не зависят ни от кого, кроме разрешённого.

**Модуль `staff` (`D-26`, `M-01`):** служебные роли, `StaffAccess` (`roleOf`, `requireOperator`: не сотрудник — `404`, как отсутствующий объект) и `StaffRole`; зависит только от `shared`, от него зависят `reference`, `identity`, `catalog`, `supplier`. Связи с `identity` нет: сотрудник — это `user_id` без внешнего ключа. Оператора назначают SQL (`D-27`, `backend/README.md`). Журнал служебных действий — позже.

**Файлы и модерация товаров (`D-32`, миграция `V009__files_and_product_moderation.sql`).** `files`: `POST /api/organizations/{organizationId}/files` (`multipart`, только назначение `PRODUCT_IMAGE`, тип по первым байтам, до 2 МБ) и `GET /api/files/{fileId}/content`; байты за `BlobStore` (`S3BlobStore` или `DbBlobStore`). Настройки `optibuy.files.store` (`db` по умолчанию) и `optibuy.files.s3.{endpoint,region,access-key,secret-key,bucket,path-style}`; env `OPTIBUY_FILES_STORE`, `OPTIBUY_FILES_S3_*` (ключи — только из окружения). `catalog` обращается к файлам через `ProductImages.requireOwnReadyImage` (чужой, не готовый или не картинка — одинаковый `400`). Поставщик ищет товар (`GET …/supplier/products/search`) или создаёт новый (`POST …/supplier/products`, фото обязательно, `sku` генерирует сервер), новый товар `UNREVIEWED`; оператор проверяет (`verify`) или объединяет (`merge`, предложения переходят к целевому товару). Демобаза: 19 категорий.

**Бренд — часть товара (`D-34`, миграция `V011__product_brand.sql`).** Правило названия и сравнения — в одном месте, `catalog.ProductNames` (`display(name, brand)` даёт `displayName`, `cleanBrand` чистит ввод, `key` — ключ сравнения без регистра, `ё`, кавычек и лишних пробелов; SQL проверки дубля повторяет его в `SupplierProductStore.key`). `POST …/supplier/products`: `brand` обязателен, если не `unbranded: true`; оба сразу — `400` на `brand`; живой товар той же категории с тем же названием и брендом (`VERIFIED` или свой `UNREVIEWED`) — `409 PRODUCT_ALREADY_EXISTS` с `productId`. Предложение с `productId` хранит бренд товара: `brand` в запросе — `400`; при создании, `PATCH`, подтверждении импорта и `merge` (`ProductModeration.moveOffers`) бренд предложения становится брендом товара; без товара остаётся собственный. Каталожные запросы (`OfferQueries`) отдают для привязанных предложений бренд товара. `merge` товаров с разными брендами — `409 BRAND_MISMATCH` (после проверки `version`, записей нет). В сопоставлении импорта при нескольких товарах с одним названием бренд строки выбирает нужный. Миграция выравнивает бренды существующих предложений по их товарам и добавляет индекс поиска дублей без `unique` (в данных могут быть дубли).

**Корзина как в магазине (`D-33`, миграция `V010__kaspi_cart.sql`).** Заменяет потребность в кг/л, расчёт вариантов, аналоги, лишний объём, свободные позиции и `revise` (`docs/api/04-procurement.md`). Разделы `M-05`, `M-08` и «Реализовано (`M-09`)» ниже описывают прежнюю модель: маршруты потребности, расчёта, оформления варианта, `revise` и запроса по открытой позиции удалены, закупки до D-33 читаются как `plan = LEGACY`.
* **Миграция.** `offer.sold_by_weight`, `weight_step`, `weight_min` (CHECK: на развес цена только за `KG`/`L`, шаг > 0, минимум ≥ шага). Старые потребности (`DRAFT`/`CALCULATED`/`RECALCULATION_REQUIRED`) стали `ABANDONED` и не показываются; новые статусы `ACTIVE` (одна на филиал, уникальный индекс) и `ABANDONED`. Таблица `cart_line (cart_id, offer_id, quantity numeric(12,3), position)`, `unique(cart_id, offer_id)`. В `purchase`: `calculation_id`, `variant_id`, `variant_snapshot` стали необязательными; `plan` (`AS_IS`/`FEWER_DELIVERIES`/`LEGACY`), `totals`, `saved_title/saved_at/saved_by_user_id`. Старые таблицы остаются.
* **`catalog`.** `SaleUnit` (базовый пакет): `PACK` (метка из упаковки) или `WEIGHT` (`unit`, `step`, `min`); `saleUnitPrice` — цена одной единицы (за упаковку; цена за единицу × содержимое; неизвестная — `null`). Считает `SaleUnits`, поле есть у `Offer` кафе и `SupplierOffer`; `OfferInput` принимает `soldByWeight`, `weightStep` (по умолчанию 0,1), `weightMin` (по умолчанию шаг). `CatalogOfferLookup`: `visibleOffersByIds` (видимость — то же правило, что в каталоге), `visibleOffersFor` (альтернативы: тот же товар, точное совпадение), `stubsOf` (название и поставщик снятого предложения, чтобы строка осталась с `problem`).
* **`optimization`.** `Optimizer.optimize(OptimizerInput) → OptimizerResult(plans, recommended, notProvenOptimal)`: четыре плана в порядке `AS_IS`, `CHEAPEST`, `FEWER_DELIVERIES`, `MY_SUPPLIERS` (`D-35`); подробности — раздел «Оптимизатор оформления (D-35)» в конце файла.
* **`procurement`.** `CartController` (`…/cart`, `…/cart/lines/{offerId}`, `…/cart/checkout-preview`, `…/cart/checkout`), `CartStore` (JDBC), `CartCalculator` (текущие цены, правила доставки, планы, отпечаток SHA-256), `Checkouts`, `Purchases` (сохранение, `q`, `sort=savedAt`), `PurchaseRepeats` (в активную корзину, `skipped`). Оформление — одна транзакция под блокировкой корзины; `Idempotency-Key`, операция `procurement.cart-checkout`. Тексты запросов: «Название (бренд) — N × единица» / «Название — 2,5 кг» (`RequestTexts`).
* **Принятые мелочи, где контракт молчит.** Зона доставки `NO` или `UNKNOWN` даёт доставку `UNKNOWN/ZONE_UNKNOWN`; `repeat` отвечает `200`; строка снятого предложения отдаётся с `saleUnit = {PACK, label: ""}` и `problem = UNAVAILABLE`; итог плана `null`, если неизвестна цена или доставка (минимальный заказ на итог не влияет); количество в запросе — десятичная строка.

**Сохранённые расчёты** (до D-33) лежат в таблице `calculation` модуля `procurement` (`V007`, временно по `D-27`): `procurement` запускает расчёт и хранит его результат снимком, `optimization` остаётся без БД (`A-3`).

### Обратные вызовы

`SupplierRelationLookup` (обратный вызов `catalog` ← `relationships`) снят решением `D-35`: `relationships` стоит ниже `catalog` и даёт ему `SupplierMarksLookup` напрямую; «опубликован ли поставщик» `relationships` узнаёт у `supplier.SupplierDirectory`.

Нижний модуль не знает о верхнем. Если ему нужны данные сверху, он объявляет интерфейс в своём базовом пакете, а верхний модуль его реализует. Зависимость идёт снизу вверх только в рантайме, в коде она направлена как обычно, поэтому цикла между модулями нет.

| Контракт | Владелец | Реализует | Зачем | Когда |
|---|---|---|---|---|
| `PurchaseFacts` | `relationships` | `procurement` | факты вроде `lastPurchaseAt` | `B4-02` |
| `FileAccessPolicy` | `files` | `supplier` (`VERIFICATION`, `LOGO`), `catalog` (`DOCUMENT`, `PRICE_LIST`) | кто может скачать файл | `B0-11` и задачи этих модулей |

Интерфейсов в коде пока нет: они появятся вместе с первым использованием. Правила на это время:

- **Цикл между бинами.** Интерфейс убирает цикл между модулями, но не между бинами. Если адаптер зависит от фасада, который вызывает этот же интерфейс, контекст не поднимется. Адаптер использует отдельный узкий сервис чтения. Цикл через конструкторы падает всегда, цикл через сеттеры и поля прячет `spring.main.allow-circular-references`. Этот флаг и `@Lazy` не применять, чтобы скрыть цикл. `ArchitectureRulesEffectivenessTests` показывает эти случаи на примерах.
- **`FileAccessPolicy`.** На каждое назначение файла одна реализация. Назначение без реализации — отказ, а не разрешение.

### Независимость решателя (`A-3`)

`optimization` зависит только от `shared`. Входные и выходные записи лежат в базовом пакете `kz.optibuy.optimization`: Spring Modulith показывает другим модулям только его. Там же будет одна точка входа: внутренний `optimization.engine` другим модулям не виден. `procurement` собирает вход и вызывает её.

`optimization.engine` — обычная Java. Правило `ArchitectureRulesTests.theSolverEngineIsPlainJava` разрешает только `java.lang`, `java.util`, `java.math`, `java.time`, сам пакет, базовый пакет `optimization` (записи и точка входа, но не его подпакеты), `shared.money` и `shared.measure`. Всё остальное запрещено: Spring, JPA, Hibernate, JDBC, HTTP, другие модули. Единственная сторонняя библиотека, разрешённая в `engine`, — Google OR-Tools (`com.google.ortools..`, `D-35`).

Ограничения правила. В пакете пока лежит только `package-info`, поэтому на реальном коде правило заработает с `B2-02`; что оно ловит нарушения, показано на примерах в `archfixture`. Оно видит только прямые зависимости: сам `Money` несёт аннотации JPA и Jackson. Алгоритм, положенный в другой пакет, оно не увидит.

### Как модуль проверяет доступ к данным организации

`organizationId` из запроса — **не доказательство доступа**. Каждая операция над данными организации начинается с `OrganizationAccess.require(...)`, а вложенный ресурс ищется по паре (`id` **и** `organizationId`) — иначе пользователь доберётся до чужого объекта подбором id (IDOR).

```java
@Transactional(readOnly = true)
CartView get(UUID organizationId, UUID cartId, UUID userId) {
    access.require(organizationId, userId, Permission.ORGANIZATION_READ); // 404, если не участник; 403, если нет права
    return carts.findByIdAndOrganizationId(cartId, organizationId)        // не findById(cartId)!
            .map(CartView::from)
            .orElseThrow(() -> ApiException.notFound("Cart not found"));
}
```

`require` отвечает **404 NOT_FOUND** тем, кто не участник организации (ответ тот же, что для несуществующей организации — существование чужих организаций не раскрывается), и **403 ACCESS_DENIED** участнику без нужного права. Новые права (например, `CART_EDIT`) добавляются в `Permission` и в `MembershipRole` — модуль `identity` владеет моделью прав.

## Безопасность

### Сессии

* Серверные сессии Spring Session JDBC в PostgreSQL. Таблицы `spring_session`, `spring_session_attributes` создаёт **только** Flyway (`V001__spring_session.sql`, копия `schema-postgresql.sql` из spring-session-jdbc); `spring.session.jdbc.initialize-schema=never`.
* Таймаут: 12 часов **неактивности** (скользящее окно; каждый запрос продлевает сессию). Абсолютного срока жизни нет — см. «Открытые решения».
* В сессии лежит `SecurityContext` с `AuthenticatedUser` (`id`, `email`, `displayName`). Хеш пароля там не хранится: поле `transient` и стирается `eraseCredentials()` (тест читает байты сессии из БД). Имя принципала сессии (`principal_name`, `VARCHAR(100)`) — **id пользователя**, а не e-mail (e-mail бывает длиннее 100 символов).
* Права в сессию не копируются: роль в организации проверяется по БД на каждый запрос, поэтому исключение участника действует немедленно.

### Cookie

| Cookie | Атрибуты | Назначение |
|---|---|---|
| `OPTIBUY_SESSION` | `HttpOnly`, `SameSite=Lax`, `Secure` (env `SESSION_COOKIE_SECURE`, по умолчанию `true`), `Path=/`, без `Max-Age` | Идентификатор сессии. Настраивается `server.servlet.session.cookie.*`; Spring Boot передаёт эти свойства в Spring Session только при запуске во встроенном сервере (в MockMvc-тестах имя cookie `SESSION` — поэтому имя и атрибуты проверяет `RealServerTests` по реальному HTTP). |
| `XSRF-TOKEN` | не `HttpOnly` (SPA должен прочитать), `SameSite=Lax`, `Secure` (тот же флаг), `Path=/` | CSRF-токен (double submit). |

Локальный стенд без HTTPS: `SESSION_COOKIE_SECURE=false`. В любом другом окружении — `true`.

### CSRF для SPA

Все `POST/PUT/PATCH/DELETE` требуют заголовок `X-XSRF-TOKEN`, равный значению cookie `XSRF-TOKEN` — **включая** регистрацию, вход и выход. Без него — `403 CSRF_INVALID`.

1. При старте приложения: `GET /api/auth/csrf` (`credentials: 'include'`). Ответ `{headerName, parameterName, token}`; cookie `XSRF-TOKEN` устанавливается в том же ответе. `token` — то же значение, что в cookie.
2. Каждый запрос, меняющий состояние: заголовок `X-XSRF-TOKEN: <значение cookie>` (или `token` из шага 1).
3. **Вход меняет токен:** ответ `POST /api/auth/login` приходит с новым `Set-Cookie: XSRF-TOKEN=…` и новым идентификатором сессии. После входа SPA читает cookie заново.
4. **Выход удаляет токен:** после `POST /api/auth/logout` (204) cookie `XSRF-TOKEN` удалён; перед следующим изменяющим запросом снова `GET /api/auth/csrf`.
5. На `403 CSRF_INVALID` — один раз обновить токен (`GET /api/auth/csrf`) и повторить запрос.

Пример (`curl`, `SESSION_COOKIE_SECURE=false`):

```bash
curl -c jar -b jar http://localhost:8080/api/auth/csrf
TOKEN=$(awk '$6=="XSRF-TOKEN"{print $7}' jar | tail -1)
curl -c jar -b jar -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' -H "X-XSRF-TOKEN: $TOKEN" \
  -d '{"email":"user@example.com","password":"…"}'
```

Почему не `CsrfAuthenticationStrategy` из Spring: с cookie-репозиторием он только удаляет cookie (заново читает старый токен из запроса) и новый токен не выдаёт. Здесь после входа выдаётся новый токен в том же ответе (`SecurityConfig.sessionAuthenticationStrategy`).

### Вход и выход

* `POST /api/auth/login` обрабатывает контроллер (`AuthController`) по схеме Spring Security «storing the authentication manually»: `AuthenticationManager` (`DaoAuthenticationProvider` + `UserDetailsService` из `identity`) → стратегия сессии → новый `SecurityContext` → `HttpSessionSecurityContextRepository.saveContext`. Стратегия сессии = смена id сессии (защита от фиксации сессии) + новый CSRF-токен.
* Неизвестный e-mail и неверный пароль дают **одинаковый** ответ `401 INVALID_CREDENTIALS` (тест сравнивает тела ответов); `DaoAuthenticationProvider` выравнивает время ответа.
* `POST /api/auth/logout` — фильтр Spring Security: инвалидирует сессию, удаляет cookie сессии и CSRF, отвечает 204 (повторный вызов без сессии тоже 204).
* Пароли: `DelegatingPasswordEncoder` (bcrypt, префикс `{bcrypt}`), хеш никогда не возвращается и не логируется; `toString()` DTO с паролем скрывает пароль.
* **Ограничение пароля:** минимум 12 символов, максимум **72 байта в UTF-8** (предел bcrypt: Spring Security 7 отказывает на более длинном вводе исключением, а не обрезает). Более длинный пароль получает `400 VALIDATION_FAILED` с `errors[].field = password`. Для 128 символов нужен другой алгоритм (Argon2id) — см. «Открытые решения».

### Правила доступа

| Запрос | Доступ |
|---|---|
| `POST /api/auth/register`, `POST /api/auth/login`, `GET /api/auth/csrf` | без входа |
| `POST /api/auth/logout` | фильтр Spring Security (CSRF обязателен) |
| любой другой `/api/**` | только вошедший пользователь |
| всё остальное (в т.ч. `/actuator/**` на основном порту) | `denyAll` (401 анониму, 403 вошедшему) |

Форм-логина, HTTP Basic и сгенерированного пароля нет. Запрос, отклонённый фильтрами, не создаёт сессию (`NullRequestCache`).
Заголовки: стандартные Spring Security (`Cache-Control: no-store`, `X-Content-Type-Options`, `X-Frame-Options: DENY`) и `Content-Security-Policy: default-src 'none'; frame-ancestors 'none'`.

### CORS

По умолчанию кросс-доменный доступ выключен: фронтенд ходит через same-origin прокси (`/api/**`), ни один ответ не содержит `Access-Control-*`. Если нужен прямой вызов из браузера — `CORS_ALLOWED_ORIGINS=https://app.example.kz,https://…` (точные origin; `*` запрещён, приложение не стартует). Для `/api/**` разрешены: `GET, POST, PUT, PATCH, DELETE`, заголовки `Content-Type`, `X-XSRF-TOKEN`, `Idempotency-Key` и `X-Request-Id`, credentials, `Max-Age` 1 час. Скриптам открыты `Retry-After` и `X-Request-Id` (`Access-Control-Expose-Headers`). Запрос с другого origin, заголовка или метода вне списка получает `403 ACCESS_DENIED` в формате problem+json (`ProblemCorsProcessor`; стандартный текст Spring «Invalid CORS request» заменён). Разрешён и `Idempotency-Key` (`B0-07`). Новый заголовок добавляется в `SecurityConfig.corsConfigurationSource`. Cookie `SameSite=Lax` не отправляются при запросах с другого *сайта* (не origin), поэтому работает схема «одно семейство доменов» либо прокси.

### Actuator

* Отдельный порт `management.server.port` (env `MANAGEMENT_PORT`, по умолчанию 8081); наружу (compose) он не публикуется.
* Включены только `health` и, только на чтение, `metrics` (`B0-10`): `management.endpoints.access.default=none`, `exposure.include=health,metrics`, `show-details=never`, пробы `/actuator/health/liveness` и `/readiness`.
* Отдельная цепочка `SecurityFilterChain` для `EndpointRequest.toAnyEndpoint()`: разрешены только `HealthEndpoint` и `MetricsEndpoint`, остальное `denyAll`. Метрики не публикуются наружу вместе с портом.
* На основном порту `/actuator/**` недоступен (401). Проверено `RealServerTests`.
* Healthcheck контейнера (в JRE-образе нет `curl`): `bash -c "exec 3<>/dev/tcp/127.0.0.1/8081 && printf 'GET /actuator/health HTTP/1.0\r\n\r\n' >&3 && grep -q '\"status\":\"UP\"' <&3"` (проверено в собранном образе под непривилегированным пользователем).

### Секреты и конфигурация

Секреты — только из окружения: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` без значений по умолчанию в `application.yml`. `spring.jpa.hibernate.ddl-auto=validate`, `open-in-view=false`. Язык ответа выбирается для каждого запроса, см. [«Язык ответа»](#язык-ответа).

| Переменная | По умолчанию | Назначение |
|---|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | — (обязательны) | PostgreSQL |
| `SESSION_COOKIE_SECURE` | `true` | флаг `Secure` обеих cookie |
| `CORS_ALLOWED_ORIGINS` | пусто | список origin через запятую |
| `MANAGEMENT_PORT` | `8081` | порт actuator |
| `LOG_FORMAT` | `ecs` | формат логов: `ecs`, `logstash`, `gelf` (JSON с маскированием) или `kz.optibuy.shared.logging.MaskedTextLogFormatter` (текст с маскированием) |
| `SERVER_PORT` | `8080` | порт API (стандартная переменная Boot) |

За TLS-терминирующим прокси добавьте `SERVER_FORWARD_HEADERS_STRATEGY=native` (чтобы `request.isSecure()` отражал HTTPS). Флаги `Secure` cookie от этого не зависят.

## Формат ошибок

Неверный тип JSON и значение перечисления — `MALFORMED_REQUEST`, как велит контракт: Jackson настроен строго (`application.yml`, `StrictJsonConfig`). `0.5` не станет числом `0`, `0` не станет первой константой, `5` не станет текстом. Поэтому поле `BigDecimal` в запросе использовать нельзя: оно отвергает `"12.5"`. Только `Money` и `Quantity`.

Любая ошибка — RFC 9457 `application/problem+json` с дополнительными полями `code` (стабильная строка UPPER_SNAKE) и, для валидации, `errors: [{field, message}]`. Один `@RestControllerAdvice` (`ApiExceptionHandler`, наследует `ResponseEntityExceptionHandler`), одно исключение `ApiException` (статус + код + сообщение, статические фабрики, необязательные поля и заголовки), для ошибок фильтров — `ProblemSecurityHandlers`, для ошибок контейнера и отклонённых firewall запросов — `ApiErrorController`. Стек, SQL и тексты исключений клиенту не уходят: 500 — общее сообщение, подробности в логе сервера. `Content-Type: application/problem+json` независимо от `Accept`.

```json
{
  "detail": "Запрос не прошёл проверку",
  "instance": "/api/auth/register",
  "status": 400,
  "title": "Bad Request",
  "code": "VALIDATION_FAILED",
  "errors": [
    { "field": "displayName", "message": "Поле не должно быть пустым" },
    { "field": "email", "message": "Неверный формат e-mail" },
    { "field": "password", "message": "Пароль должен содержать не менее 12 символов" }
  ]
}
```

```json
{
  "detail": "The last owner of an organization cannot be removed",
  "instance": "/api/organizations/01a1…/members/01a1…",
  "status": 409,
  "title": "Conflict",
  "code": "LAST_OWNER"
}
```

Поле `type` не выдаётся (по RFC 9457 это `about:blank`); `title` — стандартная фраза статуса; `errors` отсортированы по полю и сообщению.

| `code` | HTTP | Когда |
|---|---|---|
| `VALIDATION_FAILED` | 400 | не прошла Bean Validation, неверный тип параметра/пути (например, не UUID), нет обязательного параметра; `errors[]` заполнен |
| `MALFORMED_REQUEST` | 400 | тело отсутствует, не JSON или значение неверного типа/enum |
| `INVALID_SORT` | 400 | сортировка по свойству, которого нет в списке разрешённых (`?sort=`) |
| `BAD_REQUEST` | 400 | прочие ошибки клиента (например, запрос отклонён firewall) |
| `UNAUTHENTICATED` | 401 | нужен вход |
| `INVALID_CREDENTIALS` | 401 | неверный e-mail или пароль (один и тот же ответ) |
| `ACCESS_DENIED` | 403 | участник организации без нужного права; запрос вне `/api` |
| `CSRF_INVALID` | 403 | нет или неверный `X-XSRF-TOKEN` |
| `NOT_FOUND` | 404 | ресурса нет **или** он принадлежит чужой организации |
| `METHOD_NOT_ALLOWED` / `NOT_ACCEPTABLE` / `UNSUPPORTED_MEDIA_TYPE` / `PAYLOAD_TOO_LARGE` | 405 / 406 / 415 / 413 | ошибки протокола; `413` — тело больше `optibuy.security.max-body-size` (1 МБ, кроме `multipart`), до Spring Security (`B0-08`) |
| `EMAIL_TAKEN` | 409 | e-mail уже зарегистрирован |
| `ALREADY_MEMBER` | 409 | пользователь уже участник организации |
| `LAST_OWNER` | 409 | нельзя исключить последнего владельца |
| `CONCURRENT_MODIFICATION` | 409 | оптимистическая блокировка (`@Version`): объект изменили параллельно |
| `CONFLICT` | 409 | нарушение ограничения БД, которое никто не обработал явно (без деталей) |
| `IDEMPOTENCY_KEY_REUSED` | 422 | тот же `Idempotency-Key` с другим запросом (`shared.idempotency`, `B0-07`) |
| `RATE_LIMITED` | 429 | слишком часто, заголовок `Retry-After`; поднимает `shared.ratelimit` (`B0-08`) |
| `INTERNAL_ERROR` | 500 | непредвиденная ошибка |

Модульные коды (`EMAIL_TAKEN`, …) определяет модуль, который их выбрасывает; новый код добавляется сюда. Существующий код не меняет смысл.

### Как поднять ошибку

```java
throw ApiException.conflict("LAST_OWNER", "The last owner of an organization cannot be removed");   // текст клиенту — ключ LAST_OWNER
throw ApiException.notFound("Membership not found").withMessage("NOT_FOUND.membership");             // другой текст того же кода
throw ApiException.of(HttpStatus.FORBIDDEN, "EMAIL_NOT_VERIFIED", "Confirm your e-mail first");
throw ApiException.gone("INVITATION_EXPIRED", "The invitation has expired");
throw ApiException.conflict("CART_CHECKED_OUT", "Already checked out").withProperty("purchaseId", purchaseId);
throw ApiException.rateLimited(Duration.ofSeconds(30));   // заголовок Retry-After: 30
```

* Строка в фабрике — для разработчика и лога, клиенту она не уходит. Клиент получает текст из бандлов по коду или по ключу из `withMessage`.
* `of` принимает статусы 4xx и 5xx, кроме 500, и код в `UPPER_SNAKE`. Непредвиденный сбой не оборачивают: он сам станет общим `500 INTERNAL_ERROR` с подробностями в логе. Другие 5xx через `ApiException` пишутся в лог. Код модуля объявляет сам модуль; `ErrorCodes` хранит только общие. `ARCHIVED_REFERENCE` (409) теперь выбрасывается с полем `entity` (`ReferenceEntity`): архивная категория, зона, товар (в том числе при `merge`), профиль.
* `withProperty` добавляет поле, описанное в контракте кода. Значение — строка, `int` или `long`, логическое, UUID, enum (уходит его имя) или коллекция из них. Дробных чисел нет: деньги в API — строки. Строка уходит как есть, поэтому она должна быть безопасна для клиента, как и сообщение. Стандартные поля (`type`, `title`, `status`, `detail`, `instance`, `code`, `errors`) заменить нельзя.
* `null` не принимается. Если значение необязательное, сначала проверить его и не вызывать `withProperty`, иначе вместо бизнес-ошибки получится 500.
* `withHeader` работает по разрешающему списку, сейчас в нём только `Retry-After` с целым числом. Причина: многие заголовки меняют больше, чем кажется. Например, при `Pragma` или `Expires` Spring Security не ставит `no-store`.
* Ошибка в этих аргументах — это ошибка программиста: `IllegalArgumentException` и общий `500 INTERNAL_ERROR`.
* `rateLimited` требует задержку, потому что контракт требует `Retry-After`: целые секунды с округлением вверх, `0` допустим.
* Ограничение: статус, выставленный не через `ApiException` (`sendError`, `ResponseStatusException`), получает код из `ErrorCodes.defaultFor`. Для 429 это `RATE_LIMITED`, но без `Retry-After`, поэтому `B0-08` должна поднимать `rateLimited`. Для 410 и 422 общего кода нет, там будет `BAD_REQUEST`: эти статусы поднимают только через `ApiException`.

**Что есть сейчас.** `idempotencyKeyReused()` вызывает `shared.idempotency` (`B0-07`), `rateLimited()` — `shared.ratelimit` (`B0-08`). Бизнес-ошибки `410` и поля вроде `purchaseId` появятся с модулями. Ошибки фильтров безопасности через `ApiException` не проходят, их пишет `ProblemSecurityHandlers`.

### Язык ответа

Языки — русский и казахский (`D-17`), английский не выбирается (единственное исключение — `title`, см. раздел об ошибках в `docs/api/README.md`). `ApiLocaleResolver` выбирает язык так:

1. Лучший поддерживаемый язык из `Accept-Language`: по весу `q`, при равном весе — по порядку. Регион отбрасывается (`kk-KZ` → `kk`).
2. Язык профиля через `ProfileLocaleProvider`. **Сейчас реализации нет:** сохранённый язык появится в `B1-02`, до этого шаг пропускается.
3. Русский.

Исключённый через `q=0` язык не выбирается, пока есть другой, даже если указан его регион: `ru;q=0` и `ru-RU,ru;q=0` дают `kk`. Если исключено всё, ответ на русском, 406 не отправляется. `*` языка не выбирает. Неверный или пустой элемент заголовка пропускается, остальные работают, читаются первые 32 элемента. Выбор заголовка или профиля хранится на время запроса; «в профиле ничего нет» не хранится: тот же запрос может выполнить вход.

На ошибках стоят `Content-Language` (язык, на котором реально пришёл `detail`) и `Vary: Accept-Language`. Переводятся `detail` и `errors[].message`. `code`, значения полей и `title` (стандартная фраза HTTP) не переводятся.

**Тексты:** `messages_ru.properties`, `messages_kk.properties`, UTF-8. Ключ — код ошибки или `КОД.вариант`. Для полей — имя ограничения (`NotBlank`) или `Ограничение.поле` (`Size.password`). `Size` говорит о максимуме, поэтому поле с `@Size(min)` требует своего ключа на обоих языках: это проверяет тест для полей запросов, параметры методов он не видит. Текст с аргументами проходит через `MessageFormat`: числа пишутся как `{1,number,#}`. Апострофов в текстах нет: это проверяет тест. Код в вызове фабрики — литерал или константа с именем, равным значению; ключ `withMessage` — только литерал. Другое тест не пропустит, потому что не увидит значения. Он же сверяет число аргументов `withMessage` с текстом.

**Если текста нет.** Нет на казахском — ответ на русском. Нет на русском — это ошибка: `MessageBundleTests` находит коды, ключи и ограничения прямо в коде и валит сборку. Если такой случай или текст, который не форматируется, всё же дойдёт до клиента, он получит общий текст с верным статусом, а в логе будет запись. Ключ и английский текст клиенту не уходят.

**Новая ошибка:** добавить код, строку в `messages_ru.properties`, по возможности в `messages_kk.properties`. Если казахского текста пока нет, добавить ключ в `NOT_TRANSLATED_TO_KAZAKH` в `MessageBundleTests`.

**Перевод на казахский — черновик,** его не проверял носитель языка, утверждения нет (`K-2`). Клиент с `kk` в заголовке получает его уже сейчас, поэтому до production перевод нужно утвердить.

## Проверка версии

`@Version` сравнивает версию при записи с версией **загруженной** строки. Сервер загружает текущую строку, поэтому без явной проверки клиент со старой копией молча перезаписывает чужие изменения. Поэтому у изменяемого объекта:

```java
@Transactional
public Organization rename(UUID organizationId, UUID userId, String name, long clientVersion) {
    access.require(organizationId, userId, ORGANIZATION_UPDATE);                 // сначала доступ: чужой не узнает версию
    Organization organization = ...;                                             // загружена в этой транзакции
    VersionCheck.require(clientVersion, organization.getVersion());              // 409 CONCURRENT_MODIFICATION
    organization.rename(name);                                                   // та же управляемая сущность
    return organizations.saveAndFlush(organization);                             // гонку после проверки остановит @Version
}
```

Любое различие даёт `409`, в том числе версия «из будущего». Проверка не заменяет `@Version`: два запроса могут пройти её одновременно, и второго останавливает база, что тоже даёт `409`. В запросе: `@NotNull @PositiveOrZero Long version`. Сейчас подключено к `PATCH /api/organizations/{id}`. Новый `PATCH` или `PUT` реестр проверит сам: повторит запрос с устаревшей версией.

## Идемпотентность

Операция, которую нельзя выполнить дважды, принимает `Idempotency-Key` и выполняется через `shared.idempotency.Idempotency`. Правила `G-11` приняты как `D-21` (2026-11-11), подробности — [B0-07](../development/tasks/B0-07.md).

```java
@PostMapping("/api/organizations/{orgId}/carts/{cartId}/checkout")
ResponseEntity<byte[]> checkout(@PathVariable UUID orgId, @PathVariable UUID cartId, @RequestBody @Valid CheckoutRequest body,
        @AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest http) {
    return idempotency.execute(IdempotentRequest.from(http, user.id(), "procurement.checkout"),
            () -> access.require(orgId, user.id(), Permission.CHECKOUT),          // до поиска ключа и перед повтором
            () -> ResponseEntity.status(HttpStatus.CREATED).body(checkout.run(orgId, cartId, body)));
}
```

- **Одна транзакция.** `execute` открывает её сам и не вызывается внутри другой. Операция присоединяется к ней (`@Transactional` по умолчанию). **`REQUIRES_NEW` внутри операции запрещён:** он зафиксировал бы изменения отдельно от ключа.
- **Область ключа:** пользователь из сессии, имя операции из кода (`модуль.действие`), ключ. **Отпечаток:** метод, путь, строка запроса, сырые байты тела.
- **Ответы:** тот же запрос — сохранённый ответ байт в байт; другой отпечаток — `422 IDEMPOTENCY_KEY_REUSED`; нет заголовка или он не UUID — `400 BAD_REQUEST`; тот же запрос ещё выполняется дольше `wait-timeout` — `409 CONCURRENT_MODIFICATION`.
- **Что повторяется:** статус, `Location`, JSON-тело. Операция возвращает объект, а не строку или байты. Свои заголовки, кроме `Location`, ставить нельзя: повтор их не вернул бы.
- **Сохраняется только успех.** Исключение откатывает операцию и ключ, поэтому временный сбой не запоминается.
- **Ответ строится после записи в базу** (`saveAndFlush`, как в `OrganizationService`): ответ сохраняется до коммита, и поля, которые база или Hibernate заполняют при flush, иначе в нём не появились бы. Ошибка на коммите всё равно откатит и операцию, и ключ.
- **Права проверяются до поиска ключа и ещё раз, когда ключ решён:** перед операцией (захват мог ждать откатившуюся транзакцию) или перед повтором. Бывший участник получает `404`, а не сохранённый ответ и не выполненную операцию. Перед повторной проверкой контекст JPA очищается, чтобы она прочитала базу заново.
- **В `authorize` — только членство и право.** Условие на состояние данных (корзина ещё черновик, импорт не опубликован) — в `operation`. В `authorize` оно отказывало бы каждому повтору после первого успеха.
- **Тело — только `@RequestBody` или `HttpEntity`**, и `IdempotentRequest.from` вызывается в методе контроллера. Форма или multipart с ключом дают `500` при первом же вызове: иначе тело не попало бы в отпечаток.
- **Свой уникальный инвариант всё равно нужен** (`UNIQUE(purchase.cart_id)`): после срока хранения текст ключа снова свободен.
- **Реестр маршрутов:** запись такого маршрута шлёт `Idempotency-Key`, а матрица для каждой проверки берёт новый ключ. Иначе отказ после успеха оказался бы повтором. Сделать вместе с первым боевым маршрутом (`B1-18`, `B2-08`).
- **Настройки** `optibuy.idempotency.*`: `retention` (`PT24H`), `wait-timeout` (`PT3S`; ждущий запрос держит соединение пула), `cleanup.enabled`, `cleanup.interval` (`PT15M`), `cleanup.batch-size` (1000). В тестах очистка выключена.

## Лимиты частоты
`kz.optibuy.shared.ratelimit` (`B0-08`, решения `D-22`, подробно — `tasks/B0-08.md`).

- **Алгоритм:** фиксированное окно в таблице `rate_limit_counter`; окно и «сейчас» — по часам PostgreSQL, поэтому экземпляры согласны. Один `INSERT … ON CONFLICT DO UPDATE` на счётчик: два запроса не займут одно последнее место ни на одном, ни на разных экземплярах.
- **Использование:** политику взять в конструкторе (`rateLimiter.policy("auth-login-ip")`, ненастроенная останавливает запуск), до работы и **вне транзакции** вызвать `rateLimiter.acquire(policy.subject(value), …)`. Все счётчики запроса — одна короткая транзакция в фиксированном порядке; отказ откатывает все и поднимает `429 RATE_LIMITED` с `Retry-After` до конца самого длинного полного окна. Занятый дольше `lock-timeout` счётчик — тоже отказ (`Retry-After: 1`), ошибка базы — `500`: непроверенный запрос не проходит.
- **Субъект** хранится как HMAC-SHA256 с `RATE_LIMIT_SECRET` (обязателен, ≥ 32 байт); e-mail и IP в базе и журнале нет.
- **IP клиента** — `ClientAddress.of(request)`: адрес соединения, а `X-Forwarded-For` — только от `TRUSTED_PROXIES`, справа налево; IPv6 по `/64`. `server.forward-headers-strategy: none`. Прокси Nitro заменяет `X-Forwarded-For` адресом своего сокета и сам ограничивает тело кроме `multipart` (`NUXT_API_MAX_BODY_BYTES`, равен `MAX_REQUEST_BODY_SIZE`). В `TRUSTED_PROXIES` — один адрес прокси, не подсеть. Балансировщик перед Nitro потребует доверенного звена (`B0-12`).
- **Политики:** `auth-login-ip` 50 / 15 мин, `auth-login-email` 10 / 15 мин (нормализованный e-mail, есть аккаунт или нет), `auth-register-ip` 10 / 1 ч. Считаются после CSRF и валидации, до пароля. `sourcing-search-org` 20 / 1 ч (`D-36`, субъект — id организации, `RATE_LIMIT_SOURCING_LIMIT`, `RATE_LIMIT_SOURCING_WINDOW`): берётся после проверки доступа и `503`, до работы, вне транзакции — чужой id организации не тратит чужой лимит.
- **Очистка** `RateLimitCleanup`: пакетами, `SKIP LOCKED`, только окна, закончившиеся по часам базы; выключается `RATE_LIMIT_CLEANUP_ENABLED=false` (в тестах выключена).
- **Идемпотентность:** лимит берётся до `Idempotency.execute`; повтор с тем же ключом считается как обычный запрос.

## Письма и SMS
`kz.optibuy.shared.outbound` (`B0-09`, решения `D-23`, подробно — `tasks/B0-09.md`).

- **Постановка:** `outboundMessages.enqueue(OutboundMessage.email(…) / .sms(…))` **внутри** транзакции бизнес-операции. Строка `outbound_message` фиксируется или откатывается вместе с операцией; вне транзакции — `IllegalStateException`. Выключенный канал — `ChannelDisabledException` (откатить операцию, ответить `PROVIDER_DISABLED`); `enabled(channel)` спрашивает заранее. Текст готовый, на языке адресата (`ru`/`kk`); `category` — открытая метка без персональных данных; `timeToLive` — не дольше срока кода или ссылки.
- **Шифрование:** адресат, тема и текст — AES-256-GCM, ключи `OUTBOUND_KEYS` (`id:base64`, по 32 байта), активный `OUTBOUND_ACTIVE_KEY`; AAD связывает шифртекст с `id`, каналом и ключом. После `SENT`/`FAILED`/`EXPIRED` шифртекст стирается, строка хранится 30 дней.
- **Отправка:** `OutboundWorker` — короткая транзакция захвата (`FOR UPDATE SKIP LOCKED`, аренда 2 мин, новый `lease_token`), отправка без транзакции, запись результата только при совпадении токена. Повторы с паузой 30 с ×2 до 15 мин, до 6 попыток, в пределах времени жизни. Доставка **не менее одного раза**: падение после приёма провайдером даёт повтор с тем же `id`. `SENT` — «провайдер принял», не «доставлено».
- **Провайдеры:** `EmailSender` (SMTP, `MAIL_ENABLED`, на стенде Mailpit), `SmsSender` (провайдера нет; `SMS_ENABLED=true` останавливает запуск). В тестах воркер и очистка выключены, тесты вызывают `OutboundProcessor` сами.

## Логи и id запроса
`kz.optibuy.shared.logging` (`B0-10`, решение `D-24`, подробно — `tasks/B0-10.md`).

- **Формат:** JSON по Elastic Common Schema, одна строка на событие (`logging.structured.format.console=${LOG_FORMAT:ecs}`). Для консоли разработчика — `LOG_FORMAT=kz.optibuy.shared.logging.MaskedTextLogFormatter` (текст, маскирование то же). Встроенный текстовый формат Spring Boot не маскирует: не включать.
- **Id запроса:** `RequestLogFilter` — первый фильтр (`HIGHEST_PRECEDENCE`). Берёт `X-Request-Id` клиента, если это `[A-Za-z0-9._-]{1,64}`, иначе создаёт UUID; пишет его в ответ, в MDC (`http.request.id`) и в атрибут запроса, откуда его берёт error-dispatch контейнера. `ApiProblems.of` кладёт его в `requestId` каждой ошибки. Получить в коде — `RequestIds.current()`.
- **Пользователь:** `UserLogFilter` в цепочке Spring Security кладёт `user.id` — внутренний UUID принципала (`UserLogFilter.UserIdentity`). E-mail и телефон полями логов не бывают.
- **Строка на запрос:** логгер `kz.optibuy.request`, уровень INFO: метод, шаблон маршрута (`http.route`, например `/api/organizations/{organizationId}`; путь без контроллера — `/**` или `UNMATCHED`), статус (исключение, вылетевшее из цепочки, — `500`), длительность (`event.duration`, нс), `user.id`. Ни query, ни заголовков, ни тела, ни самого пути. Выключить — `LOGGING_LEVEL_KZ_OPTIBUY_REQUEST=warn`.
- **Фоновые задачи:** `LogContext.job("…")` кладёт `optibuy.job` на время работы, `LogContext.with(…)` — свои поля; прежние значения возвращаются. Попытка письма несёт `optibuy.outbound.message_id` и `http.request.id` запроса, который его поставил (`outbound_message.request_id`, `V006`).
- **Маскирование** (`LogMasking`, второй рубеж; первый — не логировать персональные данные и секреты): во всех строковых значениях JSON, включая стек и MDC, e-mail → `a***@mail.kz`, телефон → `+7********67`, значение после `password`, `secret`, `token`, `cookie`, `session`, `authorization`, `otp`… → `***`, `Bearer …` и JWT → `***`; поле с «секретным» именем (`password`, `session.id`) — `***` целиком. Шаблоны сознательно широкие. Файл логов, если его включить (`logging.file.name`), пишется в том же формате.
- **Метрики очереди:** `optibuy.outbound.messages{status}`, `optibuy.outbound.oldest.due.age` (секунды), `optibuy.outbound.attempts{channel,result}` на `/actuator/metrics` порта управления. Датчики читают базу не чаще раза в 30 с, ошибка чтения — `NaN`.

## Реестр маршрутов

D-33: `POST …/cart/checkout-preview` читает, но это `POST`: запись помечена `.readOnlyPost()`, матрица ждёт, что данные не изменятся, и требует право чтения. `PUT …/cart/lines/{offerId}` и `PUT …/purchases/{id}/saved` без версии (`withoutVersion`: последняя запись побеждает); предложение в пути — объект каталога без организации (`sharedObject("offerId")`), его видимость и чужой `branchId` проверяют `CartApiTests`.

Код — `backend/src/test/java/kz/optibuy/routes`. Каждый маршрут контроллера есть в `RouteRegistry`, иначе падает сборка; запись без маршрута тоже её роняет. Подробности и таблица того, что ловится, — [B0-06](../development/tasks/B0-06.md).

**Как добавить маршрут.** Запись в `RouteRegistry` в том же PR:

```java
RouteEntry.organization(PATCH, ORGANIZATION + "/branches/{branchId}", Permission.BRANCHES_MANAGE, 200,
        w -> RouteRequest.of("/api/organizations/" + w.organization + "/branches/" + branchIdOf(w),
                Map.of("name", "Новое имя", "version", 0)))
```

- **Класс** решает путь: `RouteEntry.publicRoute`, `authenticated`, `organization`, `staff`. Под `/api/organizations/{orgId}` — только `organization`, под `/api/admin` — только `staff`.
- **Запрос** должен быть полностью валидным и успешным: матрица сначала запускает его как положительный контроль. Запись падает, если он даёт `400`, `404` или идёт на другой маршрут. Данные — только выдуманные, объекты создаются через API. Новый тип объекта добавляется в `RouteWorld`.
- **Статус** — точный статус успеха.
- **Организацию** называть `{organizationId}` (в контрактах ещё `{orgId}`, `{cafeOrgId}`, `{supplierOrgId}`, они тоже понимаются): любая другая переменная считается вложенным объектом, и матрица сама проверит его на IDOR, подставив в запрос организацию чужого. Два вложенных объекта пока не проходят: внешний отказ скрыл бы внутренний, поэтому проверка пишется вместе с маршрутом.
- **Общий объект** без владельца, например товар каталога или категория: `.sharedObject("productId")`.
- **`PATCH`, `PUT`:** в теле `version`. Другое имя, например `cartVersion`: `.withVersionField("cartVersion")`. Без версии — только `.withoutVersion("причина")`. Запрос должен менять данные: матрица повторит его с устаревшей версией.
- **Список:** запрос просит `page=0` и сортировку по дате, новые первыми (`sort=createdAt,desc`). Иначе на большой базе объекты проверки не попадут на страницу и утечку не будет видно.
- **Переменная пути вне организации** (`/api/auth/sessions/{id}`) сейчас не проходит: напишите в `RouteChecks` проверку, чей это объект, вместе с маршрутом.
- **Служебная таблица**, которая меняется при отказах и чтениях (счётчики, очередь, журнал): в `DatabaseState.NOT_DATA` с причиной. Фоновая задача в тестах выключается.

**Что делает матрица**: положительный контроль для каждой роли с правом, без сессии `401`, без CSRF и с неверным `403 CSRF_INVALID`, чужой и несуществующая организация — одинаковый `404`, чужой вложенный объект `404`, участник без права `403`, бывший участник в той же сессии `404`, устаревшая версия `409`. После каждого отказа отпечаток всех таблиц прежний. Ответ не содержит данных другой организации. `500` не проходит нигде.

**403 или 404.** `403` только участнику этой организации без права: объект есть, но ему нельзя. Всем остальным `404`, как у несуществующего объекта: существование чужого не раскрывается. `400` и отказ CSRF проверкой доступа не считаются.

**Чего матрица не видит, и это на авторе маршрута.** Она проверяет только то, что есть в запросе записи. **Если в теле или параметрах есть id другого объекта (`branchId`, `offerId`), нужен отдельный тест:** участник своей организации подставляет id объекта чужой и получает `404`. То, что изменение сделало именно заявленное, — тоже тест модуля.

**Маршруты `D-32`** (шесть): `GET …/supplier/products/search` (`SUPPLIER_DATA_READ`) и `POST …/supplier/products` (`CATALOG_MANAGE`, `201`) — `organization`; `POST …/files` (`CATALOG_MANAGE`, `201`, `multipart` через `ApiClient.FilePart`) — `organization`; `GET /api/files/{fileId}/content` — `authenticated` + `.sharedObject("fileId")` (картинки товаров не секретны, id случайный, владельца у объекта для проверки IDOR нет); `GET /api/admin/products`, `POST …/{id}/verify`, `POST …/{id}/merge` — `staff`. Миры запросов — `RouteWorld` (`productBody()`, `productImageUpload()`, `productImage()`, `newUnreviewedProduct()`).

**Маршруты `D-42` каталога** (всё `staff`): `GET/POST /api/admin/products`, `GET/PATCH …/{id}`, `POST …/{id}/image` (multipart), `…/archive`, `…/restore`; `GET /api/admin/offers`, `GET/PATCH …/{offerId}`, `POST …/archive`, `…/publish`; `GET /api/admin/suppliers`, `GET/PATCH …/{id}`, `POST …/publish`, `…/hide`. Переменная поставщика называется `{id}`, не `{supplierId}`: проверка `staff` считает `supplierId` путём к неуправляемому поставщику и ждёт на управляемом `404`, а администратор правит любого. Миры — `RouteWorld.adminProduct()/adminOffer()/adminSupplier()` (токен мира в имени; списки спрашиваются с `q=`). Коды ошибок: `UNIT_MISMATCH` (слияние товаров с разной базовой единицей, не обходится флагом), `PRODUCT_IN_USE` (смена единицы у товара с предложениями).

**Служебные маршруты (`staff`, `M-04`).** Запись `RouteEntry.staff(...)` проходит проверку оператора: оператор получает успех (положительный контроль), без сессии — `401`, любой пользователь без служебной роли, в том числе `OWNER` организации, — `404`, несуществующий объект и профиль поставщика с собственной организацией (`managed: true`) — одинаковый `404` (`RouteWorld`: `operator()`, `staffSupplier()`, `managedSupplier()`). Данные для запроса создаёт мир проверки через API (`priceImport()` загружает прайс). Маршрут с `Idempotency-Key` помечается `.idempotent()`: матрица шлёт новый ключ с каждым запросом. Загрузка файла — `multipart`: тело запроса `ApiClient.FilePart` (оба транспорта умеют его слать).

**`branchScope`** появится в `B1-09`. Запись `limitedByBranchScope()` намеренно не проходит, пока эта задача не напишет проверку: филиал вне области — `404`.

```bash
cd backend && ./mvnw -B test -Dtest='Route*Tests,OrganizationVersionTests'
```

## Импорт прайсов оператором и демобаза (`M-04`)

Код — `catalog` (`api/AdminPriceImportController`, `service/PriceImports`, пакет `imports`, `persistence/PriceImport*`, `ProductMatches`), `catalog.demo.DemoDataLoader`. Маршруты — восемь `…/api/admin/suppliers/{supplierId}/price-imports…` из [08-admin.md](../api/08-admin.md) (список, загрузка `multipart` с частью `file`, чтение, `PUT …/mapping`, строки, `PATCH` строки, `rows/bulk`, `publish`, `DELETE`). Каждый метод сервиса начинается с `StaffAccess.requireOperator`: не сотрудник — `404`; поставщик без профиля или с собственной организацией (`managed`) — `404`. `target` всегда `SUPPLIER_PUBLIC`. Новых миграций нет (таблицы `price_import`, `price_import_row` из `V007`); файл лежит в `price_import.file_content` (`PriceImportFiles`, `D-27`), в сущность он не отображается, чтобы список импортов не читал файлы.

- **Файл — данные, не инструкции.** `.csv` (UTF-8 с BOM и без, иначе Windows-1251; разделитель `;`, табуляция или `,` по первой строке) и `.xlsx` (Apache POI `poi-ooxml`; формулы не вычисляются, читается только сохранённое значение; макросов нет). Тип определяется по содержимому и имени вместе: иное — `415 UNSUPPORTED_MEDIA_TYPE`; файл больше 5 МБ (`07-files.md`) — `413 PAYLOAD_TOO_LARGE` (для `multipart` лимит — `spring.servlet.multipart.*`, а не `optibuy.request.max-body-size`); больше 5 000 строк — импорт `FAILED` с `failure.code` `TOO_MANY_ROWS`; нечитаемый файл — `FAILED` (`UNREADABLE_FILE`, `EMPTY_FILE`).
- **Разбор синхронный.** Загрузка сразу заканчивается `NEEDS_MAPPING` (нет уверенного сопоставления столбцов: нужны хотя бы название и цена), `READY_FOR_REVIEW` или `FAILED`; состояния `UPLOADED`, `PARSING`, `PUBLISHING` не сохраняются (контракт допускает опрос, клиенту он не нужен). Отличие от текста `06-supplier.md` («`201` … `PARSING`»): ответ `201` уже содержит результат разбора. `PUT …/mapping` читает файл заново и заменяет строки.
- **Столбцы** предлагаются по заголовкам (ru/kk/en: наименование/название/товар, артикул/код, бренд/марка, категория/группа, фасовка/упаковка, цена/стоимость, «за»/единица цены, наличие/остаток). Заголовок «Цена за кг» или «Цена за упаковку» задаёт `pricePer: {fixed}`.
- **Строка** получает `ImportRow` с замечаниями `RowIssueCode`: `PRICE_MISSING` (ошибка, пока пользователь не примет «цена по запросу»: тогда предупреждение, цена `null`), `PRICE_NOT_NUMBER`, `PRICE_BASIS_AMBIGUOUS` (в файле не сказано, за что цена: цена остаётся за упаковку, предупреждение; единица цены не подходит к фасовке — ошибка), `PACK_UNPARSED` (текст фасовки: «6х1 л», «ящик 12 х 0,5 л», «мешок 25 кг», «500 мл», «10 шт»), `UNIT_UNKNOWN`, `CATEGORY_UNKNOWN`, `DUPLICATE_ROW` (строка исключена), `MATCH_UNCERTAIN`, `VALUE_SUSPICIOUS` (цена ≤ 0 — ошибка; > 10 000 000 — предупреждение). Пропущенная цена не становится нулём, цена за коробку не становится ценой за штуку. Статус строки (`RowEvaluator`) пересчитывается после каждой правки.
- **Сопоставление** с товаром: то же нормализованное название (регистр, ё=е, пробелы) в той же категории — `EXACT`; иначе три ближайших по триграммам (`pg_trgm`) кандидата и `MATCH_UNCERTAIN`. Чужой непроверенный товар не предлагается (`PRODUCT_NOT_REVIEWED`); демо-поставщик сопоставляется только с демо-товарами, обычный — никогда с ними. `UPDATE`, если у поставщика есть предложение с тем же артикулом; без артикула — с тем же названием **и той же фасовкой** (отличие от «по названию»: другая фасовка — другое предложение).
- **Публикация** (`publish`, `Idempotency-Key` обязателен, операция `catalog.admin-import-publish`) пишет предложения строк `VALID` и `WARNING` с `acknowledged` в одной транзакции; нечего публиковать — `409 NOTHING_TO_PUBLISH`. Источник предложений — источник профиля, `DEMO` только у `is_demo`; даты цены и наличия двигаются только при изменении значения (`Offer.changePrice` и др.); `MATCH_UNCERTAIN` → `matchReview: PENDING_REVIEW`. Опубликованный импорт нельзя менять и отменять (`409`).
- **Демобаза** (`DemoDataLoader`, только профиль `demo`, см. `backend/README.md`, «Demo data»): категории, районы Алматы, товары, оператор-пользователь, пять поставщиков с условиями доставки пишутся SQL (у модулей нет контракта записи для сидирования), а **предложения — через тот же импорт** (`PriceImports`) из CSV в `resources/demo`.

## Пагинация

Список возвращает `PageResponse<T>`: `{items, page, size, totalElements, totalPages}`, `page` с нуля. Параметры `?page=&size=&sort=поле,asc|desc`. По умолчанию `size=20`, максимум 100 (`spring.data.web.pageable.*`; больший размер обрезается до 100).
**Сортировать можно только по явному списку полей** (`PageRequests.restrictSort`): иначе `?sort=user.passwordHash` позволил бы упорядочивать (и выяснять значения) по любому достижимому столбцу. К сортировке добавляется `id` для стабильности страниц. Недопустимое поле — `400 INVALID_SORT`; `PropertyReferenceException` из репозитория сводится к тому же коду.

## Деньги

`shared.money.Money` — `@Embeddable record(BigDecimal amount, String currency)`, **единственный** тип цен, стоимостей и итогов (`double`/`float` запрещены).

* `currency` — код ISO 4217, проверяется `java.util.Currency` (регистр важен: `KZT`; псевдовалюты `XXX`, `XAU` отклоняются).
* Масштаб всегда равен числу знаков валюты по умолчанию (KZT — 2, JPY — 0). Значение с лишними значащими знаками отклоняется, а не округляется молча.
* Округление — только явное: `Money.ofRounded(...)` (HALF_UP) и `multiply(BigDecimal, RoundingMode)`.
* Сложение, вычитание и сравнение — только в одной валюте, иначе `IllegalArgumentException`.
* В JSON `amount` — строка: `{"amount":"1250.00","currency":"KZT"}`. В БД: `amount numeric(19,4)`, `currency varchar(3)`; при нескольких полях `Money` в одной сущности столбцы переименовываются `@AttributeOverride`.
* «Неизвестная цена» — это **отсутствие** `Money` (`null`/пустое состояние), а не `Money.zero(...)`. У цены с основой это `Price.unknown(...)`.
* Не больше 15 целых знаков, столько держит `numeric(19,4)`. Это проверяется и на результатах арифметики.
* Из JSON читается только строка и только `KZT`, единственная валюта контракта. В коде другие валюты работают, но обратно из JSON не читаются.

Пока `Money` в сущностях не используется (`identity` денег не знает); покрыт модульными тестами и тестом круга «Hibernate ↔ PostgreSQL».

## Единицы, фасовка, цена

`shared.measure` — значения из `docs/api/README.md`: `MeasureUnit`, `Quantity`, `PackKind`, `PackSpec`, `Price` с `PriceBasis`, `Tri`, `DataSource`, `LocalizedText`. Это record и enum без Spring и JPA, таблиц за ними нет. Подробности и опыт с JSONB — [B0-05](../development/tasks/B0-05.md).

**Пересчёт.** Только `L` ↔ `ML` и `KG` ↔ `G`, всегда точно. Всё остальное, в том числе `L` ↔ `KG` и `PCS` ↔ `BUNCH`, — `IllegalArgumentException`. `dimension()` говорит, что измеряется, `isConvertibleTo()` — что пересчитывается: это разные вопросы.

**Как пользоваться.**
- Потребность — `Quantity`, а не фасовка: `Quantity.of("20", MeasureUnit.L)`. Строкой или `BigDecimal`, `double` нет.
- `Quantity` допускает ноль и минус, потому что так выглядит разность. Положительность проверяет место использования: `isPositive()`. Значения вне 12 целых и 6 дробных знаков отвергаются, ничего не округляется. Колонка в базе — `numeric(18,6)`.
- Равенство: `20` и `20.00` — равные объекты; `1 KG` и `1000 G` — нет, для них `isSameAmountAs`.
- Фасовка: `PackSpec.of(PackKind.CRATE, 6, Quantity.of("1", MeasureUnit.L))`, объём — `total()`, объём целых упаковок — `totalOf(n)`. Из `label` ничего не читается.
- Цена: `Price.known(money, PriceBasis.PACK)` или `Price.unknown(basis)`. Расчёты `forPacks`, `forQuantity`, `perUnit` возвращают `Optional`: **неизвестная цена даёт пустой результат, а не ноль**. Режим округления всегда передаёт вызывающий.
- Текст: `LocalizedText.in(locale)`, язык берётся из `shared.i18n`.
- Новый тип с теми же правилами: инварианты в компактном конструкторе, `shared.api.InvalidValueException` с именем поля, `@JsonCreator` для строгого чтения.

**Нарушение правила и ответ API.** Значение нужного типа, но вне правил, даёт `InvalidValueException`, а `ApiExceptionHandler` отвечает `VALIDATION_FAILED` с путём вроде `items[1].quantity.value`. Неверный тип или значение перечисления — `MALFORMED_REQUEST`, как в контракте.

**Снимки в JSONB.** `@JdbcTypeCode(SqlTypes.JSON)` работает с Hibernate 7.4 и Jackson 3 на PostgreSQL 18, настройка не нужна. Hibernate использует свой `JsonMapper` с умолчаниями Jackson 2, а не маппер приложения. Поэтому у снимка: на корне `@JsonIgnoreProperties(ignoreUnknown = true)`, `schemaVersion` строгий, даты через `@JsonFormat(shape = STRING)`. **Правила общих типов можно только ослаблять:** значение вне правил рушит чтение строки, а старые снимки неизменяемы.

## Миграции

* Схема меняется **только** миграциями Flyway: `db/migration/V<NNN>__<что>.sql`, обычный SQL, нумерация без пропусков. Flyway выполняется при старте приложения и проверяет контрольные суммы применённых файлов.
* Влитая миграция не правится, не переименовывается и не удаляется. Исправление — новая миграция; undo-миграций нет. История — таблица `flyway_schema_history`, вручную не редактируется.
* База с таблицами, но без истории Flyway (например, созданная Liquibase), на старте отклоняется. Правила и команды — `backend/README.md`, раздел «Database changes».
* `ddl-auto=validate`: расхождение сущностей и схемы останавливает старт приложения.
* Соглашения: таблицы в единственном числе, snake_case; первичный ключ `uuid` (UUIDv7, генерирует Hibernate); время — `timestamptz` (UTC); перечисления — `varchar(32)` + `CHECK`; изменяемые агрегаты имеют `version bigint` (`@Version`); инварианты дублируются ограничениями БД (`UNIQUE`, `CHECK`, `FK`).
* Миграции в тестах выполняются на реальном PostgreSQL 18 (Testcontainers) так же, как в проде.
* **`V007__core_domain.sql` (`M-00a`)** создаёт таблицы всех бизнес-модулей сразу, сгруппированные по модулю-владельцу; внешние ключи между модулями — только по карте зависимостей (у `staff_member` ключа на `user_account` нет: `staff` зависит только от `shared`). Сущности появляются вместе с кодом модуля: пока сущности нет, `ddl-auto=validate` таблицу не проверяет. Инварианты продукта закреплены ограничениями и проверяются в `CoreDomainMigrationTests`: неизвестная цена — `NULL`, а не 0; позиция потребности — количество, а не упаковка; предел лишнего объёма — только с согласием; не больше одного основного филиала; отметка «условия изменились» хранит новые условия.

## Модуль `identity` (реализован)

**Владеет:** учётные записи, организации (кафе или поставщик), членство с ролью. Таблицы `user_account`, `organization`, `organization_membership` (`V002__identity.sql`).

**Публичный контракт** (базовый пакет `kz.optibuy.identity`): `AuthenticatedUser`, `Permission`, `MembershipRole`, `OrganizationType`, `OrganizationAccess`.

| Роль | `ORGANIZATION_READ` | `ORGANIZATION_UPDATE` | `MEMBERS_READ` | `MEMBERS_MANAGE` |
|---|:-:|:-:|:-:|:-:|
| `OWNER` | да | да | да | да |
| `MEMBER` | да | нет | да | нет |

**REST** (JSON, все изменяющие запросы требуют CSRF):

| Метод и путь | Право | Результат |
|---|---|---|
| `GET /api/auth/csrf` | — | `{headerName, parameterName, token}` |
| `POST /api/auth/register` `{email, password, displayName}` | — | 201 `{id, email, displayName}`; 409 `EMAIL_TAKEN` |
| `POST /api/auth/login` `{email, password}` | — | 200 `MeResponse`; 401 `INVALID_CREDENTIALS` |
| `POST /api/auth/logout` | — | 204 |
| `GET /api/auth/me` | вход | `{id, email, displayName, memberships:[{organizationId, organizationName, organizationType, role}]}` |
| `POST /api/organizations` `{name, type}` | вход | 201 организация; создатель — `OWNER` (одна транзакция) |
| `GET /api/organizations?page&size&sort` | вход | только организации, где пользователь участник, с `myRole`; сортировка: `name`, `type`, `createdAt`, `joinedAt` |
| `GET /api/organizations/{orgId}` | `ORGANIZATION_READ` | организация + `myRole` |
| `PATCH /api/organizations/{orgId}` `{name}` | `ORGANIZATION_UPDATE` | организация |
| `GET /api/organizations/{orgId}/members` | `MEMBERS_READ` | страница `{membershipId, userId, email, displayName, role, joinedAt}`; сортировка: `email`, `displayName`, `role`, `joinedAt` |
| `POST /api/organizations/{orgId}/members` `{email, role}` | `MEMBERS_MANAGE` | 201; добавляет **уже зарегистрированного** пользователя; 404 если e-mail не найден; 409 `ALREADY_MEMBER` |
| `DELETE /api/organizations/{orgId}/members/{membershipId}` | `MEMBERS_MANAGE` | 204; членство ищется по `membershipId` **и** `orgId`; 409 `LAST_OWNER` |

Инварианты:

* E-mail хранится обрезанным и в нижнем регистре (`UNIQUE` + `CHECK`); вход и поиск нечувствительны к регистру. Гонка двух регистраций одного e-mail решается ограничением БД: ровно одна успешна, остальные получают 409 (тест на 6 параллельных запросов).
* Изменения состава организации берут блокировку строки организации (`SELECT … FOR UPDATE`), поэтому два владельца не могут одновременно исключить друг друга и оставить организацию без владельца (тест на гонку).
* Владелец может исключить себя, если есть другой владелец. Исключённый участник теряет доступ сразу, даже с живой сессией.
* Изоляция организаций проверена сквозными тестами через реальную цепочку фильтров с настоящими cookie и CSRF-токеном (`OrganizationIsolationTests`).

## Контракты нереализованных модулей (предложение)

> REST-контракты для фронтенда ведутся в `docs/api/` (v0.1) и имеют приоритет над планами путей ниже; этот раздел описывает данные и инварианты модулей. Разделы писались до `A-1`: при расхождении о владельцах данных действует [карта модулей](#карта-модулей), а идентификатор поставщика решает `A-2`.

Общие правила для всех: деньги — `Money`; каждая операция над данными организации начинается с `OrganizationAccess.require`; вложенные ресурсы ищутся по (`id` и `organizationId`); изменяемые агрегаты имеют `@Version`; ограничения продолжают действовать на сервере, а не только в интерфейсе (контракт §10); неизвестные цена, доставка и наличие никогда не превращаются в 0, «бесплатно» или «в наличии» (контракт §7–§8).

### `catalog` — товары и предложения

**Ответственность.** Общий каталог товаров и предложения поставщиков. **Это разные сущности:** «товар каталога» — нормализованная позиция (категория, характеристики, единица) без обещания наличия; «предложение» — конкретная фасовка поставщика с ценой, наличием, источником и датой сведений.

**Данные модуля** (предварительно): `product` (общий товар); `supplier_offer` (поставщик — `organization_id`, ссылка на товар или признак «не сопоставлен», фасовка и её единица, цена `Money` с **явной единицей цены**, наличие `CONFIRMED | UNKNOWN | ABSENT`, источник, дата сведений, видимость `PUBLIC | PRIVATE`, владелец приватного прайса — `organization_id` кафе); `product_match` (сопоставление: точное / разрешённый аналог / требует подтверждения / не подходит); `price_import` и `price_import_row` (загрузка Excel/CSV, предпросмотр, ошибки); собственные позиции кафе (C-03), не попадающие в общий каталог.

**Публичный контракт** (базовый пакет): сервис чтения, который возвращает неизменяемые записи `ProductView` и `OfferView` для заданного кафе. Он **сам** применяет правило приватности: публичные предложения плюс приватные предложения именно этого кафе, после `OrganizationAccess.require`. `OfferView` различает состояния: цена известна/неизвестна, наличие `CONFIRMED/UNKNOWN/ABSENT`, единица цены (за литр ≠ за коробку), источник и дата.

**REST** (план): `GET /api/catalog/products?query=&category=` и `/{id}`; `GET /api/catalog/products/{id}/offers?organizationId=` (предложения для контекста кафе); кафе — `/api/organizations/{orgId}/custom-products`, `/api/organizations/{orgId}/private-offers` (загрузка личного прайса с предпросмотром); поставщик — `/api/organizations/{supplierOrgId}/offers` (+ импорт: загрузка → просмотр строк → публикация); оператор (O-01, O-02) — отдельные служебные пути, зависят от роли оператора (OPEN).

**Инварианты.**
* Товар ≠ предложение; предложение ≠ наличие; публикация ≠ проверка.
* Неизвестные цена/наличие хранятся как `NULL`/`UNKNOWN`; `0` и «в наличии» по умолчанию невозможны (ограничения БД и типы `OfferView`).
* Цена и единица неразделимы: цена за литр и цена за коробку не смешиваются.
* Приватный прайс кафе виден только этому кафе — условие в запросе к БД, а не только скрытие в интерфейсе; объединение дублей оператором не делает приватное публичным; тест T-05 (кафе B не получает данных кафе A) обязателен.
* Импорт: ошибочные и сомнительные строки не публикуются автоматически; пользователь подтверждает предпросмотр.
* У каждого предложения есть источник и дата; правило устаревания не выдумывается (OPEN-04).

### `delivery` — доставка

**Ответственность.** Условия доставки поставщика по зонам из `reference`: расписание и сроки, стоимость, минимальный заказ, ограничения.

**Данные:** `delivery_schedule` (дни/окна, минимальный срок); `delivery_cost_rule` (тип правила + `Money`; тип `UNKNOWN` — это значение, а не отсутствие строки); `minimum_order_rule` (сумма `Money` и признак «входит ли доставка в минимум»: `YES | NO | UNKNOWN`); ограничения; источник и дата.

**Публичный контракт:** `DeliveryTerms termsFor(поставщик, deliveryZoneId, desiredDate)` (идентификатор поставщика решает `A-2`) → неизменяемая запись, где зона покрыта `YES | NO | UNKNOWN`, стоимость доставки — `Known(Money) | Free(по явному правилу) | Unknown`, минимальный заказ — известен/неизвестен.

**REST (план):** поставщик — `/api/organizations/{supplierOrgId}/delivery/{schedules|cost-rules|minimum-order}`; кафе читает условия поставщика через `catalog`/`procurement`, отдельного публичного пути может не быть.

**Инварианты.** Неизвестная доставка ≠ бесплатная; доставка начисляется на заказ поставщику, не на строку; неподдерживаемое правило даёт «требуется уточнение», а не 0 (OPEN-05); неподходящая зона или срок не становятся допустимыми из-за цены; индивидуальные условия кафе приватны (как личный прайс).

### `procurement` — корзина, закупка, подзаказы

**Ответственность.** Потребность кафе (корзина), закупка и отдельные запросы каждому поставщику с отмечаемыми пользователем статусами; история и повтор закупки.

**Данные:** `cart` (организация-кафе, филиал, состояние `draft | calculated | recalculation_required`, `version`); `cart_item` (потребность: товар каталога или собственная позиция, количество и единица, обязательные бренды, **разрешение на аналоги и перекупку — по умолчанию выключено**); `purchase` (**`UNIQUE(cart_id)`**, снимок потребности, ограничений, предложений и условий, использованных при выборе варианта); `sub_order` (по одному на поставщика; статусы `prepared | awaiting_confirmation | confirmed_by_user | changed_by_user | declined_by_user`; текст запроса); `sub_order_event` (история отметок: кто, когда, что изменилось — прежние условия сохраняются); `idempotency_key` (организация + ключ → хеш запроса + ответ).

**Публичный контракт:** минимальный — идентификаторы и состояния закупок для чтения другими модулями при необходимости. Корзину в `optimization` передаёт сам `procurement` (как входные данные), обратной зависимости нет.

**Реализовано (`M-05`):** потребность — `GET/POST …/carts`, `GET/PATCH/DELETE …/carts/{cartId}`, `PUT …/carts/{cartId}/constraints`, `POST/PATCH/DELETE …/carts/{cartId}/items[/{itemId}]` (`Carts`, права `PURCHASES_READ`/`PURCHASES_EDIT`). Коды: `ITEM_ALREADY_IN_CART` (поле `itemId`), `CART_CHECKED_OUT` (поле `purchaseId`, когда закупка есть), `BRANCH_ARCHIVED`. Область доступа `G-4`: все роли недели MVP имеют `branchScope.all = true`; правила для ограниченной области описаны в Javadoc `Carts` и появятся с `B1-09`. Не реализовано: оформление, закупки.

**Реализовано (`M-09`): оформление, запросы, отметки, история, повтор** (`docs/api/04-procurement.md`).
- `POST …/carts/{cartId}/checkout` (`PURCHASES_EDIT`, `Idempotency-Key`, `{calculationId, variantId, cartVersion}` → `201 Purchase`). Одна транзакция: доступ → потребность → уже оформлена (`409 CART_CHECKED_OUT` + `purchaseId`) → версия → расчёт этой потребности не устарел (`409 RECALCULATION_REQUIRED`) → вариант (`409 NO_FEASIBLE_OPTION` для расчёта без варианта) → повторная проверка по **текущим** данным (`OfferRechecks`: цена, упаковка, наличие каждого предложения; доставка и минимальный заказ каждой части пересчитывает решатель на тех же предложениях; различие → `409 OFFERS_CHANGED` + `changedOfferIds`) → закупка, по подзаказу на поставщика (снимки строк, итоги, `openQuestions` по неизвестному, статус `PREPARED`, событие `CREATED`) → потребность `CHECKED_OUT`. Предварительный вариант оформить можно. Ничего не отправляется поставщику.
- Текст запроса строит сервер на языке запроса (`RequestTexts`, ключи `REQUEST_TEXT.*` в бандлах; казахский — черновик, `D-28`): только строки этого поставщика, адрес филиала, желаемая дата, вопросы; без цен и названий других поставщиков.
- Отметки (`POST …/marks`) — действие пользователя; таблица переходов в Javadoc `Purchases`, иначе `409 INVALID_TRANSITION`. `CHANGED` требует `newTerms`, прежние условия идут в `previousTerms`; публичный прайс не меняется, посчитанный подзаказ остаётся как был. События только добавляются.
- `repeat` — новый черновик с теми же позициями и ограничениями, дата `null`, без цен; товар, которого кафе больше не видит, остаётся свободной позицией с пометкой. `revise` — то же, но с тем же филиалом и датой из последней отметки `CHANGED` (простейшая версия, контракт: «уточнить»).
- `GET …/carts/{cartId}/items/{itemId}/request-text?supplierId=` — текст запроса по позиции (наличие и цена, без цен), поставщик должен быть опубликован.
- Новые коды: `RECALCULATION_REQUIRED`, `OFFERS_CHANGED`, `NO_FEASIBLE_OPTION` (409; в контракте кода для «нельзя оформить» нет), `INVALID_TRANSITION`. `CafeBranches.addressOf` и `cafeName` — для снимка филиала и текста.

**Реализовано (`M-08`): расчёт** — `POST …/carts/{cartId}/calculations` (`PURCHASES_EDIT`, `{cartVersion}` → `201`), `GET …/calculations/latest`, `GET …/calculations/{calculationId}` (`PURCHASES_READ`). Порядок проверок в `POST`: доступ → потребность организации → версия (`409 CONCURRENT_MODIFICATION`) → `CART_CHECKED_OUT` → `409 CALCULATION_PRECONDITION` с полем `missing`. Вход решателя собирает `CalculationInputs`: позиции потребности (свободная позиция — без товара, остаётся открытой); поставщики — владельцы предложений, которые кафе видит по тому же правилу, что и каталог (публичное предложение опубликованного поставщика или личное предложение этого кафе; чужой личный прайс и неопубликованный поставщик не доходят до решателя) через публичный `catalog.CatalogOfferLookup`; зона, срок и правило доставки — из `delivery.DeliveryTermsDirectory` (нет условий или зоны — неизвестно, не бесплатно); ограничения — из потребности. Только предложения самого товара с точным совпадением (`EXACT` или без статуса): `allowAnalogs` пока не учитывается, аналоги отложены. `MY_SUPPLIERS_ONLY`: «мои поставщики» отложены (`D-27`), допустимых нет, решатель не получает поставщиков (временно). **Расчёт — снимок:** `CalculationResults` превращает ответ решателя в `Calculation` контракта (поставщики, `offerSnapshot` предложений на момент расчёта, тексты причин по `Accept-Language` из `CALCULATION_REASON.<код>`), результат хранится JSONB в `calculation.result` и не меняется; `stale` считается при чтении (версия потребности другая или статус `RECALCULATION_REQUIRED`). Расчёт **не увеличивает версию** потребности (версия — то, что менял пользователь): `calculation.cart_version` хранит версию, для которой считали; статус `CALCULATED` ставится массовым обновлением. Покрытие позиций (`coverage`) и `latestCalculation` читает `CalculationReader` из сохранённого `itemStates` (версия позиции на момент расчёта + покрыта ли она лучшим вариантом): изменённая или новая позиция — `NOT_CALCULATED`, без вариантов все позиции — `OPEN`.

**REST (план):** `/api/organizations/{orgId}/carts` (создать, список, получить, изменить ограничения, удалить), `…/carts/{cartId}/items`, `POST …/carts/{cartId}/calculations` (вызывает `optimization`), `POST …/carts/{cartId}/checkout` (заголовок `Idempotency-Key`) → закупка с подзаказами, `GET …/purchases`, `GET …/purchases/{id}`, `PUT …/purchases/{id}/sub-orders/{subId}/request-text`, `POST …/sub-orders/{subId}/marks` (пользователь отмечает «отправлен», «подтверждён», «изменены условия», «отказ»), `POST …/purchases/{id}/repeat` → новый черновик потребности.

**Инварианты.**
* Одна корзина → одна закупка → отдельные подзаказы по поставщикам. Закупка относится к одному филиалу.
* Оформление (`checkout`) — **одна транзакция**: проверка версии корзины, повторная проверка на сервере цен, условий доставки и ограничений по текущим данным (клиенту цены не доверяем), создание закупки и подзаказов со снимками строк.
* Защита от двойного оформления: `UNIQUE(purchase.cart_id)`; заголовок `Idempotency-Key` (повтор с тем же ключом и телом возвращает тот же результат, с другим телом — ошибка); оптимистическая блокировка корзины (`@Version`, конфликт — `409 CONCURRENT_MODIFICATION`).
* «Оформление» — это фиксация выбранного варианта и подготовка запросов. Платформа **ничего не отправляет** поставщику и не оформляет заказ автоматически (контракт §6, C-10).
* Подготовленный запрос ≠ отправленное сообщение; открытие WhatsApp, звонка или почты статус не меняет; каждую отметку делает пользователь, и она помечена как отметка пользователя; подтверждение одного поставщика не подтверждает всю закупку.
* Поставщик получает только свою часть запроса — без цен конкурентов.
* История неизменяема: новый прайс не переписывает прошлый расчёт; повтор закупки создаёт новый черновик потребности без старых цен и подтверждений.
* Деньги — `Money`; правка условий закупки не меняет публичный прайс поставщика.

### `relationships` — «Мои поставщики»

**Реализовано (`D-35`, `V012__supplier_marks.sql`).** Отметки кафе над поставщиками каталога: `supplier_mark(organization_id, supplier_id, mark MINE|BLOCKED, marked_by_user_id, marked_at)`, ключ `(organization_id, supplier_id)` — у поставщика одна отметка. REST: `GET|PUT|DELETE /api/organizations/{organizationId}/supplier-marks[/{supplierId}]` (`PURCHASES_READ` / `PURCHASES_EDIT`, только кафе; поставщик должен быть опубликован, иначе `404`; `DELETE` без отметки — не ошибка). Публичный интерфейс для других модулей — `relationships.SupplierMarksLookup`: `Set<UUID> mine(UUID organizationId)`, `Set<UUID> blocked(UUID organizationId)` (без проверки доступа; реализация — JDBC `persistence.SupplierMarkStore`). `catalog` через `service.SupplierScope` скрывает чёрный список везде, где кафе читает каталог, и понимает `onlyMySuppliers`; профиль поставщика по прямой ссылке открывается. `CatalogOfferLookup` (корзина, `procurement`) чёрный список **не** применяет — это решает расчёт (`optimization`). Ниже — прежний план остальных функций модуля.

**Ответственность (по контракту).** «Мои поставщики» кафе: избранные поставщики, личные контакты, индивидуальные условия, записи о сотрудничестве.

**Данные (предварительно):** `favorite_supplier` (кафе, поставщик, личные контакты и заметки); `cooperation_record` / индивидуальные условия кафе (договорные условия — приватные).

**Публичный контракт:** «выбран ли поставщик кафе» и список избранных поставщиков — для ограничения допустимых поставщиков при сборке входа в `procurement`; каналы связи поставщика (WhatsApp, телефон, почта — только те, что реально указаны) — для подготовки запросов.

**REST (план):** `/api/organizations/{cafeOrgId}/favorite-suppliers[/{supplierOrgId}]`, `…/contact`, `…/terms`.

**Инварианты.** «Мой поставщик» — выбор кафе, а не проверка надёжности со стороны OptiBuy; данные приватны для кафе; поставщик не получает список кафе-клиентов без согласия; нет рейтингов, отзывов и скрытого балла надёжности.


### `optimization` — расчёт вариантов закупки

**Ответственность.** По сохранённой потребности, допустимым предложениям, условиям доставки и ограничениям кафе рассчитать допустимые варианты распределения закупки с объяснением (контракт §5, §8).

**Данные:** `calculation` (организация, хеш входных данных, результат `complete | partial | no_feasible_option`, время); `calculation_variant` (стратегия, известная полная стоимость `Money`, неподтверждённые части); `variant_line` (снимок предложения, число упаковок, объём, избыток); `calculation_reason` (код и ограничение, из-за которого нет решения). Результат неизменяем и хранит снимок входных данных.

**Публичный контракт:** `calculate(CalculationRequest) → CalculationResult`. Вход — потребность (строки, ограничения, разрешения на аналоги/перекупку, обязательные бренды, предел числа поставщиков, допустимые поставщики), предложения и условия доставки. Весь вход собирает `procurement` (`A-3`), модуль ни к кому не обращается: решатель — чистая функция без доступа к БД. От `procurement` модуль не зависит.

**REST:** собственного публичного пути нет — расчёт запускается и читается через `procurement` (`…/carts/{cartId}/calculations`).

**Инварианты (контракт §5, §8).**
* Цена и единица не смешиваются; покупаются только целые упаковки; перекупка допустима, **только** если пользователь разрешил, и избыток виден.
* Минимальный заказ проверяется по правилу конкретного поставщика; доставка учитывается на заказ поставщику, не на строку; зона и срок — жёсткие ограничения.
* Предел числа поставщиков, обязательные бренды и характеристики соблюдаются; замена — только с явным согласием.
* Неизвестная доставка ≠ бесплатная, неизвестное наличие ≠ подтверждённое: итог помечается неподтверждённым, неполный вариант не называется самым дешёвым подтверждённым.
* Нет решения → причины, ограничения автоматически не ослабляются.
* Несколько стратегий (ниже подтверждённая полная стоимость / меньше поставщиков / только выбранные поставщики) показываются, **только если** дают разные допустимые решения; искусственных вариантов нет.
* Экономия — только относительно явно выбранной сопоставимой базы; нет скрытого «балла качества», платного приоритета и скрытой комиссии; формулировок «лучшая цена на рынке» нет.
* Расчёт детерминирован (стабильный порядок при равных вариантах) и воспроизводим по сохранённым входным данным.

## Тесты

`./mvnw verify` (нужен Docker). Один контейнер PostgreSQL 18 на весь прогон, боевые миграции.

| Класс | Что проверяет |
|---|---|
| `contract/ContractShapeTests`, `JsonShapeTests` | форма реальных ответов (набор полей и вид значений) совпадает с эталонами `docs/api/fixtures` (`B0-13`, `D-25`); известные расхождения — `ContractDivergences` с задачей, которая их закроет, и точным набором различий (и статусом, если он другой): любое новое различие, пропавшее различие и ненужная запись ломают сборку. У каждого маршрута `RouteRegistry` есть сценарий или запись в `EXEMPT_ROUTES` с причиной. Новый реализованный маршрут добавляет сюда сценарий, задача, закрывшая расхождение, сокращает или удаляет запись |
| `AuthFlowTests` | регистрация → вход → `me`; нормализация e-mail; одинаковый 401 для неверного пароля и неизвестного e-mail; анонимный доступ → 401 problem+json; CSRF (нет токена, чужой токен); выход инвалидирует сессию; смена id сессии и CSRF-токена при входе; сессия в БД без хеша пароля, таймаут 12 ч; правила пароля |
| `OrganizationIsolationTests` | пользователь B не читает, не меняет, не листает и не удаляет ничего в организации A (в т.ч. через путь своей организации — IDOR); чужая и несуществующая организации неразличимы; участник читает, но не управляет (403); исключённый теряет доступ сразу |
| `MembershipTests` | добавление/исключение, `ALREADY_MEMBER`, `LAST_OWNER`, гонки (параллельная регистрация, взаимное исключение владельцев), сортировка и страницы |
| `ValidationAndPaginationTests` | `VALIDATION_FAILED` с `errors[]`, `MALFORMED_REQUEST`, 405/415, размер страницы 20/100, неизвестная сортировка → 400 |
| `RealServerTests` (реальный Tomcat) | имя и атрибуты cookie, полный сценарий по HTTP, actuator только на порту управления, ошибки firewall в problem+json |
| `CorsDisabledByDefaultTests`, `CorsAllowListTests` | CORS выключен по умолчанию; точный список origin, ограниченные методы и заголовки, отказ в формате problem+json |
| `ApiExceptionHandlerTests`, `PagingTests`, `MoneyTests`, `MoneyPersistenceTests` | формат ошибок без утечек, пагинация, `Money` и его маппинг в Hibernate |
| `ApiExceptionTests`, `ApiErrorResponseTests`, `ApiErrorRealServerTests`, `ApiErrorCompatibilityTests` | фабрики и защита `ApiException`; новые ошибки через настоящую цепочку фильтров на контроллере из теста, `429` и дополнительные поля также на настоящем Tomcat; полные ответы 400, 401, 403, 404, 409 на настоящих эндпоинтах |
| `ApiLocaleResolverTests`, `ApiMessagesTests`, `MessageBundleTests`, `LocalizedErrorResponseTests`, `ProfileLocaleStepTests` | выбор языка; тексты и запасные варианты; полнота бандлов; язык ошибок через настоящую цепочку фильтров; шаг профиля с тестовой заменой провайдера |
| `ModularityTests` | границы модулей Modulith (нарушение межмодульного доступа валит сборку), состав из 10 модулей |
| `ModuleMapTests` | объявленные `allowedDependencies` равны карте модулей, в объявлениях нет циклов, обратные вызовы идут по карте |
| `ArchitectureRulesTests` | правила ArchUnit на реальном коде: `shared` и `optimization` не зависят от других модулей, чистота `optimization.engine`, нет `@Lazy` |
| `ArchitectureRulesEffectivenessTests` | те же проверки на заведомо неверном коде из `archfixture` обязаны сработать |
| `migration/` | миграции Flyway на отдельной пустой базе, запуск и перезапуск приложения |

Тесты идут через реальную цепочку фильтров с настоящими cookie сессии и CSRF-токеном (`ApiClient` ведёт cookie-jar и запрашивает токен, как браузер); `@WithMockUser` и пост-процессор `csrf()` не используются. Ограничение MockMvc: нет встроенного сервера, поэтому имя cookie там `SESSION`, а атрибут `SameSite` не отображается — их проверяет `RealServerTests`.

## Открытые решения

Решения команды от 2026-11-03 — в `docs/product/DECISIONS.md` (`D-05`, `D-06`, `D-07`, `D-11`, `D-13`…`D-16`, `D-18`); таблица ниже описывает состояние кода до их реализации.

| Что | Состояние в коде |
|---|---|
| **OPEN-01** — вход, регистрация, восстановление доступа | Временный минимум: e-mail + пароль, без подтверждения e-mail, без восстановления пароля, без MFA. Не считать решением |
| **Приглашения** | Нет. В организацию добавляется только уже зарегистрированный пользователь. Транспорт писем и SMS есть (`B0-09`), почтовый сервис и SMS-провайдер не выбраны |
| **Роль оператора OptiBuy** («staff permissions») | Не реализована. Нужна отдельная модель служебных прав (не членство в организации); доступ оператора к приватным данным определяется отдельно (контракт §10) |
| **Защита входа** | Лимиты частоты на вход и регистрацию есть (`B0-08`). Злоумышленник может на окно (15 мин) заблокировать вход чужому e-mail — смягчение (CAPTCHA, вход по ссылке) в `B1-05`. Лимит по IP за балансировщиком хостинга требует доверенного звена в Nitro (`B0-12`) |
| **Перечисление аккаунтов** | `EMAIL_TAKEN` и 404 при добавлении участника раскрывают, зарегистрирован ли e-mail (так задано требованиями). Регистрация ограничена 10 запросами с IP за час (`B0-08`); добавление участника — пока без лимита |
| **Алгоритм пароля** | bcrypt, предел 72 байта. Для 128 символов — Argon2id (потребует BouncyCastle). Проверка по базам утёкших паролей не подключена |
| **Сессии** | Нет абсолютного срока жизни, списка устройств и выхода со всех устройств; сессии не отзываются при смене пароля (смены пароля пока нет) |
| **Роли организации** | Только `OWNER` и `MEMBER`; нет смены роли, выхода участника из организации, передачи владения, удаления организации и аккаунта (последнее — вопрос персональных данных) |
| **Профиль поставщика без регистрации** (OPEN-02) | Организация-поставщик без участников возможна на уровне данных, но способа «забрать» профиль нет |
| **Филиалы** | Организация-кафе — не физическое место: у неё несколько филиалов, адрес и зона доставки относятся к филиалу (`D-13`). В коде филиалов ещё нет (`B1-09`) |
| **OPEN-03…OPEN-06** | Формат импорта, устаревание цен, правила доставки/минимума, проверка документов и лимиты файлов — влияют на `catalog` и `delivery`; загрузки файлов в API пока нет |
| **OPEN-07** — объём P1 | Помощник и внешний поиск не затрагивают backend-каркас |
| **OPEN-08** — стек, API, схема данных | Этот документ — предложение. Версионирования API (`/api/v1`) нет |
| **Наблюдаемость** | Метрики и трассировка не включены (наружу — только `health`) |

## Оптимизатор оформления (D-35)

**Зависимость.** `com.google.ortools:ortools-java:9.15.6755` (Maven Central, последняя стабильная). Нативные библиотеки (linux-x86-64, linux-aarch64, darwin, win32-x86-64) идут транзитивными артефактами; `Loader.loadNativeLibraries()` вызывается один раз в статическом блоке `engine.Chooser` (распаковка в `java.io.tmpdir`). Образ `backend/Dockerfile` — `eclipse-temurin:25-jre` (Ubuntu, glibc), не Alpine: нативные библиотеки OR-Tools на musl не загрузятся, базу менять нельзя.

**Вход** (`OptimizerInput`, собирает `procurement.CartCalculator`): строки корзины (id строки = id её предложения; `need` — потребность в базовой единице = количество × содержимое единицы продажи, `null` — содержимое неизвестно, строка остаётся как есть; `locked`), кандидаты на каждую строку (своё предложение, другие предложения того же товара любой фасовки и любого поставщика, предложения похожих товаров — топ `CartCalculator.SIMILAR_LIMIT = 5` из `catalog.SimilarProductLookup`, с флагом `alternative`), правила поставщиков (доставка, минимальный заказ, покрытие зоны, срок поставки), `mine` и `blocked` из `relationships.SupplierMarksLookup`, условия (`allowAlternatives`, `allowOverbuy`, `desiredDeliveryDate`) и «сегодня» (Алматы).

**Допустимость** (`engine.Pools`, первая нарушенная причина → `Reason`): строка закреплена → `LOCKED_LINE`; альтернатива без разрешения → `ALTERNATIVES_NOT_ALLOWED`; поставщик в чёрном списке → `BLOCKED`; план «Мои поставщики» и поставщик не отмечен → `NOT_MY_SUPPLIER`; покрытие зоны `NO` → `NO_DELIVERY_TO_ZONE`; `сегодня + leadTimeDays` позже `desiredDeliveryDate` → `TOO_LATE_FOR_DATE` (`leadTimeDays = null` допускается); `ABSENT`; неизвестная цена → `PRICE_UNKNOWN`; фасовка не закрывает потребность точно без `allowOverbuy` → `OVERBUY_NOT_ALLOWED`. Предложение с несравнимой единицей или неизвестным содержимым кандидатом не считается.

**Модель CP-SAT** (`engine.Chooser`). Каждую строку закрывает **ровно одно предложение** (`addExactlyOne` по булевым `x[строка][кандидат]`): число единиц продажи определяется потребностью и фасовкой заранее (точно, либо — с `allowOverbuy` — наименьшее, не меньше потребности; для развеса — кратно шагу и не меньше минимума), поэтому целочисленных переменных нет, модель мала и точна. Сознательные ограничения: строка не делится на несколько фасовок, лишнее ради минимального заказа не докупается. Деньги — целые тиыны (×100). Поставщик «использован» (`y`), если закрывает строку. Доставка: фиксированная `cost·y`; «бесплатно от суммы» — булева `free ⇔ товары ≥ порога`, стоимость `otherwise·(y − free)`; бесплатная — 0; неизвестная (`BY_AGREEMENT`, `UNKNOWN`, зона не `YES`, цена ниже порога не задана) вносит 0 в известный итог, но план получает `confirmed = false` и `clarifications`. Минимальный заказ: `y ⇒` товары (плюс доставка, если `includesDelivery = YES` и доставка известна) ≥ минимума; неизвестный минимум или неизвестное `includesDelivery` допускается и уходит в `MINIMUM_UNKNOWN`. Цели лексикографически, каждая минимизируется и затем фиксируется: `CHEAPEST` и `MY_SUPPLIERS` — известный итог, число поставщиков, число замен, позиция предложений (чтобы равные результаты выходили одинаково); `FEWER_DELIVERIES` — число поставщиков, итог, замены, позиция. Детерминизм: один поток, `random_seed = 1`, фиксированный порядок переменных. Лимит 2 с на план; если оптимум не доказан, берётся лучший найденный, `OptimizerResult.notProvenOptimal` и предупреждение в журнале.

**Нет допустимого плана.** `feasible = false`, `parts` пуст. `unmet`: строки без допустимого предложения — объединение причин; если у каждой строки предложения есть, а плана нет, виноват только минимальный заказ: строки, все предложения которых у поставщиков, не способных набрать минимум даже на всех своих строках; иначе строки, отданные таким поставщикам в плане без минимумов; иначе все строки (`MINIMUM_NOT_MET`). `excluded`: поставщик с предложениями, не попавший в план из-за правила (приоритет причин — порядок `Reason`) или не способный набрать минимум; поставщик, который просто не лучший, не перечисляется.

**Объяснения.** `PlanPart.why`: `AS_IN_CART` (все строки части как в корзине), `ONLY_OPTION` (у каждой строки одно допустимое предложение), `CHEAPEST_FOR_LINES` (каждая строка у самого дешёвого допустимого предложения), `SAVES_DELIVERY` (дороже по строке ради доставки или минимума), `MY_SUPPLIER`. `change` строки: `ALTERNATIVE`, затем `SUPPLIER`, затем `PACK`. `confirmed` = итог известен и нет уточнений, кроме `AVAILABILITY_UNKNOWN` (неизвестное наличие сумму не меняет). `recommended` — допустимый план с наименьшим подтверждённым итогом; подтверждённых нет — наименьший известный итог среди допустимых; при равенстве первый в порядке `AS_IS`, `CHEAPEST`, …

**Дороже корзины не предлагаем (D-44).** `OptimizerEngine` убирает из результата план, чья известная сумма больше известного итога `AS_IS`; для `FEWER_DELIVERIES` сначала повторяет поиск с верхней границей суммы (`costLimit` в `Chooser`). Итог `AS_IS` неизвестен — план остаётся.

**procurement.** `cart_line.locked` и `purchase.options` (`V013`); `PUT …/cart/lines/{offerId}` принимает `{quantity, locked?}`; `POST …/cart/checkout-preview` — необязательное тело `CheckoutOptions`; `checkout` — `{plan, options, fingerprint, desiredDeliveryDate}`, план строится заново с теми же `options`, недопустимый — `409 PLAN_NOT_AVAILABLE`. Отпечаток включает строки (цена, наличие, `locked`), условия, отметки поставщиков и все планы. Закупка хранит `plan` (`AS_IS|CHEAPEST|FEWER_DELIVERIES|MY_SUPPLIERS|LEGACY`), `options` и снимки строк с `need`, `purchased`, `overbuy`, `change`.

## Модуль `sourcing` — поиск поставщика вне платформы (D-36)

Контракт — `docs/api/10-sourcing.md`; миграция `V014__sourcing.sql`; пакет `kz.optibuy.sourcing` (`api`, `service`, `service/match`, `service/source`, `persistence`). Зависит от `identity` (`OrganizationAccess`, `CafeBranches.requireCafe`), `reference` (`CategoryDirectory.selectableIdsBySlug`, `find`), `catalog` (`VerifiedProductNames.list`: названия проверенных товаров с категорией, только чтение) и `shared` (`RateLimiter`, `OutboundMessages`, `ApiMessages`). Карта зависимостей и `ModuleMapTests` обновлены; никто от модуля не зависит.

**Эндпоинты** (`PURCHASES_EDIT` — создание и отметка, `PURCHASES_READ` — чтение; только организация-кафе, иначе `404`/`403`; чужая заявка — `404`): `POST …/sourcing-requests` (`201`), `GET …/sourcing-requests/{requestId}`, `POST …/sourcing-requests/{requestId}/candidates/{candidateId}/contacts` (идемпотентна). Все три в `RouteRegistry`; у третьего два вложенных объекта, поэтому он в `RouteChecks.INNER_OBJECT_CHECKED`. Новый код ошибки `SOURCING_UNAVAILABLE` (`503`: нет ни одного включённого источника; заявка не создаётся, лимит не тратится). Поля заявки проверяет Bean Validation (`400 VALIDATION_FAILED`, `errors[]`; пробелы по краям не считаются), неверный канал — `400` на поле `channel`.

**Порядок `create`:** доступ → кафе → `503` → лимит `sourcing-search-org` → классификатор → поиск (вне транзакции, до `search-timeout`) → короткая транзакция с записью заявки и кандидатов. Язык текста и причин — язык запроса (`ru` по умолчанию, `kk`); хранятся готовыми, название категории берётся на языке чтения.

**Классификатор** (`service/match`, без LLM): `lexicon.tsv` (19 категорий `demo-*`: синонимы ru/kk, фразы для 2ГИС, стемы рубрик, «чужие» рубрики) и наивный Байес на стемах слов и символьных 3-граммах с границами слова. Обучается лениво при первом запросе и раз в час (`@Scheduled`, выключается `optibuy.sourcing.classifier.retrain-enabled=false`) на лексиконе и названиях проверенных товаров каталога; модель неизменяема и подменяется целиком. Порог: апостериорная вероятность ≥ 0,6 и хотя бы одно известное слово, иначе категория `null`. Слаг категории без строки в лексиконе работает без фраз; строка лексикона без категории в БД даёт фразы поиска, но `category: null`. Тест точности — `CategoryClassifierTests` (≥ 85 % на фиксированном наборе запросов, на лексиконе без БД).

**Источники** (`service/source`): `SupplierSource` (`TwoGisSource`, `WebSearchSource`) за интерфейсом `ExternalHttp`; страницы — `PageFetcher` (`SafePageFetcher`). Порядок: 2ГИС (фразы категории и «{запрос} оптом»); для записи без телефона веб-поиск «{название} Алматы телефон»; чтение сайтов кандидатов; если хороших меньше пяти, веб-поиск «{запрос} оптом Алматы поставщик». Оценка и склейка — `CandidateAssembler`; WhatsApp по мобильному номеру (`70x`, `747`, `771`, `775`–`778`) выводится как `derived`. Ключи, телефоны, адреса и названия кандидатов в логи не попадают.

**Защита от SSRF** (`UrlGuard`, `PageTransport.Sockets`): только `http`/`https`, порты 80/443, без user info; хост-«число» в любой форме (`2130706433`, `0x7f…`, `127.1`) отклоняется до DNS; имя разрешается один раз, **все** адреса должны быть публичными (не loopback, any-local, link-local, site-local, CGNAT `100.64/10`, multicast, ULA `fc00::/7`, служебные диапазоны IPv4, IPv6 с вложенным IPv4 — mapped, compatible, NAT64, 6to4 — по вложенному адресу), и сокет открывается к выбранному адресу, а не к имени. Редиректы вручную (≤ 3, каждый проверяется заново), таймаут 4 с на соединение и чтение, ≤ 512 КБ, только `text/html`. Содержимое страницы — данные: из него регулярными выражениями берутся телефоны, e-mail, `wa.me`, `t.me` и слова для оценки.

**Приглашение:** при первой отметке кандидата (`InviteScheduler`, в той же транзакции) контакты нормализуются (`tel:+7…`, `mail:…`, `tg:…`), берётся HMAC-SHA256 с `SOURCING_CONTACT_SECRET`, каждый хэш вставляется `INSERT … ON CONFLICT DO NOTHING` в фиксированном порядке. Если хотя бы один уже был, приглашения нет; иначе строка `sourcing_notice` `PENDING` с `send_after = now + notice-delay` (канал `EMAIL`, если есть e-mail, иначе `WHATSAPP` по номеру). Второй параллельный клик ждёт первую транзакцию и ничего не планирует. `NoticeProcessor` (фоновая задача раз в минуту, `optibuy.sourcing.worker.enabled`; в тестах выключена, тесты вызывают `processDue(Instant)`) берёт созревшие строки `FOR UPDATE SKIP LOCKED` с арендой 10 минут и отправляет вне транзакции. E-mail идёт через `OutboundMessages.enqueue` (строка становится `QUEUED` в той же транзакции; почта выключена — `NO_CHANNEL`); WhatsApp — через `WhatsAppCloudClient` (шаблон, `Authorization: Bearer`; без токена, номера и шаблона — `NO_CHANNEL`; до 3 попыток при временной ошибке). Без `SOURCING_REGISTER_URL` — `NO_CHANNEL`. Текст — без названия кафе, количества и комментария; адрес стирается из строки после завершения. Сроки хранения (`SourcingCleanup`): заявки — `retention` (30 дней), завершённые приглашения — 30 дней; `sourcing_contacted` не удаляется.

**Настройки** (`optibuy.sourcing.*`, значения в `application.yml`, секретов по умолчанию нет): `TWOGIS_API_KEY`, `TWOGIS_REGION_ID`, `WEB_SEARCH_PROVIDER` (`none`, `serpapi` или `brave`), `WEB_SEARCH_API_KEY`, `SOURCING_CONTACT_SECRET` (≥ 32 байт; обязателен, только если включён хотя бы один источник: без источников приложение стартует, а поиск отвечает `503`), `SOURCING_REGISTER_URL`, `WHATSAPP_CLOUD_TOKEN`, `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_TEMPLATE`, `WHATSAPP_API_VERSION`, `SOURCING_NOTICE_DELAY` (`PT10M`), `SOURCING_SEARCH_TIMEOUT` (`PT12S`), `SOURCING_RETENTION` (`P30D`), `SOURCING_WORKER_ENABLED`, `SOURCING_CLEANUP_ENABLED`, `SOURCING_CLASSIFIER_RETRAIN_ENABLED`. Google Custom Search JSON API не используется.

**Тесты:** `SourcingApiTests` (контракт, валидация, `503`, лимит, изоляция организаций, отметка, дедуп приглашения между кафе и гонка), `SourcingNoticeTests` (обработчик, текст, каналы, повторы, `WhatsAppCloudClient`, срок хранения), юнит-тесты `service/match` и `service/source` (SSRF-защита с адресами `127.0.0.1`, `localhost`, `[::1]`, `[::ffff:127.0.0.1]`, `2130706433`, редирект на частный адрес; разбор образцов JSON 2ГИС, SerpAPI, Brave; оценка; бюджет времени). В интеграционных тестах источник — `FakeSupplierSource` из `SourcingTestConfiguration` (импортируется `@IntegrationTest` и `RouteAccessRealHttpTests`), сети нет. Эталоны контракта — `docs/api/fixtures/sourcing/`.

**Не проверено на живых сервисах:** 2ГИС Places API 3.0 (разрешение ключа на контакты, формат `contact_groups`, поиск региона `2.0/region/search`), SerpAPI, Brave Search, WhatsApp Cloud API (шаблон, одобрение Meta), TLS-соединение `SafePageFetcher` с настоящими сайтами. Юридическую сторону рассылки приглашений без согласия получателя до включения проверить с юристом (`D-36`).

## Адрес поставщика (D-37)

Контракт — `docs/api/06-supplier.md` («Адрес поставщика»), `03-catalog.md` (`SupplierAddressView`); миграция `V015__supplier_address.sql`.

**`supplier`.** Адрес — колонки `address_city|street|building|unit|comment|lat|lng` у `supplier` (все `NULL`, пока поставщик адрес не дал; `CHECK`: улица, дом и город заданы вместе, `lat`/`lng` вместе, точка внутри Алматы). Публичный тип модуля — `supplier.SupplierAddress` (`line(Locale)` собирает строку «Алматы, улица, дом, офис N» / «…, кеңсе N»: название улицы как ввели, слово «офис» не добавляется, если единица уже начинается с буквы); `SupplierCard.address` отдаёт его модулям выше, `findAll` грузит поставщиков пачкой, поэтому в списках предложений нет запроса на каждое. Профиль: `SupplierProfile.address` в `GET` и `PATCH`; в `PATCH` нет поля — не менять, `null` — очистить, объект — заменить целиком (разбор в `UpdateSupplierProfileRequest` через `JsonNode`, как у `description`). Проверки — `SupplierProfileService.checkedAddress`: город `ALMATY`, улица ≤ 200 и дом ≤ 50 обязательны, офис ≤ 50, комментарий ≤ 500, точка — обе координаты и внутри Алматы, иначе `400 VALIDATION_FAILED` на `address.location` (`VALIDATION.locationOutsideAlmaty` / `locationOutOfRange`). Правка адреса не трогает даты цен и наличия (`S-03`) и проверяет `version`, как весь профиль. `update` больше не одна транзакция: доступ → проверка → геокодер → запись в `TransactionTemplate`.

**`shared.geo`.** `Geocoder.locate(addressLine, timeout) → Optional<GeoPoint>`; `TwoGisGeocoder` (`GET https://catalog.api.2gis.com/3.0/items/geocode?q=…&fields=items.point&key=…`, таймаут 3 с, точки вне Алматы отбрасываются, ни ключ, ни URL в логи и ошибки не попадают) включается, если задан `optibuy.geo.twogis-key` (`TWOGIS_API_KEY`, тот же ключ, что у `sourcing`); без ключа — `NoGeocoder`. Рамка Алматы одна — `AlmatyArea` (`lat 42.9..43.6`, `lng 76.6..77.3`), в миграции она повторена, `AlmatyAreaTests` сверяет. Если клиент прислал адрес без `location`, сервис ищет точку **до** транзакции записи (сеть внутри транзакции БД не вызывается); не нашлось, ошибка или таймаут — `location: null`, не ошибка. Присланная клиентом точка геокодер не вызывает.

**Каталог.** `SupplierAddressView {line, comment, location}` — в `Offer.supplierAddress` везде, где отдаётся `CatalogOffers.OfferView` (список предложений товара, предложение, предложения поставщика), и в `SupplierProfileView.address`. `SupplierOffer` (кабинет поставщика, оператор) — `Omit<Offer, …>` в контракте; поле `supplierAddress` в нём не отдаётся.

**Демо.** `DemoDataLoader.ensureAddresses` при каждом запуске дописывает выдуманные адреса (реальные улицы Алматы, выдуманные номера домов, координаты внутри рамки) пяти демо-поставщикам, у которых адреса ещё нет; `DemoAccounts` — поставщику демо-аккаунта. Это синтетика (`D-29`).

**Тесты:** `SupplierAddressApiTests` (задать, оставить, заменить, очистить; пределы; точка вне Алматы; геокодер: вызван без `location`, не вызван с ней, не внутри транзакции, сбой/пусто/точка вне Алматы → `location: null`; версия; даты цен; изоляция организаций, кафе — `404`), `CatalogSupplierAddressApiTests` (ru/kk строка, предложения и профиль, число запросов не зависит от числа поставщиков), `TwoGisGeocoderTests` (сохранённый ответ `src/test/resources/geo/2gis-geocode.json`), `AlmatyAreaTests`. В интеграционных тестах геокодер — `FakeGeocoder` из `GeoTestConfiguration` (импортируется `@IntegrationTest`), сети нет.

**Не проверено на живом 2ГИС:** формат ответа `items/geocode` с `fields=items.point` (поля `point.lat`/`point.lon`) снят с документации, не с живого вызова; права ключа на геокодер; качество разбора адресов без типа улицы («Абая 10»).

## Самовывоз и адрес доставки (D-38, D-39)

**delivery.** `delivery_terms.pickup_available` (по умолчанию false) и `pickup_note_ru/kk` (`V016`); `PUT …/supplier/delivery-terms` принимает необязательный `pickup {available, note}` (нет — не меняется, примечание до 500 знаков). `DeliveryTermsInfo.pickup`, `DeliveryTermsDirectory.pickupAvailable(ids)` — один запрос на пачку. Адрес поставщика для самовывоза не обязателен.

**catalog.** `DeliveryTermsView.pickup` (примечание на языке запроса) и `Offer.pickupAvailable` (в `SupplierOffer` нет), пачкой по поставщикам страницы.

**procurement.** Таблица `cart_supplier_pickup (cart_id, supplier_id)`; `PUT …/cart/suppliers/{supplierId}/pickup?branchId=` (`PURCHASES_EDIT`, запись в `RouteRegistry`): поставщик без строк — 404, включить у поставщика без самовывоза — `409 PICKUP_NOT_AVAILABLE`. Флаг убирается вместе с последней строкой поставщика, при очистке корзины и при оформлении; применяется, только пока поставщик разрешает самовывоз. `CartCalculator` для применённого флага даёт оптимизатору `DeliveryRule.Pickup` + покрытие `YES` + без срока поставки, флаги входят в `fingerprint`. Оформление принимает `deliveryAddress` и `supplierDeliveryAddresses[]` (проверка как у адреса филиала, пути полей; поставщик вне плана — 400; приоритет поставщик, общий, филиал; к самовывозу не применяются; в отпечаток не входят). `sub_order` хранит `fulfillment`, `pickup_address` (строка адреса поставщика), `delivery_address jsonb`, `delivery_address_changed`; для старых строк `PurchaseStore` читает адрес из снимка филиала закупки, историю не переписывает. `RequestTexts`: «Самовывоз: заберём сами» + адрес поставщика либо «Нужна доставка: …»; при изменённом адресе — вопрос о стоимости и сроке.

**optimization.** `DeliveryRule.Pickup` и `DeliveryKind.PICKUP`: известный ноль; минимальный заказ действует, зона и дата не применяются.

## Статистика и аналитика (D-40)

Контракт — `docs/api/11-analytics.md`; миграция `V017__analytics.sql`; пакет `kz.optibuy.analytics` (`api`, `service`, `persistence`). Вершина графа модулей: зависит от `identity`, `supplier`, `catalog`, `procurement`, `reference`, `shared`; никто от него не зависит (`ModuleMapTests.nothingDependsOnAnalytics`).

**События без обратной связи.** `catalog` публикует из базового пакета `SupplierProfileViewed` и `OffersShown` (после успешного чтения кафе, только для кафе: у поставщика и оператора чтение каталога даёт `404`), `procurement` — `CartLineAdded` (при записи строки корзины). `DailyRecorder` слушает их `@TransactionalEventListener(AFTER_COMMIT, fallbackExecution = true)` и пишет в транзакции `REQUIRES_NEW` (в `afterCommit` собственной транзакции у соединения уже нет); любой сбой ловится и пишется предупреждением без id пользователя, чтение и корзина не ломаются. Запись — `INSERT … ON CONFLICT DO NOTHING` в `analytics_supplier_daily` по ключу (поставщик, день Алматы, кафе, вид, предложение): одно кафе × объект × день = один факт. Таблица внесена в `DatabaseState.NOT_DATA` (успешное чтение кафе пишет счётчик).

**Статистика поставщика** (`GET …/supplier/analytics`, `SUPPLIER_DATA_READ`, через `SupplierDirectory.authorizeOwn`: кафе и чужая организация — `404`; поставщик всегда свой). Считается **вживую** индексными запросами (факты по `(supplier_id, day)`, подзаказы по `ix_sub_order_supplier_created`), поэтому `updatedAt` = «сейчас»; отдельных агрегатов и 15-минутного кэша нет. Заказы, подтверждённые, число кафе, новые/вернувшиеся, деньги, топ предложений и пары берёт `procurement.PurchaseStatistics` (SQL по `sub_order.lines` JSONB; в сумму входят только строки с известным итогом, неизвестная цена не ноль). Число кафе `< 3` — `null`, пара — от 3 совместных подзаказов. Каждая дата периода есть в `daily`. Период: по умолчанию 30 дней, `from > to` или > 366 дней — `400 VALIDATION_FAILED`.

**Итоги кафе** (`GET …/insights`, `PURCHASES_READ`, только кафе; `POST …/insights/activity`, `204`). Закупки, поставщики, суммы, топы, месяцы — `PurchaseStatistics.forCafe`; `medianPurchaseMinutes` — по `purchase.cart_started_at` (самая ранняя строка корзины, ставится в `Checkouts`; у старых `null`). Активное время: `cafe_activity_daily (организация, пользователь, день, экран)`; значения 0…3600, не больше 16 ч в день на пользователя (под `pg_advisory_xact_lock`, лишнее отбрасывается молча).

**Аналитика продукта** (`POST /api/analytics/batch` → `202 {accepted, rejected}`, `POST /api/analytics/rating` → `204`; любой вошедший пользователь, маршруты без организации, в `RouteRegistry` как `authenticated`). Псевдоним `analytics_subject`, ключ `analytics_subject_key.key = HMAC-SHA256(ANALYTICS_SUBJECT_SECRET, userId)`; создаётся при первой отправке (гонка: `ON CONFLICT DO NOTHING`, проигравший удаляет свою пустую запись). События и оценки хранят только `subject_id` и поля схемы; время — с точностью до минуты, `analytics_subject.created_at` — до дня. Событие разбирается как `JsonNode` и проверяется по строгой схеме (`EventValidator`: списки имён, шагов, ролей; алфавит `page` `[a-z0-9/_\[\]-]` ≤ 100 и `key` `[A-Z0-9_]{1,40}`; диапазоны; лишнее поле — отбрасывает событие); целая пачка — `400`, только если `events` не массив, пуст или > 500. Порядок: `503` (нет секрета) → форма пачки → псевдоним → лимит (`analytics-batch-subject` 30/ч, `analytics-rating-subject` 20/ч, субъект — псевдоним) → запись. **Журнал запросов** этих двух маршрутов не пишет id пользователя: `shared.logging.UserlessRoutes` (явный список путей) отключает `UserLogFilter` для них. IP и User-Agent не сохраняются.

**Настройки** (`optibuy.analytics.*`): `ANALYTICS_SUBJECT_SECRET` (≥ 32 байт, без значения по умолчанию; не задан — приложение стартует, оба маршрута отвечают `503 ANALYTICS_UNAVAILABLE`; задан короче — старт останавливается), `ANALYTICS_EVENT_RETENTION` (`P400D`: события и оценки), `ANALYTICS_ACTIVITY_RETENTION` (`P1095D`: активное время кафе и дневные факты поставщика), `ANALYTICS_CLEANUP_ENABLED`, `ANALYTICS_CLEANUP_INTERVAL`; `RATE_LIMIT_ANALYTICS_BATCH_LIMIT/WINDOW`, `RATE_LIMIT_ANALYTICS_RATING_LIMIT/WINDOW`. `AnalyticsCleanup` также удаляет псевдонимы старше срока без событий и оценок.

**Тесты:** `SupplierAnalyticsApiTests`, `CafeInsightsApiTests`, `ProductAnalyticsApiTests` (псевдоним, колонки таблиц, схема события, лимиты, журнал), `AnalyticsUnavailableTests` (`503` в контексте без секрета), `AnalyticsCleanupTests`; сценарии эталонов — `ContractShapeTests`, эталоны — `docs/api/fixtures/analytics/`. `RouteEntry.recordsOwnUsage()` — запись, которую вправе делать любая роль организации (активное время при `PURCHASES_READ`): проверки не требуют отказанной роли.
