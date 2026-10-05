# ADR-0001: Database migration tool (TBD-13)

- **Status:** **Accepted — Flyway (SQL-first). Persistence layer (JPA vs JdbcClient/JdbcTemplate) remains open under TBD-13.**
- **Date:** 2026-10-05
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)

## Context

- SRS §4.3.3 requires all schema changes to go through **versioned migration files, never applied ad hoc** against the
  production database. It also requires parameterized queries and prohibits SQL string interpolation.
- SRS Appendix G, TBD-13, is open: no ORM/data-access library or migration tool is named.
- REQ-NF-SCAL-6.2 and Appendix B define nine 3NF InnoDB tables: Farmer, Collection_Center, Collection_Center_Staff,
  Milk_Intake_Record, Ledger_Entry, Disbursement, SMS_Receipt, Farmer_Portal_Session, Inquiry. The DDL uses ENUMs,
  CHECKs, composite indexes, a self-referencing FK (`Disbursement.reversal_of_disbursement_id`) and
  `ON UPDATE CURRENT_TIMESTAMP`. Money columns are `DECIMAL`.
- Constraints: one part-time solo developer, WIP limit 1; deployment on DigitalOcean Managed MySQL within a ~$21/month
  budget (SRS Deployment Target row).
- Repo state today: `spring-boot-starter-jdbc` and `mysql-connector-j` are present. There is **no** Flyway, Liquibase or
  JPA dependency. `docker-compose.yml` runs `mysql:8.4` (InnoDB, utf8mb4). The parent is Spring Boot 4.1.1.

## Options considered

| Criterion                                 | Flyway (SQL-first)                                                                                                                                                             | Liquibase (XML/YAML/JSON/SQL)                                                                                                                    | Hibernate / Spring Data JPA `ddl-auto`                                                   |
|-------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------|
| (a) Solo-developer simplicity             | Highest: numbered `.sql` files, little config.                                                                                                                                 | Moderate: changelog format, changeset ids, master changelog to maintain.                                                                         | Zero authoring effort, but see eligibility.                                              |
| (b) Spring Boot 4.1.1 auto-config         | Yes. Boot 4.1.1 docs name `spring-boot-starter-flyway`. MySQL also needs `org.flywaydb:flyway-mysql` per the same page. Versions are Boot-BOM-managed (verified in Stage 2). | Yes. Boot 4.1.1 docs name `spring-boot-starter-liquibase`. Versions: to be verified in Stage 2.                                                  | Needs a JPA starter; artifact name and 4.1.1 behaviour: to be verified in Stage 2.       |
| (c) Authoring and verbatim Appendix B DDL | Best. Appendix B DDL is pasted as plain MySQL SQL: ENUM, CHECK, composite index, self-FK, `ON UPDATE CURRENT_TIMESTAMP`. Reviewed in `git diff` as the SQL that runs.          | Good only if SQL-formatted changelogs are used. XML/YAML abstract types and can hide or alter MySQL specifics, so the diff is no longer the DDL. | Poor: DDL is derived from entity annotations, so Appendix B cannot be reviewed verbatim. |
| (d) Rollback                              | Forward-only versioned migrations. Undo migrations are a Teams-edition feature per Flyway docs (verified in Stage 2); not relied on.                                          | Supports rollback per changeset; for SQL-formatted changesets rollback SQL is written by hand. Edition limits: to be verified in Stage 2.        | None; not a versioned history.                                                           |
| (e) Testcontainers MySQL 8.4              | Runs the same migrations against a real container on app/test startup. Straightforward.                                                                                        | Same.                                                                                                                                            | Possible, but only tests what Hibernate generates, not the reviewed DDL.                 |
| (f) Viva defensibility                    | Strong: "reviewed SQL, versioned, applied in order".                                                                                                                           | Strong, but more tooling to justify for nine tables.                                                                                             | Weak: contradicts the "versioned migrations only" rule.                                  |
| (g) Cost / complexity                     | No licence cost assumed at this scope (paid-edition terms: to be verified in Stage 2). Smallest surface.                                                                       | No licence cost assumed at this scope (to be verified in Stage 2); larger surface.                                                               | No cost, but non-compliant.                                                              |

**Eligibility of `ddl-auto`:** not eligible as the schema mechanism. It generates DDL at runtime from entities and keeps
no reviewed, ordered history, which breaks SRS §4.3.3 ("versioned migration files, never applied ad hoc"). It also
pre-empts the ORM decision. Excluded.

**Flyway vs Liquibase:** both satisfy the rule. Flyway wins on (a), (c) and (g), because Appendix B is already SQL and
must be reviewed verbatim. Liquibase's main advantage, DB-agnostic changelogs and richer rollback tooling, is not
needed: the engine is fixed at MySQL (SRS §2.4).

## Recommendation (not a decision)

**Flyway, SQL-first, minimal configuration.** This is a recommendation, not a decision. The decision is the project
owner's. No concrete blocker was found. The only unverified items (exact starter/module versions, edition feature
limits) are deferred to Stage 2.

## Rollback approach under the recommendation

- Migrations are forward-only and immutable once committed. A mistake is fixed by a new forward-fix migration, never by
  editing an applied one.
- Each migration carries a documented manual rollback note (a comment block with the reverse SQL), reviewed with the
  migration but not auto-executed.
- **Empty pilot database:** rollback means dropping and recreating the schema and re-running migrations. No data is at
  risk.
- **Production:** a forward-fix migration, preceded by a Managed MySQL backup. Never an ad hoc statement.
- **Backfill risk:** none expected for the initial schema, since the database is empty.

## Persistence-layer note (open follow-up)

The migration tool is separate from the data-access choice (Spring Data JPA vs `JdbcClient`/`JdbcTemplate`). **This ADR
does not decide that.** It is the other half of TBD-13 and SRS §4.3.3 and must be decided before the first repository
class is written. Either way, SRS requires parameterized queries and no SQL string interpolation.

## Decisions recorded with this ADR

Given by the project owner in chat on 2026-10-05:

1. **Indexes:** follow the Appendix B "Indexes" lists exactly (composite indexes only). Do **not** add standalone
   indexes on `Milk_Intake_Record.intake_timestamp` or `Ledger_Entry.created_at`. The B.4/B.5 column tables say "INDEX
   (B-Tree)" for those columns, which conflicts with the Indexes lists; the Indexes lists take precedence.
2. **TBD-17:** keep `Inquiry.status` as `VARCHAR(50)` exactly as B.9 specifies. No ENUM is guessed. TBD-17 stays open.

## Schema-implementation notes for later stages

- `Disbursement` must be created before `Ledger_Entry`, because `Ledger_Entry.source_disbursement_id` references it.
- InnoDB auto-creates indexes for foreign keys that lack one (e.g. `Disbursement.initiating_staff_id`, the
  `Ledger_Entry` source FKs). These are implicit and must be whitelisted by the schema-matching test, not treated as
  undocumented.
- No SQL CHECK constraints beyond those listed in Appendix B. The "exactly one of `source_intake_id` /
  `source_disbursement_id` non-null" rule stays at the application layer (B.5, REQ-FUNC-LEDGER.5).
- Open TBDs touched by the schema, to be flagged as SQL comments in Stage 3 and not resolved: TBD-01 (`lr_clr`), TBD-06
  (`expires_at`), TBD-07 (`role`), TBD-08 (single center affiliation), TBD-16 (`bank_account_number`), TBD-17
  (`Inquiry.status`).

## Consequences

If accepted:

- Easier: Appendix B DDL is reviewed verbatim in SQL; the schema is reproducible and ordered; Testcontainers can test
  the real migrations.
- Easier: minimal config and a small learning surface for one developer.
- Harder: no automatic rollback to rely on; every mistake is a forward-fix, so each migration needs a careful review and
  a written rollback note.
- Harder: the SQL is MySQL-specific; a future engine change would need rewrites (acceptable, since MySQL is fixed by SRS
  §2.4).
- Still open: the persistence layer (JPA vs JDBC).

## Next steps (planned in Stage 1; Stages 2–4 are now done)

_Status: Stage 2 (tooling), Stage 3 (migrations V1–V7) and Stage 4 (constraint-behaviour tests, rollback-note check) are complete._

Stage 2 will: add the confirmed tool dependency and configuration; add Testcontainers for MySQL 8.4; add a
schema-inspection test base. Exact artifact and BOM versions will be verified then.

## Confirmation

Owner decision: [x] Accepted as recommended  [ ] Amended to: ______  Date: 2026-10-05

## Stage 2 verification (2026-10-05)

Verified against official sources before adding any dependency:

- **Flyway artifacts:** `org.springframework.boot:spring-boot-starter-flyway` plus `org.flywaydb:flyway-mysql` (MySQL needs the database-specific module). Source: https://docs.spring.io/spring-boot/how-to/data-initialization.html
- **Version management:** the Spring Boot 4.1.1 BOM manages `flyway-core`/`flyway-mysql` (`flyway.version` = 12.4.0) and `spring-boot-starter-flyway` (4.1.1). It imports `org.testcontainers:testcontainers-bom` (`testcontainers.version` = 2.0.5) and manages `spring-boot-testcontainers`. No explicit versions are in `pom.xml`. Source: https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-dependencies/4.1.1/spring-boot-dependencies-4.1.1.pom
- **Testcontainers artifacts (2.x naming):** `org.testcontainers:testcontainers-mysql` (class `org.testcontainers.mysql.MySQLContainer`) and `org.testcontainers:testcontainers-junit-jupiter`, both listed in https://repo.maven.apache.org/maven2/org/testcontainers/testcontainers-bom/2.0.5/testcontainers-bom-2.0.5.pom. The Boot reference page still shows the 1.x names `mysql` / `junit-jupiter`, so use the 2.x names. `@ServiceConnection` is supported for `MySQLContainer`: https://docs.spring.io/spring-boot/reference/testing/testcontainers.html
- **Flyway properties (Boot 4.1.1):** `spring.flyway.enabled` (default `true`), `spring.flyway.locations` (default `classpath:db/migration`), `spring.flyway.fail-on-missing-locations` (default `false`), `spring.flyway.validate-on-migrate` (default `true`), `spring.flyway.table` (default `flyway_schema_history`). Source: https://docs.spring.io/spring-boot/appendix/application-properties/index.html
- **Empty/missing location behaviour:** the docs say a missing location does not fail by default (https://documentation.red-gate.com/flyway/reference/configuration/flyway-namespace/flyway-fail-on-missing-locations-setting) but do not describe an empty one. **Observed in Stage 2 tests** (Flyway 12.4.0, MySQL 8.4): with an empty `db/migration` the app starts, Flyway logs `WARN ... No migrations found. Are your locations set up correctly?`, and it still creates `flyway_schema_history`. `SchemaInspector.tableNames()` therefore excludes that table.
- **Undo migrations:** the Flyway docs page marks undo migrations as "EDITION: TEAMS", i.e. not in the free Community edition. Not relied on; the forward-fix approach above stands. Source: https://documentation.red-gate.com/flyway/flyway-concepts/migrations/undo-migrations
- **Still not verified:** Liquibase versions/edition limits, the JPA starter name, and Flyway licence terms; none are needed now that Flyway is accepted.

## Stage 3 implementation decisions (2026-10-05)

Accepted by the project owner and applied in migrations V1–V7 (`src/main/resources/db/migration`):

- **Table names:** lowercase snake_case (`farmer`, `collection_center`, `collection_center_staff`, `milk_intake_record`, `ledger_entry`, `disbursement`, `sms_receipt`, `farmer_portal_session`, `inquiry`). Column names are exactly as in Appendix B.
- **Charset/collation:** every table ends with `ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci`, matching `docker-compose.yml`.
- **Constraint and index names:** foreign keys `fk_<table>_<column>`; CHECKs `chk_<table>_<column>`; composite indexes `idx_intake_center_timestamp` on `milk_intake_record(collection_center_id, intake_timestamp)` and `idx_ledger_farmer_created` on `ledger_entry(farmer_id, created_at)`. All Appendix-named indexes keep their exact names.
- **Uniqueness:** `farmer.mobile_number` and `sms_receipt.intake_id` are unique only through the named unique indexes `idx_farmer_mobile_number` and `idx_sms_receipt_intake`; there is no column-level `UNIQUE`, so no second index exists.
- **No referential actions:** no `ON DELETE` / `ON UPDATE` on any foreign key.
- **No extra constraints:** no CHECKs beyond Appendix B. The "exactly one of `source_intake_id` / `source_disbursement_id`" rule and the amount-sign rule stay in the application layer (B.5, REQ-FUNC-LEDGER.5).
- **Audit columns:** `created_at` / `updated_at` are nullable, copied exactly as Appendix B lists them. SRS observation: they could be tightened to `NOT NULL` by a V8 migration plus an SRS edit; not done now.
- **Implicit FK indexes (observed on MySQL 8.4):** InnoDB created `fk_disbursement_initiating_staff_id` on `disbursement`, and `fk_ledger_entry_source_intake_id` and `fk_ledger_entry_source_disbursement_id` on `ledger_entry`. They are named after their foreign-key constraints. `SchemaMatchesAppendixBTest` whitelists only non-unique, single-column indexes named like an FK constraint, and asserts these exact names per table.
- **Applied migrations are never edited.** Once committed, a migration is immutable; mistakes are fixed by V8+.
- **Open TBDs** (TBD-01, 06, 07, 08, 16, 17) are flagged in SQL comments and remain Open in SRS Appendix G.

## Stage 4 test evidence

Appendix F row `REQ-NF-SCAL-6.2` / `TC-SCAL-02` is covered by three test classes in `src/test/java/lk/lactoledger/db`:

- `SchemaMatchesAppendixBTest`: the migrated schema has exactly the nine Appendix B tables; every column, type, nullability, default, ENUM, CHECK, index and foreign key matches B.1–B.9; Flyway reports versions 1–7 successful.
- `ConstraintBehaviourTest`: on real MySQL 8.4 the schema rejects what Appendix B says it must (e.g. a second SMS Receipt per Milk Intake Record, SRS Invariant 3; negative `resulting_balance`, SRS Invariant 4; invalid ENUM values; orphan foreign keys; deleting parents that still have children) and accepts the boundary values. Characterization tests document what SQL deliberately does not enforce (B.5 exactly-one-source rule, SRS Invariant 8 immutability).
- `MigrationRollbackNotesTest`: every migration ends with a manual rollback note whose DROP statements match its CREATE statements in reverse order, and applying the notes V7 → V1 never drops a referenced table first.

These tests verify conformance to Appendix B and constraint behaviour. Third Normal Form itself is a design review of the Appendix B tables, not something a test proves, so the Appendix F status stays "In Progress".
