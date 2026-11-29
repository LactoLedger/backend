# LactoLedger (backend)

LactoLedger is a ledger and payment-tracking platform for dairy collection centres and their farmers. This repository
holds the Spring Boot backend, organised as modules under `lk.lactoledger` (auth, farmer, collectioncenter, intake,
pricing, ledger, disbursement, notification, portal, inquiry, pdpa, common).

Final-year academic project, ESOFT Metro Campus / London Metropolitan University.

## Prerequisites

- JDK 21
- No global Maven needed (use the bundled `./mvnw`)

## Run locally

The backend needs a running MySQL (see [Local MySQL with Docker](#local-mysql-with-docker)) and these environment
variables: `CORS_ORIGIN`, `JWT_SECRET`, `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `BANK_ACCOUNT_ENCRYPTION_KEY`,
`PII_ENCRYPTION_KEY`, `PII_BLIND_INDEX_KEY`, `PROOF_STORAGE_DIR`, `PROOF_ENCRYPTION_KEY`, `TEXTIT_API_KEY`.
`PROOF_STORAGE_DIR` is a directory the backend can write: Proof of Payment files are stored there, encrypted.
`PROOF_ENCRYPTION_KEY` must be the base64 of exactly 32 random bytes (a key of its own, not the bank account key) or
startup fails; `PROOF_MAX_BYTES` is optional (default 5242880, a placeholder, TBD-29). Operations runbook for the proof
store: [docs/runbooks/proof-storage.md](docs/runbooks/proof-storage.md). `JWT_SECRET` must be at least 32
bytes or startup
fails; `BANK_ACCOUNT_ENCRYPTION_KEY` must be the base64 of exactly 32 random bytes (`openssl rand -base64 32`) or
startup fails; `PII_ENCRYPTION_KEY` and `PII_BLIND_INDEX_KEY` (Farmer mobile numbers, contact details, bank name and holder name, ADR-0015) must each be the base64
of
exactly 32 random bytes and must differ from each other, or startup fails (back both up together, apart from the
database backup); `JWT_EXPIRY_MINUTES` and `BCRYPT_STRENGTH` are optional; so are `PDPA_OVERDUE_CHECK_CRON` (default `0 0 6 * * *`,
Asia/Colombo time) and `PDPA_DUE_SOON_DAYS` (default 3), which set the daily check for overdue Data Subject requests
(ADR-0015 D7); `HSTS_MAX_AGE_SECONDS` is optional too (default 2592000, 30 days; ADR-0015 D23, see
`docs/runbooks/transport-security.md`). The values below are placeholders, not real
secrets.

```sh
CORS_ORIGIN=http://localhost:5173 JWT_SECRET=fake-local-jwt-secret-at-least-32-bytes-long \
DB_URL=jdbc:mysql://localhost:3306/lactoledger DB_USERNAME=dummy DB_PASSWORD=dummy \
BANK_ACCOUNT_ENCRYPTION_KEY=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY= \
PII_ENCRYPTION_KEY=MDEyMzQ1Njc4OUFCQ0RFRkdISUpLTE1OT1BRUlNUVVY= PII_BLIND_INDEX_KEY=VlVUU1JRUE9OTUxLSklIR0ZFRENCQTk4NzY1NDMyMTA= \
PROOF_STORAGE_DIR=./proof-storage PROOF_ENCRYPTION_KEY=ZmVkY2JhOTg3NjU0MzIxMGZlZGNiYTk4NzY1NDMyMTA= \
TEXTIT_API_KEY=dummy ./mvnw spring-boot:run
```

On Windows, set the variables first (see below), then run `mvnw spring-boot:run`. See `.env.example` for all keys.

Health check: `GET http://localhost:8080/api/v1/health`

## Local MySQL with Docker

### 1. Prerequisites

- Docker Desktop
- Docker Compose v2: check with `docker compose version`

### 2. Create your `.env`

```bat
copy .env.example .env
```

macOS/Linux: `cp .env.example .env`

Edit `.env` and set your own passwords. `.env` is gitignored and never committed.

### 3. Start MySQL

```sh
docker compose up -d
docker compose ps
```

Wait until the `mysql` service shows `healthy`.

### 4. Datasource variables

The backend needs `DB_URL` (`jdbc:mysql://localhost:3306/lactoledger`), `DB_USERNAME` and `DB_PASSWORD`. Spring Boot
does **not** read `.env` automatically: set them in your shell or in the IntelliJ run configuration.

Windows CMD:

```bat
set DB_URL=jdbc:mysql://localhost:3306/lactoledger
set DB_USERNAME=your_db_user
set DB_PASSWORD=your_db_password
set CORS_ORIGIN=http://localhost:5173
set JWT_SECRET=fake-local-jwt-secret-at-least-32-bytes-long
set BANK_ACCOUNT_ENCRYPTION_KEY=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=
set PII_ENCRYPTION_KEY=MDEyMzQ1Njc4OUFCQ0RFRkdISUpLTE1OT1BRUlNUVVY=
set PII_BLIND_INDEX_KEY=VlVUU1JRUE9OTUxLSklIR0ZFRENCQTk4NzY1NDMyMTA=
set PROOF_STORAGE_DIR=proof-storage
set PROOF_ENCRYPTION_KEY=ZmVkY2JhOTg3NjU0MzIxMGZlZGNiYTk4NzY1NDMyMTA=
```

PowerShell:

```powershell
$env:DB_URL="jdbc:mysql://localhost:3306/lactoledger"
$env:DB_USERNAME="your_db_user"
$env:DB_PASSWORD="your_db_password"
$env:CORS_ORIGIN="http://localhost:5173"
$env:JWT_SECRET="dummy"
$env:BANK_ACCOUNT_ENCRYPTION_KEY="MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="
$env:PII_ENCRYPTION_KEY="MDEyMzQ1Njc4OUFCQ0RFRkdISUpLTE1OT1BRUlNUVVY="
$env:PII_BLIND_INDEX_KEY="VlVUU1JRUE9OTUxLSklIR0ZFRENCQTk4NzY1NDMyMTA="
$env:PROOF_STORAGE_DIR="proof-storage"
$env:PROOF_ENCRYPTION_KEY="ZmVkY2JhOTg3NjU0MzIxMGZlZGNiYTk4NzY1NDMyMTA="
```

macOS/Linux: `export DB_URL=...` with the same values.

### 5. Run the backend

```sh
mvnw spring-boot:run
curl http://localhost:8080/api/v1/health
```

macOS/Linux: `./mvnw spring-boot:run`

### 6. Daily commands

```sh
docker compose up -d       # start
docker compose stop        # stop, keep data
docker compose logs -f mysql
docker compose down        # remove container, keep data volume
```

### 7. Changing passwords in `.env`

> **WARNING, destructive:** `docker compose down -v` deletes the MySQL data volume and **all data in it**.

MySQL reads `MYSQL_ROOT_PASSWORD`, `MYSQL_USER` and `MYSQL_PASSWORD` only on the first boot of an empty volume. If you
change them in `.env` afterwards, the old passwords stay in force until you recreate the volume with
`docker compose down -v` followed by `docker compose up -d`.

### 8. Troubleshooting

| Problem                                           | Cause and fix                                                                                                                                           |
|---------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------|
| Port 3306 already in use                          | Another MySQL is running locally. Stop it, or change the published port in `docker-compose.yml` and in `DB_URL`.                                        |
| `Access denied for user` after changing passwords | MySQL kept the old passwords from first boot. Make `DB_USERNAME`/`DB_PASSWORD` match, or recreate the volume (`docker compose down -v`, destroys data). |
| `variable is not set` warning from compose        | `.env` is missing or lacks a key. Re-copy from `.env.example` and fill every key.                                                                       |

## Database migrations and schema tests

Flyway runs automatically at application start and applies the SQL files in `src/main/resources/db/migration`. `V1`–`V7`
create the nine original Appendix B tables; `V8` adds `collection_center_staff.username` and `V9` creates
`aggregator_management_official` (ten tables in total, see [ADR-0002](docs/adr/0002-auth-decisions.md)). Applied
migrations are never edited; fix a mistake with a new migration. Each file ends with a commented manual rollback note
that Flyway never executes.

The database tests use Testcontainers (MySQL 8.4). They need Docker Desktop running and need no environment variables.
Run them with `.\mvnw.cmd clean verify` (Windows) or `./mvnw clean verify`.

See [`docs/adr/0001-migration-tool.md`](docs/adr/0001-migration-tool.md) for the decision record.

## Login routes

All three are public `POST` routes under `/api/v1/auth` (see [ADR-0004](docs/adr/0004-login-endpoints.md)). Every other
route needs `Authorization: Bearer <token>`. Environment: `JWT_SECRET` (at least 32 bytes, startup fails otherwise),
`JWT_EXPIRY_MINUTES` (default 60, a placeholder pending TBD-06) and `BCRYPT_STRENGTH` (default 12).

| Route                                | Body                                           | Who                                             |
|--------------------------------------|------------------------------------------------|-------------------------------------------------|
| `POST /api/v1/auth/staff/login`      | `{ "username": "...", "password": "..." }`     | Collection Center Staff / Admin                 |
| `POST /api/v1/auth/portal/login`     | `{ "mobileNumber": "...", "password": "..." }` | Farmer with a smartphone and portal credentials |
| `POST /api/v1/auth/aggregator/login` | `{ "username": "...", "password": "..." }`     | Aggregator Management                           |

Success (HTTP 200, the standard envelope; the values are placeholders):

```json
{
  "success": true,
  "data": {
    "token": "<jwt>",
    "tokenType": "Bearer",
    "expiresAt": "2026-10-06T10:00:00Z",
    "role": "COLLECTION_CENTER_STAFF"
  },
  "error": null,
  "meta": null
}
```

Failure (HTTP 401), the same message for every cause (unknown identity, wrong password, Farmer without a smartphone or
without portal credentials):

```json
{
  "success": false,
  "data": null,
  "error": "Invalid username or password",
  "meta": null
}
```

The portal route answers `"Invalid mobile number or password"`. Invalid input gives HTTP 400 `"Invalid request"`. A
missing, expired or tampered token on any other route gives HTTP 401 `"Invalid or expired authentication token"`; a
valid token with the wrong role gives HTTP 403 `"Insufficient privileges for this action"`. New endpoints are denied to
everyone except logged-in callers, and the build fails unless each carries an authorization annotation.

## Aggregator Management routes

Read-only `GET` routes for the Aggregator dashboard, callable by Aggregator Management only (any other role: 403). They return
figures grouped by Collection Center and never any Farmer, Intake, Ledger or Disbursement record (see
[ADR-0016](docs/adr/0016-aggregator-aggregate-reports.md); the contract is an assumption, TBD-38). Query parameters, all
optional: `from` and `to` (ISO dates, UTC days, inclusive; default the current UTC month; at most 366 days), `page` and `limit`.
Any other parameter is a 400.

| Route                            | `data`                                                                              |
|----------------------------------|-------------------------------------------------------------------------------------|
| `GET /api/v1/aggregate/volume`   | `period`, `totalVolumeLiters`, `centers[]` (`collectionCenterId`, `name`, `region`, `totalVolumeLiters`) |
| `GET /api/v1/aggregate/quality`  | `period`, `averageFatPercent`, `averageSnfPercent`, `centers[]` with the same two averages                |
| `GET /api/v1/aggregate/payouts`  | `period`, `earnedAmount`, `paidAmount`, `reversedAmount`, `centers[]` with the same three amounts         |

## Authorization model

Every token carries a role, and every role maps to a data scope (see [ADR-0005](docs/adr/0005-data-layer-rbac.md)):

| Role                            | Scope            | Sees                                                                                             |
|---------------------------------|------------------|--------------------------------------------------------------------------------------------------|
| Collection Center Staff / Admin | `CenterScope`    | only rows of their own Collection Center (Staff and Admin are identical until TBD-07 is decided) |
| Farmer                          | `FarmerScope`    | only their own rows                                                                              |
| Aggregator Management           | `AggregateScope` | aggregate, cross-center figures only; never individual records; never a write route              |

- The scope is applied in the repository SQL, not only in controllers: a repository method that takes no scope, or a
  service method with no role annotation, fails the build.
- A record that exists but belongs to another center or Farmer gets the same `404 "Resource not found"` as a record that
  does not exist, so the API does not reveal what exists elsewhere. A wrong role gets `403`.
- Aggregator Management is read-only: no `POST`, `PUT`, `PATCH` or `DELETE` route may be reserved for it.

## First Collection Center and Admin

No public route creates the first Admin (TBD-18
assumption, [ADR-0006](docs/adr/0006-farmer-collection-center-management.md) D2 and addendum 3). At startup,
`FirstAdminBootstrap` creates one Collection Center and its first Admin from four variables, and does nothing when all
four are empty:

| Variable                        | Meaning                                                      |
|---------------------------------|--------------------------------------------------------------|
| `BOOTSTRAP_CENTER_NAME`         | Collection Center name (at most 150 characters)              |
| `BOOTSTRAP_CENTER_REGION`       | Region (at most 100 characters)                              |
| `BOOTSTRAP_ADMIN_USERNAME`      | Admin login name (1 to 50 characters, no whitespace)         |
| `BOOTSTRAP_ADMIN_PASSWORD_HASH` | BCrypt hash of the Admin password, never the password itself |

Partly set or invalid values stop startup with a message that names the variables (never their values).

**Produce the hash without storing the password.** The helper asks for the password on a hidden prompt and prints only
the hash. First write the classpath once:

```sh
./mvnw -q dependency:build-classpath -Dmdep.outputFile=target/cp.txt
```

Then run it (bash / Git Bash, Linux, macOS):

```sh
java -cp "$(cat target/cp.txt)" scripts/HashBootstrapPassword.java
```

PowerShell:

```powershell
java -cp (Get-Content target\cp.txt) scripts\HashBootstrapPassword.java
```

The output starts with `$2a$12$`. Never put a real password in a file, a command line or the shell history.

**Quote the hash.** It contains `$` characters. In bash and zsh use single quotes
(`export BOOTSTRAP_ADMIN_PASSWORD_HASH='$2a$12$...'`, otherwise `$2a` is expanded to nothing); in PowerShell use single
quotes too; in `cmd` plain `set BOOTSTRAP_ADMIN_PASSWORD_HASH=$2a$12$...` is fine. `docker-compose.yml` only starts
MySQL and does not pass these variables to the backend, so Compose interpolation does not apply; if you ever add them to
a Compose file or a `.env` that Compose reads, write each `$` as `$$`.

**Re-runs.** The runner is idempotent: an existing center with the same name and region is reused, and an existing admin
username changes nothing (a warning is logged). The variables can stay set, or be removed after the first start. A
second Collection Center needs a second run with different variables. There is no password change or reset for
Staff/Admin yet (TBD-23).

## Component 2 endpoints

Request and response details are in [SRS §4.3.4](docs/SRS.md). Every route needs `Authorization: Bearer <token>`.

| Method  | Path                                         | Who may call it                                                                           |
|---------|----------------------------------------------|-------------------------------------------------------------------------------------------|
| `POST`  | `/api/v1/farmers`                            | Collection Center Staff or Admin                                                          |
| `POST`  | `/api/v1/farmers/{farmerId}/consent`         | Collection Center Staff or Admin                                                          |
| `PUT`   | `/api/v1/farmers/{farmerId}/bank-details`    | Collection Center Staff or Admin                                                          |
| `PATCH` | `/api/v1/farmers/{farmerId}/phone-type`      | Collection Center Staff or Admin                                                          |
| `POST`  | `/api/v1/collection-centers`                 | Collection Center Admin only                                                              |
| `POST`  | `/api/v1/collection-centers/{id}/staff`      | Collection Center Admin only, own center                                                  |
| `GET`   | `/api/v1/farmers`                            | Collection Center Staff or Admin (own center; `page`, `limit`, `search`, `sort`, `order`) |
| `GET`   | `/api/v1/farmers/{farmerId}`                 | Collection Center Staff or Admin                                                          |
| `PATCH` | `/api/v1/farmers/{farmerId}/contact-details` | Collection Center Staff or Admin                                                          |
| `GET`   | `/api/v1/collection-centers`                 | Collection Center Staff or Admin (own center only)                                        |
| `GET`   | `/api/v1/collection-centers/{id}`            | Collection Center Staff or Admin (own center only)                                        |
| `GET`   | `/api/v1/collection-centers/{id}/staff`      | Collection Center Staff or Admin (own center only; `page`, `limit`)                       |

## Intake endpoint

`POST /api/v1/intakes` records one Milk Intake (SRS
§4.3.4, [ADR-0007](docs/adr/0007-milk-intake-and-pricing-engine.md)). Collection Center Staff or Admin only;
`collectionCenterId` must be the caller's own center. It prices the Intake (NF, SNF, payout), checks the Farmer's
consent, raises the Ledger balance and emits one `MilkIntakeRecordedEvent`, all in one transaction.

**Required header:** `Idempotency-Key: <UUID>` (REQ-NF-RELY-5.2, [ADR-0019](docs/adr/0019-intake-idempotency.md)). The client creates one UUID per Intake and sends it unchanged on every attempt. Without it the request is `400`.

Request (decimals are JSON numbers; `nf`, `snf`, `payoutAmount` and timestamps sent by a client are ignored):

```json
{
  "farmerId": "…",
  "collectionCenterId": "…",
  "volumeLiters": 10,
  "lr": 30,
  "fatPercent": 4.0
}
```

Response `201` for a new Intake, or `200` with the same body for a replay (decimals are numbers at column scale: volume, lr, fat, snf and payout 2 dp, nf 4 dp; no balance, no
mobile number):

```json
{
  "success": true,
  "error": null,
  "meta": null,
  "data": {
    "intakeId": "…",
    "farmerId": "…",
    "collectionCenterId": "…",
    "volumeLiters": 10.00,
    "lr": 30.00,
    "fatPercent": 4.00,
    "snf": 9.10,
    "nf": 9.1000,
    "payoutAmount": 1020.60,
    "intakeTimestamp": "2026-10-18T04:30:15Z"
  }
}
```

| Status | When                                                                                                 | `error`                                       |
|--------|------------------------------------------------------------------------------------------------------|-----------------------------------------------|
| 201    | Intake recorded                                                                                      | —                                             |
| 200    | Replay: same key and same values; the original record, nothing new created                           | —                                             |
| 400    | A measurement is missing, negative, zero volume, over-scale, fat above 100, or the JSON is malformed | `Invalid or missing intake measurement`       |
| 400    | `farmerId` is blank, or the `Idempotency-Key` is not a UUID                                          | `Invalid request`                             |
| 400    | The `Idempotency-Key` header is missing                                                              | `Idempotency-Key header is required`          |
| 401    | Missing or invalid token                                                                             | `Invalid or expired authentication token`     |
| 403    | Caller is not Staff/Admin, or the body's center is not the caller's                                  | `Insufficient privileges for this action`     |
| 404    | Farmer missing, in another center, or without consent                                                | `Farmer not found or registration incomplete` |
| 409    | The key was already used by this center with different values                                        | `Idempotency-Key was already used with a different request` |

**Idempotency (REQ-NF-RELY-5.2, ADR-0019).** A replay (same key, same values, same Collection Center) returns `200` with
the original record and creates no Intake, Ledger entry, event or SMS Receipt; decimals are compared by value, so `10`
and `10.00` are the same. Keys are scoped to the caller's own center, and a failed request does not consume its key.
Keys are stored in `intake_idempotency_key` (V22) and **never purged** (TBD-24 is open). `X-Recorded-At` is still
**ignored** (TBD-25 is open), so a queued Intake carries the server time of the sync. The end-to-end run with the PWA
queue is not proved, so REQ-NF-RELY-5.2 is In Progress.

## Pricing configuration

The Rule 3 base rate and the Fat% and SNF% tiers come from `PRICING_*` environment variables
(`PRICING_BASE_RATE_PER_LITER`, and `PRICING_FAT_TIER_<n>_MIN` / `_MULTIPLIER` and `PRICING_SNF_TIER_<n>_MIN` /
`_MULTIPLIER` for n = 0 to 3). See `.env.example`. There are no defaults: a missing, blank or invalid value stops
startup, and a tier table without a baseline tier (minimum 0, tier 0) or with duplicate minimums is refused. The values
in `.env.example` are illustrative placeholders, not DAPH data (TBD-02, TBD-04); replace them before production. Four
tiers per axis are wired in `application.yml`; a fifth needs two more variables and one more entry.

## Quality gates

The gates cover the whole project and the classes listed in `pom.xml`. JaCoCo runs with every `test`; the XML report is
`target/site/jacoco/jacoco.xml`. The mutation gate (PIT, threshold 81) is scoped to the explicit class list in `pom.xml`
(the repositories and the controllers are covered by integration and web tests instead) and is not part of the default
build. Run the three local commands:

```bash
./mvnw test
java scripts/CrapCheck.java target/site/jacoco/jacoco.xml
./mvnw -Pmutation test-compile org.pitest:pitest-maven:mutationCoverage
java scripts/MsiCheck.java target/pit-reports/mutations.xml
```

`CrapCheck` lists every method above CRAP 5 and exits 1 when one is in the given packages (default scope
`lk/lactoledger`; an optional second argument takes `package/prefix,...`). `MsiCheck` requires MSI above 80% for every
gated class and package. The PIT report is in `target/pit-reports/`.

CI (`.github/workflows/backend-ci.yml`, workflow `backend-ci`) has five jobs. Four are blocking: `tests-and-crap`
(`./mvnw clean verify`, then CRAP), `mutation`, `lint` and `dependency-scan`. The fifth, `publish-image`, builds and pushes
the Docker image to GHCR, only on `main` after the four pass. See [ADR-0018](docs/adr/0018-ci-quality-gates.md) and
[ADR-0020](docs/adr/0020-ci-pipeline-dependency-scan-and-image.md). Two more local commands:

```bash
./mvnw checkstyle:check
./mvnw -Pdependency-scan dependency-check:check
```

The scan fails at CVSS 7.0 or higher. It reads the optional `NVD_API_KEY` from the environment; in GitHub add it as both an
Actions secret and a Dependabot secret. To accept a finding, add a suppression with a reason and an expiry date to
`config/dependency-check/suppressions.xml`; the owner approves it (ADR-0020).

If `test` ends with the fork error below, the JaCoCo report goal did not run: create it with `./mvnw jacoco:report`
first. If Maven fails with "Error occurred in starting fork" on Windows only because a `cmd.exe` AutoRun script (such as
an `fnm` init) returns a non-zero code, set `FNM_AUTORUN_GUARD=1` for that shell.

## SMS Receipts and notifications

No endpoint is added. The service needs one environment variable: `TEXTIT_API_KEY` (name only; see `.env.example`).
If it is missing, startup stops.

- A receipt is sent after the Intake commits, on a separate thread (`notificationExecutor`), with one attempt and no
  retry (TBD-09). One `sms_receipt` row is stored per Intake, also when the send fails.
- A gateway failure never affects the Intake or the Ledger. A failed send shows up only as a WARN log line with the
  opaque intake id.
- Inquiry replies use the same path (event `InquiryReplySubmittedEvent`, published by
  `PUT /api/v1/inquiries/{id}/reply`).
- Tests use a fake gateway and never call textit.biz.
- Cost estimate (REQ-FUNC-PDPA.7): `SMS_COST_PER_MESSAGE_LKR` is optional (default `0.90`, "approximately" LKR per SMS, a
  placeholder to confirm; must be above zero). It feeds `SmsCostEstimator` only; nothing is automated and dispatch is
  unchanged. See [docs/runbooks/sms-budget.md](docs/runbooks/sms-budget.md).
- A real send costs about LKR 0.90 (an estimate to confirm for textit.biz, TBD-37).
- Design and open points: [ADR-0009](docs/adr/0009-sms-receipt-and-inquiry-reply-dispatch.md).

## Farmer Portal and Inquiries

Farmer Portal routes (role Farmer; the Farmer is always the one in the token, a foreign `farmerId` or any
`collectionCenterId` parameter is 403, see [ADR-0014](docs/adr/0014-farmer-portal-and-inquiry.md)):

| Method | Path                               | Who                                               |
|--------|------------------------------------|---------------------------------------------------|
| `GET`  | `/api/v1/portal/receipts`          | Farmer                                            |
| `GET`  | `/api/v1/portal/profile`           | Farmer                                            |
| `GET`  | `/api/v1/portal/dashboard?months=` | Farmer (own data only, 1 to 24 months)            |
| `GET`  | `/api/v1/portal/inquiries`         | Farmer (own Inquiries with replies)               |
| `POST` | `/api/v1/inquiries`                | Farmer (body: `inquiryText` only)                 |
| `GET`  | `/api/v1/inquiries`, `/{id}`       | Collection Center Staff or Admin, own center only |
| `PUT`  | `/api/v1/inquiries/{id}/reply`     | Collection Center Admin (one reply per Inquiry)   |

No endpoint issues Farmer Portal credentials yet (TBD-20), so the portal cannot be used in the pilot until that is
decided.

## Docs

See [`docs/`](docs/). User acceptance test script: [`docs/uat-script.md`](docs/uat-script.md).
