# Local quality gates report (stage 2)

Gates: per-class MSI > 80% (knowledge_base.md 6b) and CRAP <= 5 (6a).

## Commands
1. `FNM_AUTORUN_GUARD=1 ./mvnw -B -ntp -o test` (writes `target/site/jacoco/jacoco.xml`), then
   `java scripts/CrapCheck.java target/site/jacoco/jacoco.xml` (whole project, `lk/lactoledger`).
2. `FNM_AUTORUN_GUARD=1 ./mvnw -B -ntp -o -Pmutation test-compile org.pitest:pitest-maven:mutationCoverage`
   (threshold 81 in pom.xml; 80 would accept exactly 80%).
3. `java scripts/MsiCheck.java target/pit-reports/mutations.xml` (exit 0 pass, 1 fail, 2 usage/read error).

## MSI (detected/total, before = after)
| Scope | Before | After |
|---|---|---|
| pricing.PricingEngine | 20/20 100% | 20/20 100% |
| ledger.LedgerService | 31/34 91.2% | 31/34 91.2% |
| disbursement.DisbursementService | 72/73 98.6% | 72/73 98.6% |
| pricing | 78/78 | 78/78 |
| ledger | 67/70 95.7% | 67/70 95.7% |
| disbursement | 129/133 97.0% | 129/133 97.0% |

PIT overall: 416 mutants, 409 killed (98%). Adding `DisbursementLifecycleStatefulPropertyTest` to targetTests
did not change the counts.

## CRAP offenders (> 5), whole project
Before: 8. After: 0 (969 methods scored).
- Split into small private methods: `BootstrapProperties.<init>` (11), `CollectionCenterService.createStaffAccount` (8),
  `FarmerCCService.registerFarmer` (8), `AuthenticatedPrincipal.requireClaim` (8), `TextitProperties.isAllowedUrl` (8),
  `TextitProperties.<init>` (6).
- Fixed by tests only: `TextitSmsGatewayClient$Deadline.expire` (cc 2, 0%; wire tests end at the JDK read timeout
  first; new `TextitDeadlineTest`) and `ErrorLogging.copy` (cc 4, 56%; new `ErrorLoggingTest`).

## Accepted undetected mutants (7, none new)
- `DisbursementService.confirm` line 313: requireTransition removal, equivalent (the state guard is enforced again later).
- `LedgerService` lines 76, 119, 149: `LedgerEventType.requireSupported` removals, unobservable (all event types are supported).
- `EncryptedFileProofStorage.decrypt` line 132: boundary at the minimum length, equivalent.
- `EncryptedFileProofStorage.save` line 68 (restrictToOwner, Windows only) and line 74 (deleteTemp, NO_COVERAGE).

## Run times
Tests ~6 min; PIT ~5 min; CrapCheck and MsiCheck under 2 s.

## How each gate was shown to fail
- MsiCheck: fixtures in `target/fixtures/` (81% exit 0; exactly 80% exit 1; a missing class exit 1; a missing file exit 2).
- PIT threshold: set to 100, run ended `BUILD FAILURE: Mutation score of 98 is below threshold of 100`, restored to 81.
- CRAP: the pre-fix run reported 8 offenders (exit 1); after the fixes 0 (exit 0).
