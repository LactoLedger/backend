# ADR-0014: Farmer Portal and Inquiry (SRS §3.7, Appendix B.7, B.9)

- **Status:** **Accepted for stage 1 (D1 to D5 below). Every decision is an ASSUMPTION unless it quotes the SRS. TBD-17 and TBD-22 stay open in SRS Appendix G; TBD-20 stays open. Later stages append to this file.**
- **Date:** 2026-10-25
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)

## Context

- Component 7 has four stages: (1) read side, receipt history and profile (REQ-FUNC-PORTAL.1, .2, .3, .10); (2) dashboard
  (REQ-FUNC-PORTAL.4, .5); (3) Inquiry submission and reply (REQ-FUNC-PORTAL.6 to .9); (4) hardening.
- SRS §4.3.4 had no `/api/v1/portal/*` routes. Knowledge base §2 (Farmer Portal Session) grants the Farmer read access to
  receipt history and profile/contact details; Constraint 8 and 8a say the Portal shows a Farmer their own data and nothing more.
- Scope comes from the verified token only (ADR-0002, ADR-0005 G1 to G7): `CallerScope.from(currentCaller.require())` is a
  `FarmerScope` for a Farmer token. ADR-0006 addendum 4 already keeps bank fields and the balance out of Farmer views.

## Decisions

**D1. Route contract (ASSUMPTION).** The Inquiry routes keep the SRS shape (`POST /api/v1/inquiries`,
`PUT /api/v1/inquiries/:id/reply`) and are built in stage 3. This stage adds `GET /api/v1/portal/receipts?page&limit` and
`GET /api/v1/portal/profile`. Both are Farmer-only (`@RequiresFarmer`) and are documented in SRS §4.3.4.

**D2. Foreign-scope parameter (ASSUMPTION; TBD-22 stays open).** A portal request that carries a `farmerId` query parameter
different from the caller's own, or any `collectionCenterId` parameter, is rejected with 403 and the REQ-FUNC-PORTAL.10 text
`Not authorized to access this resource`, inside the four-field envelope. The text lives in one constant,
`NotAuthorizedResourceException.MESSAGE`. A `farmerId` equal to the caller's own is ignored, not an error. The parameter never
changes the scope in any case. The check is one pure method on `PortalScopeGuard`, called first on every portal route. A
non-Farmer token never reaches it: method security answers 403 `Insufficient privileges for this action` first.

**D3. Receipt read placement (ASSUMPTION).** `SmsReceiptRepository` stays package-private (ADR-0009). Receipt history is read
through a new public `SmsReceiptHistoryRepository` in `lk.lactoledger.notification`, whose methods all take a `CallerScope`.
It joins `sms_receipt` to `milk_intake_record` and filters by `milk_intake_record.farmer_id`, so the receipt is found by the
Farmer who owns the Intake, not by the mobile number stored on the receipt (a number can change; the Intake cannot).
`FarmerScope` is the only supported scope. `ReceiptHistoryRow` has no mobile number. The notification package still depends on
neither `ledger` nor `pricing`, because the balance is read from the receipt row, not from the Ledger.

**D4. Profile fields (ASSUMPTION).** The profile returns only `mobileNumber`, `phoneType`, `contactDetails`,
`consentSignatureCaptured` and `consentTimestamp`. Never bank fields, the Ledger balance, `portal_credentials_hash`,
`collection_center_id` or `farmer_id` (REQ-FUNC-PDPA.10, Constraint 8). `FarmerRepository.findProfile` takes a `FarmerScope`
only and selects exactly those columns; it does not reuse `FarmerDetail`.

**D5. TBD-17 value set (ASSUMPTION; not built yet).** For stage 3 the Inquiry `status` is assumed to be `OPEN` and `REPLIED`.
TBD-17 is not resolved.

## Open and deferred

- TBD-20 (how Farmer Portal credentials are issued) is untouched.
- Stage 2 (dashboard), stage 3 (Inquiry write and reply) and stage 4 (hardening, mutation run) are not built.

## Stage 1 outcome

(Appended when the stage-1 tests and gates have run.)
