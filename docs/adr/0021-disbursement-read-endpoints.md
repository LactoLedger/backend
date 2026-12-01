# ADR-0021: Disbursement read endpoints

- **Status:** Accepted (ASSUMPTION, TBD-39). The frontend already calls both routes; this ADR records the contract.
- **Date:** 2026-12-01
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)

## Context

- `GET /api/v1/disbursements` and `GET /api/v1/disbursements/{id}` returned 405 and 404. Only the audit chain (ADR-0012) could be read.

## Decisions

**D1. Routes.** List with `status`, `farmerId`, `page` (from 1), `limit` (1 to 100, default 20); detail by id. Newest first (`created_at`, then `disbursement_id`, descending).

**D2. Roles.** Staff and Admin may both read (`@RequiresCollectionCenterRole`), the same as TBD-07 for other reads. Farmer and Aggregator get 403.

**D3. Scope.** The Farmer join is the scope, as in every Disbursement read (ADR-0005 G3). A Disbursement of another center is 404, identical to an unknown id. A `farmerId` of another center is a 200 with an empty page and never counts in `total`.

**D4. View.** A new `DisbursementView` record with `createdAt` (nullable) and `reversedByDisbursementId`, taken from a LEFT JOIN on the Reversal row. No migration. No file reference is exposed. `toString` prints no id or amount.

**D5. Read-only.** `@Transactional(readOnly = true)`, no lock, no Ledger call. Existing records (`Disbursement`, `DisbursementResponse`, `ReversalResponse`, `DisbursementHistoryEntry`) are unchanged.

## Consequences

- A bad `status`, `page` or `limit` is 400 "Invalid request".
- If Staff should not read, change the two annotations and add `AdminOnlyActions` entries.
