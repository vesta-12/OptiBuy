# OptiBuy backend

Spring Boot 4.1 / Java 25 modular monolith (Spring Modulith), PostgreSQL 18, Liquibase, server-side sessions.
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
| `MANAGEMENT_PORT` | `8081` | actuator port (only `health`); do not publish it to the internet |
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

   Liquibase creates the schema on start. API: <http://localhost:8080/api>, health: <http://localhost:8081/actuator/health>.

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

## Tests

```bash
./mvnw verify                          # everything (Docker must be running)
./mvnw test -Dtest=AuthFlowTests       # one class
./mvnw test -Dtest=ModularityTests     # module boundaries only (no Docker needed)
```

Integration tests use PostgreSQL 18 from Testcontainers (one container per run) with the production Liquibase migrations, and go through the real filter chain with a real session cookie and CSRF token. If Testcontainers cannot reach Docker, fix Docker instead of skipping the tests.

## Docker image

```bash
docker build -t optibuy-backend ./backend
```

Multi-stage build (JDK 25 build with the Maven wrapper, JRE 25 runtime, non-root user, ports 8080 and 8081). The JRE image has no `curl`; the container healthcheck uses bash `/dev/tcp` against `http://127.0.0.1:8081/actuator/health` (see `compose.yaml`).

## Database changes

Only through Liquibase: add `src/main/resources/db/changelog/changes/NNN-<what>.sql` and include it in `db.changelog-master.yaml`. Never edit a changeset that was already applied. `ddl-auto=validate` stops the app if entities and schema differ.
