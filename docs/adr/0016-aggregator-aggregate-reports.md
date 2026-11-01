# ADR-0016: Aggregate read-only reports for Aggregator Management (SRS REQ-FUNC-AUTH.4, §4.1 /aggregator/dashboard, Appendix E.11)

- **Status:** **Accepted. Every decision is an ASSUMPTION unless it quotes the SRS. TBD-38 (new) is open in SRS Appendix G; TBD-18 stays open.**
- **Date:** 2026-11-01
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)

## Context

- REQ-FUNC-AUTH.4: Aggregator Management is read-only, macro/aggregate-level, across Collection Centers, and never reaches
  individual Farmer, Intake, Ledger or Disbursement records or any Collection Center-scoped CRUD.
- Until now the Aggregator could log in (ADR-0004) but no route served the dashboard of Appendix E.11. `CallerScope.AggregateScope`
  existed with no repository using it.
- The Farmer dashboard (ADR-0014 D6 to D10) fixes the meaning of "earned", "paid", "reversed" and of an average. This ADR
  reuses those meanings and adds no business rule.

## Decisions

**D1. Routes (ASSUMPTION, TBD-38 a).** `GET /api/v1/aggregate/volume`, `/quality` and `/payouts`, in the new package
`lk.lactoledger.aggregate`. GET only; every method has `@RequiresAggregatorManagement`. No write, no drill-down. The scope comes
from `CallerScope.from(currentCaller.require())`; no path variable, body or query parameter feeds it.

**D2. Response envelope: one additive factory.** `data` is an object (period, totals, `centers`) and `meta` is the pagination
block of the `centers` list. `ApiResponse.page(...)` can only put a list in `data`, so `ApiResponse.ok(T data, Page<?> pageMeta)`
was added. It builds its `meta` through the same private helper as `page()`, which was refactored to use it. It is purely
additive: `page()`, `ok(data)`, the record components and the serialisation are unchanged. **This is the only change to a shared
class.** `meta` carries pagination only. Rejected: a new envelope; putting the totals in `meta`; building the record by hand in
the controller (duplicated meta logic).

**D3. Period (ASSUMPTION, TBD-38 a).** `from` and `to` are ISO dates, UTC calendar days, both inclusive. The query window is the
half-open `[from 00:00, to + 1 day 00:00)`, like `DashboardWindow`. Default: the current UTC month from the injected `Clock`. An
unparsable date, `from` after `to`, or a period over `MAX_RANGE_DAYS = 366` (a named constant, an assumption) is a 400. Intakes
are bucketed by `intake_timestamp` and Disbursements by `disbursement_date`, as in ADR-0014.

**D4. Unknown parameters are errors.** Only `from`, `to`, `page` and `limit` are accepted. Any other name (for example
`collectionCenterId`, `farmerId`) and any repeated parameter is a 400 with the generic "Invalid request" body (an
`InvalidRequestException`), never silently ignored. This mirrors the idea of `PortalScopeGuard` but answers 400, not 403: the
Aggregator is allowed to see every Center, so naming one is a malformed request, not an attempt on someone else's data. Paging
uses `PageParams` (page from 1, limit 1 to 100, default 20).

**D5. Totals over all Centers, the page over the list.** The repository returns one row per Collection Center (a handful to a few
dozen at pilot scale), sorted by `name`, then `collection_center_id`, with the same ORDER BY in both queries. The pure
`AggregateAssembler` computes every total and overall average over all rows, then cuts out the requested page, so the totals do
not depend on the page and the same `page` and `limit` give the same Centers on all three routes. Rejected: SQL `LIMIT` plus a
second totals query (more SQL, two places that must agree); it can be reintroduced if the number of Centers grows large. Every
Collection Center is listed (LEFT JOIN from `collection_center`), with 0.00 and `null` averages when it had no activity.
The repository takes a `CallerScope`, switches exhaustively on the sealed type, returns data for `AggregateScope` only and throws
`AccessDeniedException` for `CenterScope` and `FarmerScope` (the inverse of `FarmerIntakeTrendRepository`). Fixed SQL, named
parameters, `GROUP BY collection_center_id` only; the row types hold no Farmer, Intake, Disbursement or staff field. The existing
`idx_intake_center_timestamp`, `idx_farmer_collection_center` and `idx_disbursement_farmer` serve the queries: **no migration**.

**D6. Payout figures and averages (ASSUMPTION, TBD-38 b, c).** `earnedAmount` is the sum of the stored Intake `payout_amount`
(the Pricing Engine result, never recomputed). `paidAmount` and `reversedAmount` use the exact status rules of
`FarmerDisbursementTrendRepository` (ADR-0014 D9): paid is an original Disbursement in `CONFIRMED`, `DISPUTED` or `FLAGGED`,
reversed is a `CONFIRMED` Reversal, `INITIATED` and `PROOF_UPLOADED` count nowhere. They are shown side by side, not netted. An
average is the sum divided by the Intake count at scale 2, HALF_UP, `null` when the count is 0 (ADR-0014 D8); the overall average
is the overall sum divided by the overall count, never a mean of the Center averages. A volume-weighted average is the
alternative; it is a change to `AggregateAssembler.average` only. All values are `BigDecimal`, scale 2.

**D7. Disbursement to Collection Center (ASSUMPTION, TBD-38 d).** `disbursement` has no `collection_center_id`. The SRS and
knowledge base do not say which Center a Disbursement belongs to. The code does: every Disbursement read and write is scoped
through `JOIN farmer ... farmer.collection_center_id` (ADR-0005 G3, `DisbursementRepository`), and the Disbursement is initiated
for a Farmer of the initiating Staff's own Center. This ADR uses the Farmer's Center, in one place: the `JOIN farmer` of the
payout query in `AggregateReportRepository`. Consequence: if a Farmer's Collection Center were ever changed, all of that Farmer's
past Disbursements would move to the new Center in these figures, while past Intakes stay with the Center stored on the Intake
row, so earned and paid of one Center could then describe different Farmers. No Farmer-transfer path exists today. Rejected: the
initiating Staff's Center (it needs a second join, and a Staff account cannot change Center either, but it would disagree with
every other Disbursement query); adding a `collection_center_id` column to `disbursement` (a migration and a backfill, out of scope).

**D8. Small-cohort disclosure (ASSUMPTION, TBD-38 e). NOT implemented.** A Collection Center with very few Farmers can make an
aggregate effectively individual data (Constraint 8a). No threshold, suppression or merging exists. The owner decides before the
pilot go-live.

**D9. Tests and guards.** Real-MySQL integration tests with exact figures; a role matrix and 401 cases; validation; a key scan
that finds no record-level key; a route-driven sweep over every mapped route that expects 403 for the Aggregator; a structural
ArchUnit test (GET only, Aggregator-only, scoped repositories, no component named after a Farmer, Intake, Disbursement or Staff,
no outside use of the repository), shown to fail on fixtures; unit and jqwik tests of the assembler. The route sweep found no
production route that lets the Aggregator through. Two existing guards needed a change that is not a loosening: the JdbcClient
allow-list of `CredentialsAccessArchTest` gained `AggregateReportRepository`, as it did for every earlier repository; the
controller whitelists of `EndpointAuthorizationArchTest` and `DataLayerAuthorizationArchTest` were not touched, the controller is guarded.

## Not done

- Aggregator account provisioning (TBD-18), drill-down routes, small-cohort thresholds, any frontend.
- Knowledge base: no business rule was added or changed, so no edit to `knowledge_base.md` is required. (Optional wording, if the
  owner wants it: under Aggregator Management, "aggregate means grouped by Collection Center; a Disbursement is counted in its
  Farmer's Collection Center".)
