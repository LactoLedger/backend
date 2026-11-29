# ADR-0019: Idempotency of POST /api/v1/intakes

- **Status:** Accepted (ASSUMPTION: the contract comes from the frontend's `docs/api-assumptions.md` D1; the SRS edit is made by this task). **TBD-24 (key retention) and TBD-25 (`X-Recorded-At`) stay open.** The end-to-end run with the PWA offline queue is not proved, so REQ-NF-RELY-5.2 is **In Progress**.
- **Date:** 2026-11-29
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)
- **Supersedes:** ADR-0007 I7 ("Idempotency is NOT implemented"). I1 to I6 and I8 are unchanged except where D4 below inserts one step.

## Context

- REQ-NF-RELY-5.2 asks for "exactly once" submission of every queued Intake, and Invariant 3 asks for exactly one SMS Receipt per Intake. With no idempotency a retry after an unknown outcome (a timeout after the server committed) creates a second Intake, a second Ledger increase and a second SMS (ADR-0007 I7).
- The frontend already sends `Idempotency-Key: <UUID v4>` and relies on: first request `201`, replay `200` with the original, same key with a different body `409`, missing key `400` (`api-assumptions.md` D1).
- MySQL runs at REPEATABLE READ. Under it, a transaction that has already read the key table keeps seeing the old snapshot, so a duplicate cannot be resolved by reading again inside the same transaction.

## Decisions

**D1. Contract.**

- `Idempotency-Key` is **required**. Missing: `400` "Idempotency-Key header is required". Present but not a UUID in the 36-character form (any letter case, stored in lower case): `400` "Invalid request". The value is never logged or echoed.
- First request `201`. Replay with the same key and the same values `200` with exactly the original `data`; no new Intake, Ledger entry, event or SMS. Same key, different values: `409` "Idempotency-Key was already used with a different request".
- Keys are scoped to the caller's own Collection Center, taken from the token (never from the body). Two centers can use the same key.
- A failed request (any 4xx or 5xx) does not consume the key.
- The header is read and validated by `IntakeController` (so the HTTP contract is tested without the service). The check order is: security (401/403), body binding (the measurement text for a bad body), the key (`400`), then the service: own-center check (`403`), blank `farmerId` (`400`), measurement validation (`400`), the claim, the consent gate (`404`).

**D2. Key store and request hash (V22, Appendix B.12).** Table `intake_idempotency_key`: primary key `(collection_center_id, idempotency_key)`, `request_hash CHAR(64)`, `intake_id` (foreign key, UNIQUE, **nullable only inside the claiming transaction**), `created_at`. It holds no personal data. The hash is SHA-256 over `farmerId`, `collectionCenterId`, `volumeLiters`, `lr` and `fatPercent`; each decimal is written without trailing zeros (`stripTrailingZeros().toPlainString()`), so `10`, `10.00` and `1E+1` are equal; the two ids are length-prefixed so no pair of different requests shares a text. Client-supplied `nf`, `snf`, payout and timestamps are not bound (ADR-0007 I4) and so are not hashed. `IntakeFingerprint` does comparison only: there is no pricing or balance arithmetic outside `PricingEngine` and `LedgerService`.

*Why `intake_id` is nullable:* the key must be claimed before the Intake exists (D4), so the row is inserted with `NULL` and filled in by an `UPDATE` in the same transaction. After commit it is never `NULL`. MySQL's UNIQUE index allows many NULLs, so "one key per Intake" still holds.

**D3. Transaction structure (a correction of the first plan).** `IntakeService.record` is the public entry point, keeps method security (`@RequiresCollectionCenterRole`) and is **not** `@Transactional`. It runs each attempt in a `TransactionTemplate`. A non-transactional method that calls a `@Transactional` method of the same bean would bypass the Spring proxy and run with no transaction; a programmatic template has no proxy to bypass. The replay read uses a second template with `PROPAGATION_REQUIRES_NEW` and `readOnly`. The class stays one `@Service` that depends on `FarmerCCService`, so `IntakeConsentGateArchTest` and the "only IntakeService uses IntakeRepository" rule still hold unchanged.

**D4. Order inside one attempt (one transaction).** Price (this is the measurement validation) -> **claim the key** -> consent gate -> lock the Ledger -> insert the Intake -> attach the key -> apply the Ledger increase -> publish the event. The own-center check and the blank-`farmerId` check run before the transaction opens. The claim is placed after the checks that need no database and before the consent gate and the Ledger lock, so a request that is refused for its measurement or its center never claims a key, and concurrent duplicates queue on the key's primary key row, **not** on the Farmer or Ledger rows (no new lock order is introduced against ADR-0011 D3 and the D28 lock-order audit: the key row is taken first and nothing is held while waiting).

**D5. Duplicate and lock-failure handling.**

- The claim is a plain `INSERT` and the duplicate is detected by catching Spring's `DuplicateKeyException` in `IdempotencyKeyRepository.claim`, which rethrows the internal `IdempotencyKeyAlreadyClaimedException` carrying the hash. `INSERT IGNORE` is **not** used (it also swallows unrelated errors and gives no signal).
- `IdempotencyKeyAlreadyClaimedException` is a `RuntimeException`, so the attempt's transaction rolls back and **ends** before anything else happens. Only then is the original read, in a **new** read-only transaction (REPEATABLE READ would otherwise show a snapshot older than the winner's commit). Same hash: replay (`200`). Different hash: `IdempotencyKeyConflictException` (`409`). No original found (it cannot happen while nothing is purged): `IllegalStateException` (`500`), never a silent success.
- **Rollback while others wait.** A second request with the same key blocks on the first one's uncommitted key row. If the first request commits, the waiter gets the duplicate-key error and replays. If the first one **rolls back**, the key was never consumed and a waiter's insert succeeds and becomes the new owner. With several waiters InnoDB can report a deadlock among them (they all acquire a shared lock on the released index record, then each wants an exclusive one) and rolls the victims back with `CannotAcquireLockException`.
- **A deadlock is NOT treated as a replay.** The victim's transaction rolled back, so there may be no committed original to read. The **whole attempt** is run once more (`attemptWithOneRetry`): it either claims the key or meets the winner's duplicate and replays. The catch is `PessimisticLockingFailureException` (the common parent of `DeadlockLoserDataAccessException`, `CannotAcquireLockException` and `PessimisticLockingFailureException`; checked against Spring Framework 7.0.9, where `DeadlockLoserDataAccessException` still exists but is not the type a caller should depend on). **One** retry only: a second failure is returned as the server error it is (`500`), and the client's own retry is safe because the key is not consumed.
- Measured on MySQL 8.4 (Testcontainers): in the failing-winner test (12 parallel requests, the winner fails after the claim) InnoDB reported deadlocks that were all absorbed by the single retry, in 5 of 5 runs (8 retries per run in the two parallel tests together). This is a measurement on one machine, not a proof that a second deadlock can never happen.

**D6. Failure after the claim rolls the key back.** The claim, the Intake, the key attachment, the Ledger entry, the balance change and the event publication share one transaction. A failure at any later step (the test throws from a synchronous listener on the event, the last step) rolls back all of them; the same key can then be used again and creates the Intake normally. `AFTER_COMMIT` listeners (the SMS Receipt dispatch) never run for a rolled-back attempt.

**D7. TBD-24: retention.** Nothing is purged. A replay always finds its original and the table grows by one row per Intake (one 36-byte key, a 64-byte hash and two ids). `IdempotencyKeyRepository` carries the marker `TBD-24` next to the claim, where a purge would be added. The owner must choose a window that outlasts the longest time a queued Intake can stay on a device (TBD-26 on the frontend side) before any purge is written; a purge shorter than that would let a very late retry create a duplicate again.

**D8. TBD-25: `X-Recorded-At`.** Still ignored (no error, no effect). The Intake time is the server clock. So a queued Intake that syncs hours later carries the sync time, not the delivery time. The request hash does not include the header, and the header does not take part in replay. CORS already allows both headers (`SecurityConfig`).

**D9. Logging.** No key, hash, Farmer id or measurement in any log line (ADR-0007 I8 unchanged). `IdempotencyKey.toString()` prints only the class name.

## Consequences

- A retry after an unknown outcome can no longer create a duplicate Intake, Ledger increase or SMS Receipt. Invariant 3 now also holds under client retries.
- **Breaking change:** every `POST /api/v1/intakes` must carry a key; a client without it gets `400`. The PWA already sends one. Existing tests were updated.
- The key table is written on every Intake (one more insert and update in the same transaction).
- A duplicate request costs two short transactions (the rolled-back claim and the read).
- Cleaning up test data now has to delete `intake_idempotency_key` rows before the Intakes and centers (the foreign keys have no cascade).

## Limits

- **Not proved:** the end-to-end run of the PWA offline queue against this server (REQ-NF-RELY-5.2 stays In Progress). Only this server's behaviour is tested.
- Keys are never purged (TBD-24). `X-Recorded-At` is ignored (TBD-25).
- The same key with the same body after a Farmer is erased returns the stored original, which holds the Farmer id but no personal data beyond what the original response already held (decided with the owner).
- One retry on a lock failure; a second one is a `500`.
- Disbursements and Reversals have no idempotency (ADR-0013); the frontend proposes the same header for them. Out of scope here.

## Evidence map

| Evidence | Where |
|---|---|
| Replay, different body, parallel, rollback, two centers, failed request | `IntakeIdempotencyIntegrationTest` (real MySQL 8.4) |
| Claim order, replay, conflict, retry once, rollback | `IntakeServiceTest` |
| Header rules (missing, malformed, `200`/`201`/`409`) | `IntakeControllerTest`, `IdempotencyKeyTest` |
| Request hash | `IntakeFingerprintTest` (examples and jqwik properties) |
| Duplicate signal, scope, original | `IdempotencyKeyRepositoryIntegrationTest` |
| Schema | `SchemaMatchesAppendixBTest` (B.12), `MigrationRollbackNotesTest` (V22 rollback note) |
