# ADR-0022: Idempotency of POST /api/v1/disbursements

- **Status:** Accepted (ASSUMPTION under TBD-32). **TBD-24 (key retention) stays open.** Two different keys for the same payment can still duplicate.
- **Date:** 2026-12-01
- **Owner:** Y.G.P.C. Thilakarathna (project owner)

## Context

A retry of `POST /api/v1/disbursements` created a second `INITIATED` Disbursement, and a second Ledger decrease when both were confirmed (Invariant 4 area, TBD-32). Intakes already solved this (ADR-0019).

## Decisions

- **D1 Same contract as intakes.** Required `Idempotency-Key` UUID header. New = 201, replay = 200, same key with a different body = 409, missing = 400 "Idempotency-Key header is required", not a UUID = 400 "Invalid request".
- **D2 Reuse.** The public `intake.IdempotencyKey` and `IdempotencyKeyConflictException` are reused as they are; no intake class moves.
- **D3 Table.** V23 `disbursement_idempotency_key`, primary key (center, key), SHA-256 hash of Farmer, method, amount (value, not scale), date and frequency. Scoped by the center from the token.
- **D4 Order.** Shape is validated before any claim. Claim, create and attach run in one transaction, so any failure rolls the claim back and the key is not consumed. `DisbursementCreation` is not `@Transactional`.
- **D5 Replay.** A duplicate is read after that transaction ended and returns the record's CURRENT state (for example `CONFIRMED`), not its state at creation. No new Ledger entry is ever written by a replay.
- **D6 Lock failure.** A `PessimisticLockingFailureException` reruns the whole attempt exactly once; a second failure propagates.
- **D7 Cascade FK.** `disbursement_id` references `disbursement` with `ON DELETE CASCADE`. The application never deletes Disbursements; the cascade only keeps test cleanup unchanged.
- **D8 Reversal unchanged.** `POST /:id/reversal`, flag and proof upload are not idempotency-keyed: they are guarded by status and the one-Reversal-per-original index.

## Consequences

- Clients must send the header; existing callers and tests were updated.
- Keys are never purged (TBD-24). Refusing duplicates with different keys is not built.
