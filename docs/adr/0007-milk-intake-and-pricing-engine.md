# ADR-0007: Milk Intake, Pricing Engine and Ledger increase (SRS §3.3, §3.4, Appendix B.4, B.5, C)

- **Status:** **Accepted — Pricing P1 to P7, Ledger L1 to L8 (plus A1 to A6) and Intake I1 to I8 below. TBD-01, TBD-02, TBD-04, TBD-07, TBD-09 and TBD-15 stay open in SRS Appendix G; each decision records the assumption made. Idempotency (I7) is now built and decided in ADR-0019 (see the addendum at the end).**
- **Date:** 2026-10-18
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)

> **Superseded (I7, ADR-0019):** this warning is historical. `POST /api/v1/intakes` is now idempotent: the
> `Idempotency-Key` header is required and a replay returns the original record. TBD-24 (key retention) and TBD-25
> (`X-Recorded-At`) are still open. The original warning follows, kept for the record: a retry after an unknown outcome
> (a timeout, a dropped response) used to create a second Milk Intake Record, a second Ledger increase and a second SMS
> Receipt.

## Context

- Component 3 (REQ-FUNC-PRICE.1 to .8) turns three measurements into NF, SNF and a payout, stores the Milk Intake
  Record, raises the Farmer's Ledger balance (Component 4, REQ-FUNC-LEDGER.2) and signals the SMS Receipt (Component 5).
- Tables `milk_intake_record` (V3) and `ledger_entry` (V5) already exist. No migration is needed or added.
- Invariants in play: 1 (BigDecimal money), 2 (pricing logic in one module; only an Intake raises the balance),
  3 (only the Ledger module writes the balance), 4 (balance >= 0), 6 and 8 (center isolation).
- The PWA calls the endpoint with JSON numbers and two proposed headers (I7).

## Decisions

### Pricing engine (built first, behavior unchanged by this ADR)

**P1. SRS worked example fixed to 9.10.** LR 30 and Fat 4.0 give SNF = 30 / 4 + 0.88 + 0.72 = 9.10. That value is the
reference in tests; the example must not be read as 9.0.

**P2. Baseline tier 0 and the `_0_` variables.** Each tier table has a baseline tier with minimum 0 (tier 0), so every
valid input falls in a tier (REQ-FUNC-PRICE.5). The variables are `PRICING_FAT_TIER_<n>_MIN` / `_MULTIPLIER` and
`PRICING_SNF_TIER_<n>_MIN` / `_MULTIPLIER` for n = 0 to 3, plus `PRICING_BASE_RATE_PER_LITER`.

**P3. Scales and rounding.** NF 4 dp, SNF 2 dp, payout 2 dp, all HALF_UP; the payout is rounded once, at the end; the
SNF tier lookup uses the rounded 2 dp SNF so a stored record reproduces its own payout. Inputs are rejected, never
truncated, if they have more decimals than their column.

**P4. SNF overflow guard.** An SNF too large for `snf_percent` (DECIMAL(5,2)) is rejected as an invalid measurement
rather than stored truncated.

**P5. `ClrSource` seam (TBD-01).** Whether the entered LR is already a CLR is unresolved. The CLR comes from the
`ClrSource` interface; today `LrTreatedAsClr` returns the LR unchanged, and startup logs that. Swapping it is the only
change TBD-01 will need.

**P6. Configuration.** Prefix `lactoledger.pricing` (bound from the `PRICING_*` variables in `application.yml`),
`PricingProperties` loader fails fast: a missing, blank or invalid value, a missing baseline tier or duplicate minimums
stop startup. There are no defaults. The values are illustrative placeholders (TBD-02, TBD-04).

**P7. Four tiers per axis.** Four tiers per axis are wired; a fifth needs two more variables and one more entry.

### Ledger increase slice

**L1.** Increase path only. Not built: the decrease path, Disbursement rejection (REQ-FUNC-LEDGER.3, .4), the
"Unauthorized ledger mutation event" error (REQ-FUNC-LEDGER.6) and any Ledger read side.
**L2.** `LedgerService` methods run only inside the caller's transaction (`@Transactional(propagation = MANDATORY)`).
**L3.** Lock first, apply second: `lockLedger` does `SELECT ... FOR UPDATE` on the Farmer row before the caller inserts
the Intake row (whose foreign key takes a shared lock on the same row and would otherwise deadlock concurrent Intakes of
one Farmer); `applyIntakeIncrease` then updates the balance and appends the entry.
**L4.** Exactly one INTAKE_INCREASE per Intake, checked under the Farmer lock; a second apply fails and changes nothing.
No unique index (see "Open and deferred").
**L5.** Amounts: not null, >= 0, scale <= 2, fits DECIMAL(15,2); the resulting balance must fit too. Fixed messages
that echo no value, thrown before any write.
**L6.** All arithmetic in one pure, Spring-free class, `LedgerArithmetic`.
**L7.** `LedgerRepository` takes a `CallerScope` in every method and accepts only `CenterScope`; the WHERE clauses carry
the scope.
**L8.** `@RequiresCollectionCenterRole` (TBD-07: Staff and Admin identical), injected `Clock`, `created_at` truncated to
seconds, ids by `UUID.randomUUID()`.

Added on the way:

- **A1.** `LockedLedger` is a **final class**, not a record: Java requires a public record to have a public canonical
  constructor. Its constructor is package-private, it prints no id or balance, and it is **single-use** (applying
  consumes it, because the balance it holds is stale afterwards).
- **A2.** The duplicate check is a **locking read** (`FOR UPDATE OF le`), so it sees the latest committed rows whatever
  snapshot the transaction already holds.
- **A3.** The entry insert is `INSERT ... SELECT` joining `farmer` and `milk_intake_record`, so an Intake that does not
  belong to the Farmer inserts zero rows and the service fails.
- **A4.** The balance update and the entry insert must each match exactly one row, else `IllegalStateException`.
- **A5.** `CredentialsAccessArchTest` gained allow-list entries for `LedgerRepository` and `IntakeRepository` (they touch
  no credential column).
- **A6.** Amounts with trailing zeros are accepted (`2.500` becomes `2.50`); the width check uses precision minus scale,
  so a huge exponent is rejected before anything is rescaled.

### Intake endpoint

**I1. Order, inside ONE `@Transactional` method `IntakeService.record`:** (1) the body's `collectionCenterId` must equal
the caller's `CenterScope` center, else `AccessDeniedException` (403), before any database read; (2) `farmerId` must be
non-blank, else `InvalidRequestException` (400 "Invalid request"); (3) `PricingEngine.price` validates everything, then
computes (400 "Invalid or missing intake measurement"); (4) `FarmerCCService.requireRegisteredFarmer` (404 "Farmer not
found or registration incomplete"); (5) `LedgerService.lockLedger`; (6) insert the Milk Intake Record; (7)
`applyIntakeIncrease` with the same payout that was stored; (8) publish exactly one `MilkIntakeRecordedEvent`; (9) return.
Steps 1 to 4 write nothing, touch no Ledger and publish nothing. A null or blank `collectionCenterId` can never equal a
real center id, so step 1 refuses it with 403; a separate blank check for it would be unreachable and is not written.

**I2. The consent gate lives in `IntakeService`**, the layer that writes; `IntakeController` stays thin. So
`IntakeConsentGateArchTest` now says: every `@Service` in `lk.lactoledger.intake` depends on `FarmerCCService`, and every
`@RestController` there depends on `FarmerCCService` or on an intake `@Service` that does. Fixtures prove the amended rule
still fails for a controller whose service skips the gate.

**I3. Event.** `MilkIntakeRecordedEvent` carries exactly what the SMS Receipt needs (REQ-FUNC-SMS.1): intakeId, farmerId,
mobileNumber, volumeLiters, lr, fatPercent, snf, accumulatedBalance, intakeTimestamp. `toString` prints only the class
name. It is published inside the transaction with `ApplicationEventPublisher`. The Epic 7 consumer will be a
`@TransactionalEventListener(AFTER_COMMIT)` and `@Async` listener (TBD-09 and TBD-15 decide sizing and retry); this
component calls nothing in `notification` and adds no `@EnableAsync`, executor or listener in main code.

**I4. Contract.** `POST /api/v1/intakes`, Staff or Admin, `201` with the Standard Response Envelope. The request binds
only `farmerId, collectionCenterId, volumeLiters, lr, fatPercent`; `nf`, `snf`, `payoutAmount` and any timestamp sent by
a client are ignored (INV-01). The response `data` has exactly `intakeId, farmerId, collectionCenterId, volumeLiters, lr,
fatPercent, snf, nf, payoutAmount, intakeTimestamp` (REQ-FUNC-PRICE.6: no balance, no mobile number). Decimals are JSON
numbers in both directions at column scale: volume, lr, fat, snf and payout 2 dp, nf 4 dp (for example `1020.60`,
`9.1000`). `intakeTimestamp` is the server clock, to the second, an ISO-8601 UTC `Instant` that ends in `Z` (for example `2026-10-18T04:30:15Z`). It is stored in the DATETIME column as the UTC wall clock and converted at the repository edge, as `PortalSessionRepository` does; Jackson 3 writes an `Instant` as that string by default, so no configuration was added. The event carries the same `Instant`.

**I5. Errors,** all in the four-field envelope with the ADR-0002 D1 texts: 400 "Invalid or missing intake measurement",
400 "Invalid request" (blank ids), 401 and 403 from the security layer, 403 for a center mismatch, 404 "Farmer not found
or registration incomplete". On this endpoint, malformed JSON or a non-numeric value (`HttpMessageNotReadableException`)
gets the measurement text through a controller-local handler, because REQ-FUNC-PRICE.7 names it; the global handler still
says "Invalid request" elsewhere.

**I6. Persistence.** `IntakeRepository` inserts with `INSERT ... SELECT ... FROM farmer f WHERE f.farmer_id = :farmerId
AND f.collection_center_id = :scopeId`, so isolation sits in the data layer; zero rows throws `ResourceNotFoundException`.
Columns exactly as Appendix B.4 (`lr` is stored in `lr_clr`). The id is `UUID.randomUUID()` and the timestamp is the
server clock, never the client's. The class mentions no ledger table or column.

**I7. (Superseded by ADR-0019) Idempotency was NOT implemented here.** `Idempotency-Key` and `X-Recorded-At` are ignored (no error, no effect). See the
warning at the top of this ADR and "Open and deferred".

**I8. Logging.** No Farmer id, mobile number, measurement, amount or balance in any log line. No new log lines.

## Consequences

- One transaction holds the Intake row, the entry, the balance and the event publication; they commit or roll back
  together. A listener bound to AFTER_COMMIT never fires for a rolled-back Intake (tested).
- Concurrent Intakes for one Farmer serialize on the Farmer row lock; tested with 12 parallel transactions (no deadlock,
  balance = sum of payouts, unbroken `resulting_balance` chain).
- A retry could duplicate an Intake (I7). Superseded: ADR-0019 makes the endpoint idempotent.
- The pricing values are placeholders until DAPH data arrives (TBD-02, TBD-04).

## Open and deferred

- **Idempotency: BUILT in ADR-0019** (V22, SRS 4.3.4 and Appendix B.12). The key is required, a replay returns `200` with
  the original record, the same key with a different body returns `409`, a missing key returns `400`. **Still open:**
  **TBD-24** key retention (nothing is purged) and **TBD-25** `X-Recorded-At` (still ignored). CORS already allows both
  headers.
- **Unique index** on `ledger_entry.source_intake_id` (a database backstop for L4); it needs a migration, an Appendix B.5
  edit and a change to `SchemaMatchesAppendixBTest`.
- **REQ-FUNC-LEDGER.3, .4, .6** (decrease path, overdraw rejection, unauthorized-mutation error) and the Ledger read side.
- **SMS consumer** (Epic 7): the AFTER_COMMIT async listener, `sms_receipt` rows, retry (TBD-09, TBD-15).
- **TBD-01:** LR versus CLR (P5). **TBD-02, TBD-04:** the base rate and tier values.

## Addendum (ADR-0009): SMS consumer

- The Epic 7 consumer described in I3 and in "Open and deferred" (the AFTER_COMMIT async listener and `sms_receipt` rows) is built and decided in [ADR-0009](0009-sms-receipt-and-inquiry-reply-dispatch.md). I1 to I8 above are unchanged.

## Addendum (ADR-0008): decrease path and one log line

- The decrease path, the creation-time pre-check and the balance-replay audit are decided in
  [ADR-0008](0008-ledger-decrease-and-audit.md). The Ledger increase decisions above (L1 to L8) are unchanged.
- **I8 is amended for ONE line** (ADR-0008 D8): the audit logs a fixed `WARN` when the replayed and stored balances
  differ. It holds no Farmer id, amount or balance. Every other line of I8, "No Farmer id, mobile number, measurement,
  amount or balance in any log line", still applies.
- The "Open and deferred" item "REQ-FUNC-LEDGER.3, .4, .6 (decrease path, overdraw rejection, unauthorized-mutation
  error)" is now built on the Ledger side; the Disbursement flow that calls it is Component 6.

## Addendum (ADR-0019): idempotency

- I7 is superseded by [ADR-0019](0019-intake-idempotency.md). `POST /api/v1/intakes` now requires an `Idempotency-Key`
  (UUID); a replay with the same key and values returns `200` with the original record and creates no Intake, Ledger
  entry, event or SMS Receipt; the same key with different values returns `409`. Keys are scoped to the caller's
  Collection Center and are stored in `intake_idempotency_key` (V22, SRS Appendix B.12).
- **I1 gains one step**: the key is claimed after the own-center check and measurement validation and before the consent
  gate and the Ledger lock (ADR-0019 D4). The order is now: own-center check, blank-id check, price, **claim the key**,
  consent gate, lock the Ledger, insert, **attach the key**, apply the increase, publish the event.
- **The transaction is no longer declared with `@Transactional`** on `IntakeService.record`; it is run through a
  `TransactionTemplate` so a duplicate key can end its transaction before the original is read in a new one
  (ADR-0019 D3, D5). I2 (consent gate in the service), I3 (event in the transaction), I4 to I6 and I8 are unchanged.
- I5 gains two texts: `400` "Idempotency-Key header is required" and `409` "Idempotency-Key was already used with a
  different request"; a malformed key is `400` "Invalid request".
- TBD-24 and TBD-25 stay open (ADR-0019 D7, D8).
