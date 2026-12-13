# OptiBuy backend

Spring Boot 4.1 / Java 25 modular monolith (Spring Modulith), PostgreSQL 18, Flyway, server-side sessions.
Architecture, security model, error format and module contracts: [`docs/architecture/backend.md`](../docs/architecture/backend.md).

## Prerequisites

* JDK 25 (`java -version` → 25.x). Maven is not needed: use the wrapper `./mvnw` (`mvnw.cmd` on Windows).
* Docker — the tests start a PostgreSQL 18 container (Testcontainers), and local runs use PostgreSQL from `compose.yaml`.

## Environment variables

| Variable | Default | Meaning |
|---|---|---|
| `DB_URL` | **required** | JDBC URL, e.g. `jdbc:postgresql://localhost:5432/optibuy` |
| `DB_USERNAME`, `DB_PASSWORD` | **required** | database credentials (never put them into `application.yml`) |
| `SESSION_COOKIE_SECURE` | `true` | `Secure` flag of the session and `XSRF-TOKEN` cookies. Set `false` **only** for local HTTP |
| `CORS_ALLOWED_ORIGINS` | empty | comma-separated exact origins allowed to call the API from a browser; empty = no cross-origin access (the frontend uses a same-origin proxy) |
| `IDEMPOTENCY_RETENTION` | `PT24H` | how long a saved idempotent response is kept and replayed (1 minute … 30 days; the default is a proposal, `B0-07`) |
| `IDEMPOTENCY_WAIT_TIMEOUT` | `PT3S` | how long a request waits for a concurrent one with the same `Idempotency-Key` before `409` (1 ms … 30 s); it holds a pool connection meanwhile |
| `IDEMPOTENCY_CLEANUP_ENABLED`, `IDEMPOTENCY_CLEANUP_INTERVAL` | `true`, `PT15M` | background deletion of expired idempotency keys |
| `RATE_LIMIT_SECRET` | — (required) | HMAC key of the rate limit counters, at least 32 bytes; changing it resets all counters (B0-08) |
| `TRUSTED_PROXIES` | empty | comma-separated addresses or CIDR blocks whose `X-Forwarded-For` names the client; empty trusts nobody. Behind the Nuxt proxy: its single address, never a subnet (that would trust the gateway of the host port), and the backend must not be reachable around it |
| `RATE_LIMIT_LOGIN_IP_LIMIT`, `RATE_LIMIT_LOGIN_IP_WINDOW` | `50`, `PT15M` | login attempts per client address (`D-22`) |
| `RATE_LIMIT_LOGIN_EMAIL_LIMIT`, `RATE_LIMIT_LOGIN_EMAIL_WINDOW` | `10`, `PT15M` | login attempts per normalized e-mail, existing or not |
| `RATE_LIMIT_REGISTER_IP_LIMIT`, `RATE_LIMIT_REGISTER_IP_WINDOW` | `10`, `PT1H` | registrations per client address |
| `RATE_LIMIT_CLEANUP_ENABLED`, `RATE_LIMIT_CLEANUP_INTERVAL` | `true`, `PT15M` | background deletion of ended rate limit windows |
| `OUTBOUND_KEYS` | — (required) | AES-256 keys of the e-mail/SMS queue, `id:base64,id:base64`, each 32 random bytes (`openssl rand -base64 32`). Keep an old key listed while messages under it may wait (`OUTBOUND_MAX_TTL`); a dropped key makes those messages fail as `UNREADABLE` (B0-09, `D-23`) |
| `OUTBOUND_ACTIVE_KEY` | — (required) | id of the key new messages are encrypted with |
| `MAIL_ENABLED` | `false` | send e-mail over SMTP; `true` needs `SPRING_MAIL_HOST` (and `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` as the server wants) and `MAIL_FROM`. Off: queueing an e-mail throws `ChannelDisabledException` |
| `MAIL_FROM` | empty | sender address; also the domain of the `Message-ID` |
| `MAIL_OPERATION_TIMEOUT` | `PT10S` | limit of each SMTP network operation (`smtp` and `smtps`); the whole conversation is cut at 6 times this, and `OUTBOUND_LEASE` must be at least 12 times longer |
| `SMS_ENABLED` | `false` | no SMS provider is integrated yet: `true` stops the start |
| `OUTBOUND_WORKER_ENABLED`, `OUTBOUND_POLL_INTERVAL`, `OUTBOUND_CONCURRENCY` | `true`, `PT1S`, `2` | background sender of this instance: pause between looks at the queue, messages sent at once (1…32) |
| `OUTBOUND_LEASE` | `PT2M` | how long a claimed message is held before another worker may take it over |
| `OUTBOUND_MAX_ATTEMPTS`, `OUTBOUND_RETRY_INITIAL_DELAY`, `OUTBOUND_RETRY_MAX_DELAY` | `6`, `PT30S`, `PT15M` | attempts in all and the doubling pause between them (±20 % jitter) |
| `OUTBOUND_DEFAULT_TTL`, `OUTBOUND_MAX_TTL` | `PT1H`, `P1D` | how long a message may still be sent, when the caller does not say / at most |
| `OUTBOUND_CLEANUP_ENABLED`, `OUTBOUND_CLEANUP_INTERVAL`, `OUTBOUND_RETENTION` | `true`, `PT1H`, `P30D` | deletion of finished messages (their ciphertext is erased at once, the row after the retention) |
| `OPTIBUY_FILES_STORE` | `db` | where the bytes of uploaded files (product pictures, D-32) are kept: `db` (table `stored_file_blob` in PostgreSQL; the Render stand) or `s3` (a private bucket of MinIO or any S3-compatible service). The API is the same either way. A file is read from the store it was written to: switching the store later does not move files |
| `OPTIBUY_FILES_S3_ENDPOINT`, `OPTIBUY_FILES_S3_ACCESS_KEY`, `OPTIBUY_FILES_S3_SECRET_KEY` | empty | only with `OPTIBUY_FILES_STORE=s3` (all three required then, or the start stops): endpoint URL (`http://minio:9000`) and the account of the bucket; never put the keys into `application.yml` or the repository |
| `OPTIBUY_FILES_S3_BUCKET`, `OPTIBUY_FILES_S3_REGION`, `OPTIBUY_FILES_S3_PATH_STYLE` | `uploads`, `us-east-1`, `true` | the bucket (private; `compose.yaml` creates it in `minio-init`), the region the SDK signs with, and `http://host/bucket/key` addressing that MinIO needs |
| `MAX_REQUEST_BODY_SIZE` | `1MB` | largest request body except `multipart/*`; larger gets `413 PAYLOAD_TOO_LARGE`. The Nuxt proxy has the same bound (`NUXT_API_MAX_BODY_BYTES`); keep them equal |
| `MANAGEMENT_PORT` | `8081` | actuator port (`health`, read-only `metrics`); do not publish it to the internet |
| `LOG_FORMAT` | `ecs` | console log format (B0-10, `D-24`): `ecs` (default), `logstash` or `gelf` — JSON, every string value masked; `kz.optibuy.shared.logging.MaskedTextLogFormatter` — plain text for a developer, masked the same way. Spring Boot's own text format is unmasked: do not use it |
| `LOGGING_LEVEL_KZ_OPTIBUY_REQUEST` | `info` | the one line per request (method, route pattern, status, duration, `user.id`); `warn` turns it off |
| `SERVER_PORT` | `8080` | API port |

## Run locally

1. Start PostgreSQL from the repository root (creates `.env` from `.env.example` first, see `compose.yaml`):

   ```bash
   docker compose up -d postgres
   ```

2. Run the backend against it (bash; values must match your `.env`; the compose file publishes PostgreSQL on `127.0.0.1:${POSTGRES_PORT:-5432}`):

   ```bash
   cd backend
   export DB_URL=jdbc:postgresql://localhost:5432/optibuy
   export DB_USERNAME=optibuy DB_PASSWORD=change-me
   export SESSION_COOKIE_SECURE=false          # plain HTTP on localhost
   ./mvnw spring-boot:run
   ```

   PowerShell: `$env:DB_URL = '...'; $env:SESSION_COOKIE_SECURE = 'false'; .\mvnw.cmd spring-boot:run`.

   Flyway creates the schema on start, no manual SQL is needed. API: <http://localhost:8080/api>, health: <http://localhost:8081/actuator/health>.

3. No local PostgreSQL at all? Run `kz.optibuy.TestOptiBuyApplication` (test sources) from the IDE: it starts the app against a throw-away Testcontainers database and needs no environment variables.

The whole stack (PostgreSQL + backend + frontend) is started from the repository root with `docker compose up --build -d`.

### Try the API

State-changing requests need the CSRF header (see the architecture document):

```bash
B=http://localhost:8080
curl -s -c jar -b jar $B/api/auth/csrf
T=$(awk '$6=="XSRF-TOKEN"{print $7}' jar | tail -1)
curl -s -c jar -b jar -X POST $B/api/auth/register -H 'Content-Type: application/json' -H "X-XSRF-TOKEN: $T" \
  -d '{"email":"owner@example.com","password":"correct horse battery","displayName":"Owner"}'
curl -s -c jar -b jar -X POST $B/api/auth/login -H 'Content-Type: application/json' -H "X-XSRF-TOKEN: $T" \
  -d '{"email":"owner@example.com","password":"correct horse battery"}'
T=$(awk '$6=="XSRF-TOKEN"{print $7}' jar | tail -1)    # the login rotates the token
curl -s -c jar -b jar -X POST $B/api/organizations -H 'Content-Type: application/json' -H "X-XSRF-TOKEN: $T" \
  -d '{"name":"My cafe","type":"CAFE"}'
curl -s -b jar $B/api/auth/me
```

Passwords: at least 12 characters, at most 72 bytes in UTF-8 (bcrypt limit).

Every API route must be in `RouteRegistry` (tests), or the build fails: see "Реестр маршрутов" in `docs/architecture/backend.md`.

Quantities, packages and prices are in `shared.measure`: see `docs/architecture/backend.md`. Never `double`, and an unknown price is empty, not zero.

Errors come in Russian or Kazakh (an unreviewed draft) by `Accept-Language`, Russian by default: `curl -H 'Accept-Language: kk' $B/api/auth/me`. How languages and texts work: [`docs/architecture/backend.md`](../docs/architecture/backend.md), section «Язык ответа».

## Tests

```bash
./mvnw clean verify                    # everything (Docker must be running)
./mvnw test -Dtest=AuthFlowTests       # one class
./mvnw test -Dtest='ModularityTests,ModuleMapTests,ArchitectureRules*Tests'   # architecture only (no Docker needed)
./mvnw test -Dtest='*Migration*,FlywayStartupTests'   # migrations only
```

Integration tests use PostgreSQL 18 from Testcontainers (one shared container per run, plus one more for the migration tests in `FreshDatabase`; pools are kept small, see `TestcontainersConfiguration`) with the production Flyway migrations, and go through the real filter chain with a real session cookie and CSRF token. If Testcontainers cannot reach Docker, fix Docker instead of skipping the tests.

## Granting an operator

For the pilot an operator is granted by SQL (`D-27`); there is no API for it. The user has to be registered first.

```sql
INSERT INTO staff_member (user_id, role, created_at)
SELECT id, 'OPERATOR', now() FROM user_account WHERE email = 'operator@example.com';
```

The e-mail is stored lower-case. To revoke: `DELETE FROM staff_member WHERE user_id = (SELECT id FROM user_account WHERE email = 'operator@example.com');`. `GET /api/auth/me` then returns `staffRole` `OPERATOR` or `null`; a session that is already open sees the change on the next request.

## Publishing a supplier (pilot)

A supplier profile is made on the first visit to its cabinet and is not shown to cafés (`published_at` is `NULL`, status `UNVERIFIED`). For the pilot an operator verifies and publishes it by SQL (`D-27`); there is no API for it yet. Only a published profile, its offers and its products reach cafés (`D-07`).

```sql
UPDATE supplier SET verification_status = 'VERIFIED', published_at = now()
WHERE organization_id = (SELECT id FROM organization WHERE name = 'Supplier name' AND type = 'SUPPLIER');
```

Check that exactly one row changed: organization names are not unique, so look the organization up first (`SELECT id, name FROM organization WHERE type = 'SUPPLIER';`) and use its `id` if two share a name. To unpublish, and to reject a profile:

```sql
UPDATE supplier SET published_at = NULL, verification_status = 'UNVERIFIED'   -- or 'REJECTED'
WHERE organization_id = (SELECT id FROM organization WHERE name = 'Supplier name' AND type = 'SUPPLIER');
```

The change shows on the next request, with no restart. The supplier editing its profile or delivery terms never changes these two columns.

## Demo data

For a stand that has to show something (the café catalog, carts, the solver) there is an invented market of Almaty. It is loaded by `DemoDataLoader` only when the Spring profile `demo` is active: `SPRING_PROFILES_ACTIVE=demo` (the compose stand reads it from `.env`, see `.env.example`; with `./mvnw spring-boot:run` use `-Dspring-boot.run.profiles=demo`). Without the profile nothing is loaded: not in the tests' default context, not in production.

**Everything in it is made up.** The suppliers, the prices and the terms of delivery say nothing about the real market. Every record has `is_demo = true`, every source is `DEMO`, and the supplier names start with `DEMO ·`.

What it makes, once (a restart adds nothing; an import that was cut short is finished on the next start):

- 6 categories (`demo-*`, ru/kk, with characteristics) and the 8 districts of Almaty as delivery zones (an existing zone of the same name is reused);
- 50 products, all verified (`resources/demo/products.csv`);
- the demo operator `demo-operator@optibuy.local`, a user nobody can sign in as (its password hash can never match);
- 5 suppliers that nobody manages, `VERIFIED` and published, with different terms of delivery (`FIXED`, `FREE_FROM`, `BY_AGREEMENT`, `UNKNOWN`; minimum order none, an amount or unknown; some districts not served);
- about 80 offers. They are **not** inserted: the CSV of each supplier (`resources/demo/*.csv`, in different formats: `;`, `,`, tab, UTF-8 with and without BOM, Windows-1251; prices per pack and per kg; packs in ml and g; some prices missing) goes through the same import as a real price list (`PriceImports`): it is read, judged row by row, a price that is missing is accepted as «цена по запросу», then published. So the demo also exercises the import.

### Product pictures (D-30)

The prepared (presentation) catalog has pictures: 51 WebP files in `frontend/public/product-images/` (licences and sources in `SOURCES.md` there). They are only for the local test and the presentation, not for production. `products.csv` has the picture slug in its last column; with `optibuy.demo.image-base-url` (env **`DEMO_IMAGE_BASE_URL`**, profile `demo` only) the loader sets `product.image_url = <base>/<slug>.webp` for every prepared product when it makes the base (once, D-42; a later change of a slug needs a migration, see `V020`). Empty = `image_url` stays as it is. A URL is replaced only when it is empty or already ends in `/product-images/<slug>.webp` (the URL of an older base), so an operator's URL on another host is never overwritten.

- **Local compose stand:** the `minio` service (S3 API `127.0.0.1:${MINIO_PORT:-9000}`, console `127.0.0.1:${MINIO_CONSOLE_PORT:-9001}`, login `MINIO_ROOT_USER`/`MINIO_ROOT_PASSWORD` of `.env`) and the one-shot `minio-init` (bucket `product-images`, public read, mirror of the folder above) are part of `compose.yaml`. The backend gets `DEMO_IMAGE_BASE_URL=http://localhost:${MINIO_PORT:-9000}/product-images` by default: the browser loads the pictures from MinIO directly.
- **Render (no S3):** in the Environment of the backend service set **`DEMO_IMAGE_BASE_URL=/product-images`**; the frontend serves the same files from `public/` on its own origin. Then restart the service (`render.yaml` lives in the separate snapshot repository `ZxZxZ143/optibuy-demo`: add `DEMO_IMAGE_BASE_URL: /product-images` to the backend's `envVars` there).

### Accounts for a hosted stand (Q-03)

A hosted stand (Render, free plan) has no shell and no write SQL, so `scripts/demo-setup.sh` (it grants the operator and publishes the supplier through `docker compose exec postgres psql`) cannot be used there; it stays for the local compose stand. On a hosted stand set **`DEMO_ACCOUNTS_PASSWORD`** (`optibuy.demo.accounts.password`, profile `demo` only). When it is set, `DemoAccounts` runs after `DemoDataLoader` and makes, if they are missing, three accounts with that one password (hashed by the application's `PasswordEncoder`; the password is never logged):

- `cafe@optibuy.local`, «Айгерим»: the organization CAFE «Кафе «Самал»» (OWNER) and one default branch (ул. Жибек Жолы, 50) in Алмалинский район, which most demo suppliers serve;
- `supplier@optibuy.local`, «Ержан»: the organization SUPPLIER «ТОО «Алма Продукт»» (OWNER), a profile `VERIFIED` and published (`is_demo`), 2 synthetic contacts, delivery terms in 4 districts and 6 published offers of existing products (`is_demo`, source `DEMO`, neutral texts);
- `operator@optibuy.local`, «Оператор OptiBuy»: staff role `OPERATOR`, no organization.

Empty or absent value: nothing is made. A second start changes nothing; a changed value writes the password hash again for all three accounts. On Render: Environment of the service, `DEMO_ACCOUNTS_PASSWORD`, then restart the service. Like the rest of the demo base, the rows are removed by `is_demo` before a real pilot; `DemoAccountsTests` shows the order.

To remove it: `DELETE` the rows with `is_demo` (offers, imports, suppliers, products) and the `demo-*` categories; `DemoDataLoaderTests` shows the order.

## Docker image

```bash
docker build -t optibuy-backend ./backend
```

Multi-stage build (JDK 25 build with the Maven wrapper, JRE 25 runtime, non-root user, ports 8080 and 8081). The JRE image has no `curl`; the container healthcheck uses bash `/dev/tcp` against `http://127.0.0.1:8081/actuator/health` (see `compose.yaml`).

## Database changes

Only through Flyway migrations in `src/main/resources/db/migration`. Flyway runs when the application starts, then `ddl-auto=validate` stops the app if entities and schema differ.

**Adding a migration**
1. Take the next number: `V003__what_changes.sql`. Three digits, then two underscores, then lower-case `a-z0-9_`. No gaps.
2. Write plain SQL. Each file runs in one transaction. There are no undo migrations: a mistake is fixed by a new migration.
3. Run `./mvnw clean verify`.

**Rules and what enforces them**

| Rule | Enforced by |
|---|---|
| Name format, numbering without gaps or duplicates, no undo and repeatable files | `MigrationFilesTests` |
| A merged migration is never edited, renamed or deleted | `.github/scripts/check-migration-immutability.sh` in CI, on pull requests |
| An applied file still has the same checksum; an applied file older than the newest still exists | Flyway validation on every start (`validate-on-migrate`) |
| No `baseline-on-migrate`, `out-of-order` or `clean` | `application.yml`, pinned by `FlywayStartupTests` |
| V001 and V002 keep the schema Liquibase created | `FlywayMigrationTests` against `src/test/resources/db/schema-baseline-v002.txt` |

Flyway does not notice a deleted *newest* migration: it treats that as a newer database, which lets an older build run after a rollback. The CI check covers this case.

**Two branches took the same number.** CI runs `MigrationFilesTests` on the merge result, so a branch that took a number already on `main` fails. A pull request is not re-checked when `main` moves after its last run: update the branch before merging, otherwise the push build of `main` is what fails. Rename the file in the unmerged branch to the next free number. Never edit `flyway_schema_history` to hide a problem.

**A fresh database** needs nothing: start the application, or `docker compose up --build -d`. Tested on `postgres:18-alpine`.

**A database created before the move to Flyway** (with `databasechangelog` tables) is refused on start with `Found non-empty schema(s) "public" but no schema history table`. It is not adopted automatically. If it holds only disposable local data, recreate it from the repository root: `docker compose down -v` deletes **all** data of the local stand, then `docker compose up --build -d`. Never run this against a shared or deployed database; those need a separate plan.
