# ADR-0008: Ledger decrease path, pre-check and balance-replay audit (SRS §3.4, Appendix B.1, B.5, C.3)

- **Status:** **Accepted — D1 to D9 below. TBD-03, TBD-07 and TBD-15 stay open in SRS Appendix G; D5, D6 and D7 record the assumption made for each. The Reversal increase path is NOT built (D6).**
- **Date:** 2026-10-21
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)

## Context

- ADR-0007 built the Ledger increase path (REQ-FUNC-LEDGER.2). Component 4 still needed the decrease on a CONFIRMED
  Disbursement (REQ-FUNC-LEDGER.3), the non-negative guarantee (REQ-FUNC-LEDGER.4), the unauthorized-mutation error
  (REQ-FUNC-LEDGER.6) and a way to compare the stored balance with the history (REQ-FUNC-LEDGER.7).
- `ledger_entry` (V5) and `disbursement` (V4) already exist. No migration is needed or added.
- Invariants in play: 1 (BigDecimal money), 2 (only an Intake raises and only a CONFIRMED Disbursement lowers the
  balance), 3 (only the Ledger module writes the balance), 4 (balance >= 0), 5 (one decrease per Disbursement), 6 and 8
  (center isolation).
- `DisbursementService` (Component 6) does not exist yet. Everything below is the Ledger side of that contract.

## Decisions

**D1. Lock-then-apply, as for the increase.** `applyDisbursementDecrease(LockedLedger, disbursementId, amount)` follows
ADR-0007 L3: the caller takes the Farmer's Ledger with `lockLedger` (pessimistic `SELECT ... FOR UPDATE`), and then
applies. No JPA, no `@Version`. Both methods are `@Transactional(propagation = MANDATORY)`, so the Disbursement row, the
balance and the `ledger_entry` commit or roll back together. A `LockedLedger` is single-use: applying consumes it,
because the balance it holds is stale afterwards. The non-negative check runs on the locked balance and is the
authoritative one. All comparison and subtraction live in `LedgerArithmetic` (`wouldGoNegative`, `decrease`).

**D2. Contract for the future Disbursement module (Component 6).**
1. Call `lockLedger` BEFORE touching the Disbursement row (deadlock avoidance, the same reason L3 gives for the Intake).
2. Save the Disbursement row as `CONFIRMED` in the same transaction BEFORE `applyDisbursementDecrease` (SRS C.3 step 3,
   then step 4).
3. Validate the amount (> 0, at most 2 decimals, fits DECIMAL(15,2)) before calling. An invalid amount is an
   `IllegalArgumentException`, which has no mapping and would become a 500.
4. Pass the Disbursement's positive amount. The module stores the entry negated.

**D3. The decrease SQL is a guard, not just an insert.** `INSERT ... SELECT` joins `farmer` and `disbursement` and inserts
only for that Farmer (in the caller's center), when the Disbursement belongs to that Farmer, has `status = 'CONFIRMED'`,
is not a Reversal (`reversal_of_disbursement_id IS NULL`) and has exactly the given amount. Anything else inserts 0
rows and fails with a fixed `IllegalStateException`, which rolls the balance update back. Exactly one decrease per
Disbursement is checked under the lock (INV-05).

**D4. The creation-time pre-check is a hint.** `LedgerService.wouldGoNegative(scope, farmerId, amount)` reads the balance
without a lock and compares it with the amount (same `LedgerArithmetic.wouldGoNegative` as the real check, so the two can
never disagree). It ignores other open INITIATED and PROOF_UPLOADED Disbursements. **Consequence:** two open
Disbursements can each pass the pre-check, and the second then fails at confirmation with `409 Disbursement amount
exceeds available Ledger balance`. Closing this gap (counting open Disbursements) would be a new business rule and needs
a `knowledge_base.md` decision.

**D5. `UnsupportedLedgerMutationException` maps to `403` (ASSUMPTION).** The body is the SRS text `Unauthorized ledger
mutation event`; the requirement (REQ-FUNC-LEDGER.6) gives no status. `InsufficientLedgerBalanceException` maps to `409`
with the SRS error-table text. Both are explicit in `GlobalExceptionHandler`; an unmapped exception would be a 500.

**D6. The Reversal increase path is NOT implemented.** _(Resolved in ADR-0011.)_ REQ-FUNC-DISB.7 and SRS C.3 (`FlagDisbursement`/reversal) add the
amount back to the balance. That conflicts with Invariant 2, REQ-FUNC-LEDGER.2 and .6 (only an Intake raises the balance)
and with the two-value `ledger_entry.event_type` enum of B.5. A Reversal Disbursement row is refused by the decrease
path. This is open for Component 6, together with TBD-03 (who approves a Reversal). It is not resolved here.

**D7. Balance-replay audit.** `GET /api/v1/farmers/:id/ledger/audit` returns the replayed balance (the sum of every
`ledger_entry.amount` of the Farmer, increases positive and decreases negative), the stored `ledger_balance` and
`consistent`.
- The sum is order independent. That matters because `created_at` is truncated to seconds, so entries of the same
  second have no deterministic order. No ordered chain check is built; the database `CHECK (resulting_balance >= 0)`
  already covers non-negativity at every step.
- One scoped SQL statement reads both values, so one snapshot answers both and a concurrent write cannot create a false
  mismatch (tested with Intakes committing during repeated audits). No lock, so the audit never blocks an Intake.
- A mismatch is `200` with `consistent: false`, not an error. A negative or oversized replayed sum is also a mismatch.
- **Admin-only is an ASSUMPTION under TBD-07** (`AdminOnlyActions.VIEW_LEDGER_AUDIT`, enforced with
  `@RequiresCollectionCenterAdmin`). TBD-07 stays open.
- The controller lives in the ledger package, because only that package may mention the balance column and the history
  table. The path stays under `/farmers`.

**D8. Logging amendment to ADR-0007 I8.** I8 says "No new log lines". The audit adds exactly ONE: a fixed `WARN` when the
replayed and stored balances differ. It carries no Farmer id, amount or balance, and no argument. This amends I8 for this
one line only. **Trade-off:** a warning without an id is hard to act on. Locating the divergent Farmer is done by calling
the endpoint, not by reading the log. Adding the Farmer id would need a further amendment.

**D9. Architecture guards and open items.** `LedgerPackageRulesTest` now enforces: only `LedgerService` uses
`LedgerRepository` (inside the package too); a public API allowlist for the package; only `LedgerArithmetic` calls
BigDecimal `add`, `subtract`, `negate`, `compareTo`, `multiply` or `divide`; and the Intake and Disbursement flows do not
depend on `LedgerRepository`. The `lk.lactoledger.disbursement..` rule is **vacuous today** (the package has no classes;
`allowEmptyShould(true)`) and becomes active when Component 6 lands. There is **no CI pipeline** (no `.github`); the
guards run in the normal `./mvnw test`, which is what a future job will run.

## Consequences

- Two concurrent confirmations that together exceed the balance: exactly one succeeds, the other gets 409, and the
  balance is never negative (tested). An Intake and a decrease for one Farmer both complete without deadlock; a decrease
  for Farmer B is not blocked by a lock on Farmer A.
- The mutation gate (MSI > 80%) covers `LedgerService`, `LedgerArithmetic`, `LedgerEventType`, `LockedLedger` and
  `LedgerEntryResult`. `LedgerRepository`, `LedgerAuditController` and the records `LedgerAudit` and `LedgerBalances` are
  excluded as SQL glue, web glue and data holders.
- One survivor pair is equivalent: removing the `LedgerEventType.requireSupported(<constant>)` call in the two apply
  methods changes nothing, because a constant is never null. The guard exists for any future caller that passes a
  variable event type.

## Open and deferred

- **Component 6:** `DisbursementService` and the confirmation transition; the Reversal ledger effect (D6) and TBD-03.
- **Pre-check gap (D4)** and a new TBD entry for it.
- **TBD-07:** which actions are Admin-only. The audit is Admin-only as an assumption (D7).
- **TBD-15:** the morning-rush load target. The concurrency tests use placeholder thread counts and do not model real
  load.
- **Disbursement architecture rule** (vacuous) and the **missing CI pipeline** (D9).
- **Unique index** on `ledger_entry.source_disbursement_id` as a database backstop for INV-05 (like the one proposed for
  `source_intake_id` in ADR-0007); it needs a migration and an Appendix B.5 edit.

## Addendum: D10 and D11 (balance read endpoint, append-only guard)

**D10. Balance read endpoint.** `GET /api/v1/farmers/:id/ledger` returns the Farmer's current Ledger balance.
- *Why:* REQ-FUNC-LEDGER.1 says the Ledger record can be inspected, and the frontend Stage 5 contract needs
  `{ farmerId, balance }` for display. `GET /api/v1/farmers/:id` keeps excluding the balance (ADR-0006 addendum 4), so a
  separate endpoint in the ledger package is the one place the balance is exposed besides the audit.
- *Who:* Collection Center Staff and Admin alike, for a Farmer of the caller's own Collection Center. This is an
  ASSUMPTION under TBD-07 (identical until decided); there is no `AdminOnlyActions` entry. TBD-07 stays open.
- *Shape:* exactly two fields, `farmerId` and `balance` (a JSON number at scale 2, like the other money values). No
  history and no timestamps, for data minimization.
- *Lock:* none. It is a plain read through the scoped `readBalance`; an unknown Farmer and one of another center give the
  same `404 Resource not found`.

**D11. Append-only guard.** `LedgerAppendOnlyGuardTest` scans every main Java source and every Flyway migration (comments
stripped, string concatenations joined) and fails on `UPDATE`, `DELETE FROM`, `TRUNCATE`, `REPLACE INTO` or `DROP TABLE`
on `ledger_entry` (REQ-FUNC-LEDGER.7). Test helpers are excluded on purpose, because they delete rows to clean up the
shared container. `LedgerTestSupport.assertEntryShape` also checks the B.5 application-layer shape rules (source ids and
the sign of the amount match the event type, no negative resulting balance) on every entry of the concurrency and
decrease tests. **Not built, and open:** a database-level backstop, such as unique indexes on the source ids or
`REVOKE UPDATE, DELETE` on `ledger_entry` for the application user. The guard is a text scan and does not stop a
database operator or a future code path that builds SQL dynamically.

