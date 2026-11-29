# Invariant coverage (property and guard tests)

Invariant numbers follow `knowledge_base.md` section 4. Some older tests use a different numbering and were left alone.

| Invariant | Test classes | Technique | Limits |
|---|---|---|---|
| INV-01 NF/SNF deterministic, no override | `PricingEnginePropertyTest`, `IntakePropertyTest`, `IntakeComputedColumnsGuardTest` | jqwik properties over the valid domain; source scan for UPDATE/DELETE on `milk_intake_record` and SET of `nf_value`/`payout_amount` | Formulas and tiers are placeholders (TBD-01, TBD-02, TBD-04); only determinism and equality with `PricingEngine` are proved |
| INV-02 Balance changes only on intake, confirmed disbursement, reversal | `LedgerServiceStatefulPropertyTest`, `LedgerWriteGuardTest` | jqwik `ActionSequence` on the real `LedgerService` with an in-memory repository (snapshot/restore as rollback); source scan | The in-memory double models the SQL contract, it does not run SQL; SQL is covered by the integration tests |
| INV-03 Exactly one SMS Receipt per Intake | `IntakePropertyTest` (one event per Intake), `SmsReceiptExactlyOncePropertyTest`, `NotificationServiceTest`, `SmsReceiptDispatchIntegrationTest` | jqwik properties with repeated deliveries and gateway success, failure and throw | Sequential only. No outbox: a crash after commit but before the listener sends no receipt. Dispatch happens before the insert, so a failed insert plus a redelivery would send twice (related TBD-09); insert failures are not generated |
| INV-04 Balance >= 0 | `LedgerServiceStatefulPropertyTest`, `LedgerDecreasePropertyTest`, `DisbursementLifecycleStatefulPropertyTest`, `DisbursementProofConcurrencyIntegrationTest` | stateful and arithmetic properties; real-database concurrency test | jqwik does not test concurrency; the integration test does |
| INV-05 Decrease only on PROOF_UPLOADED -> CONFIRMED | `DisbursementLifecycleStatefulPropertyTest`, `DisbursementConfirmationPropertyIntegrationTest` | stateful property; seeded-random integration test | `PROOF_UPLOADED` is never a resting state in the model |
| INV-06 Inquiry isolation | `InquiryIsolationPropertyIntegrationTest`, `InquiryApiIntegrationTest`, `DataLayerRbacIntegrationTest` | seeded `java.util.Random` against a real database (not jqwik: the Spring context cannot be injected into a `@Property` without a new dependency) | 6 tries per run; the seed is in every assertion message |
| INV-07 Reversal is the additive inverse | `DisbursementLifecycleStatefulPropertyTest`, `DisbursementReversalPropertyIntegrationTest` | stateful property; seeded-random integration test | Assumes a self-approved Reversal (TBD-03) |
| INV-08 CONFIRMED core fields immutable | `DisbursementLifecycleStatefulPropertyTest`, `DisbursementReversalPropertyIntegrationTest`, `DisbursementImmutabilityGuardTest` | stateful property; seeded-random integration test; source scan | Assumes a self-approved Reversal (TBD-03) |
| INV-09 Farmer analytics use own data only | `PortalDashboardIsolationPropertyIntegrationTest`, `TrendQueryRulesTest` | seeded-random integration test; rule test | 6 tries per run |
| Rules 2b and 3 (shape only) | `PricingShapeOnlyPropertyTest` | jqwik properties: SNF monotonic in CLR and Fat%, payout monotonic in multipliers, Fat% and SNF%, tier partitions over 0..999.99 | Blocked on TBD-01, TBD-02, TBD-04: asserts no DAPH correctness; extend, do not replace, when resolved |

## Task names

| Task name | Test |
|---|---|
| NfSnfAreDeterministic | `reqFuncPrice1_invariant1_*` in `PricingEnginePropertyTest` |
| LedgerBalanceNeverNegative | `LedgerServiceStatefulPropertyTest` |
| LedgerUnchangedBeforeConfirmed | `checkLedger` / `checkEntries` in `DisbursementLifecycleStatefulPropertyTest` |
| ReversalIsExactAdditiveInverse | `checkInvariant7Balance` in `DisbursementLifecycleStatefulPropertyTest` |
| ConfirmedCoreFieldsNeverMutate | `checkRows` in `DisbursementLifecycleStatefulPropertyTest` |
| SnfIsMonotonicInClrAndFat, TierPartitionHasNoGapsOrOverlaps | `PricingShapeOnlyPropertyTest` |

## Known limits

- jqwik does not test concurrency; the integration tests do.
- `PROOF_UPLOADED` is never a resting state in the lifecycle model.
- There is no outbox. A crash after commit but before the listener runs sends no receipt, and a failed insert plus redelivery would send twice (related TBD-09).
- INV-07 and INV-08 assume a self-approved Reversal (TBD-03).
