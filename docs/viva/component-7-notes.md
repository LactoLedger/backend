# Component 7 viva notes: Farmer Portal and Inquiry Management

Plain notes, one page. Sources: SRS §3.7, ADR-0005, ADR-0014 and the test classes named below.

## 1. Four design choices to defend

1. **The scope (`CallerScope`) lives in the data layer.** The Farmer id or the Collection Center id comes only from the
   verified token. Every repository method takes the scope first and puts it in the SQL (`farmer_id = :scopeId` or
   `collection_center_id = :scopeId`). So a forgotten filter in a controller cannot leak data, and a request parameter
   cannot widen the result. A wrong scope type throws `AccessDeniedException`.
2. **New scoped read repositories in the owner packages, not wider old ones.** The dashboard reads come from
   `FarmerIntakeTrendRepository` (intake) and `FarmerDisbursementTrendRepository` (disbursement). `IntakeRepository` and
   `DisbursementRepository` stay as they are, and their package rules still say only their own service uses them. Each
   new query reads one table, one Farmer, no JOIN.
3. **One statement for the two risky writes.** A new Inquiry is one `INSERT ... SELECT` from the Farmer's own row, so the
   Collection Center is inherited by the database and never typed by anyone. A reply is one compare-and-set
   (`UPDATE ... WHERE ... AND status = 'OPEN'`), so two Admins replying together give exactly one winner and one 409.
4. **404, not 403, for another center's Inquiry.** It is the same body as a missing id (ADR-0005 G5), so a caller cannot
   learn that an Inquiry exists elsewhere. The old SRS row said 403; the SRS now says 404.

## 2. How the two invariants are proved

- **Invariant 6 (Inquiry isolation between centers):** `InquiryApiIntegrationTest` (isolation matrix, manipulated
  parameters, identical 404 bodies), `InquiryWriteRepositoryIntegrationTest` (reply returns 0 for another center),
  `InquiryReplySmsIntegrationTest` (cross-center reply sends no SMS, same-Inquiry race), `InquiryStructureArchTest`, and
  steps 6 and 7 of `Component7EndToEndTest`.
- **Invariant 9 (dashboard uses only the Farmer's own data):** `TrendQueryRulesTest` reads the SQL by reflection and fails
  on a JOIN, a second table, a missing Farmer filter or a GROUP BY other than the month (shown to fail on fixtures);
  `PortalStructureArchTest` limits what the portal may depend on; `PortalDashboardIntegrationTest` and
  `PortalDashboardIsolationPropertyIntegrationTest` show A's dashboard does not change when other Farmers' rows change;
  step 4 of `Component7EndToEndTest` compares the JSON byte for byte.

## 3. Likely examiner questions

1. *Why not just filter by Collection Center in the service?* A filter in code can be forgotten. Here the SQL itself
   carries the scope, and arch tests fail the build if a repository method lacks a scope parameter.
2. *What stops a Farmer posting another center's id?* The submit body accepts only `inquiryText`; any other property is a
   400 and nothing is stored. The center is inherited by the SQL, and a test sends forged ids in the body and the query.
3. *Does the SMS block the reply, and what if the gateway is down?* No. The event is published inside the transaction and
   the SMS is sent after commit on another thread. Tests block and fail the gateway: the reply is still 200 and stored.
4. *How do you know the dashboard numbers are right?* The end-to-end test uses hand-calculated payouts, averages and
   month totals, and the pricing stays in `PricingEngine`; the dashboard only sums stored payouts.
5. *What if two Admins reply at once?* The compare-and-set lets one update succeed; the other gets 409 and no event.
   `InquiryReplySmsIntegrationTest` runs this race on a real database.

## 4. Known limitations

- **TBD-20:** nobody can obtain Farmer Portal credentials yet, so the portal cannot be used in the pilot.
- **TBD-19:** no rate limit on login or on Inquiry submission; a Farmer can submit many Inquiries.
- Inquiry write bodies are capped at 8192 bytes by a small filter after authentication (ADR-0014 D23); a larger body is the same 400 "Invalid request". The number of Inquiries per Farmer is still unlimited.
- **TBD-07, TBD-17, TBD-26, TBD-35, TBD-36:** roles, status values, SMS length, UTC month buckets and the Inquiry rules
  are assumptions, not owner decisions.
- **TBD-33:** no erasure path for Inquiry rows or replies, which are personal data; the 21-day erasure rule is not met yet.
- Reply body ignores unknown properties (harmless, it carries no scope); the submit body does not.
- Fuller list and findings: ADR-0014, "Component 7 closing summary".
