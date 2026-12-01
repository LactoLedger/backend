# CI gate evidence

- **Date:** 2026-11-30
- **Owner:** Y.G.P.C. Thilakarathna
- **Task:** CI/CD Pipeline (GitHub Actions)
- **References:** knowledge_base.md §6a (CRAP), §6b (MSI); SRS §5.7; ADR-0018; ADR-0020

## 1. Summary

Eight deliberately broken pull requests (4 backend, 4 frontend) were opened against `main`. Each one failed its intended CI check. All were opened for evidence only and were not to be merged.

Results in section 4 are as observed and reported by the developer on GitHub. The repositories are private, so the links need repository access. Screenshots are the evidence for anyone without access.

## 2. Acceptance criterion

Scenario from the task: a pull request that reduces the Mutation Score Indicator (MSI) below 80% on PricingEngine, LedgerService or DisbursementService must fail CI and block the merge.

| Part | Status | Note |
|---|---|---|
| CI fails | Met (probe B1, LedgerService) | PricingEngine and DisbursementService were not probed separately. `scripts/MsiCheck.java` applies the same rule to all three. |
| Merge is blocked | **Not met** | No required status checks are enforced. See section 6. |

## 3. Method

1. A throwaway branch `gate/<probe>` was created from `origin/main` for each probe.
2. Each branch held one deliberate fault.
3. A pull request into `main`, titled `DO NOT MERGE: gate probe <probe>`, ran the CI workflow.
4. The pull request was closed without merging and the branch deleted.

| Repository | Base commit (`main`) | Workflow |
|---|---|---|
| Backend | `0b40bf6` | `backend-ci` |
| Frontend | `1d2daeb` | `frontend-ci` |

## 4. Results

### 4.1 Backend

| ID | Probe | Deliberate fault | Intended failing check | Observed | PR number | Screenshot |
|---|---|---|---|---|---|---|
| B1 | `mutation` | Removed `LedgerServiceTest`, `LedgerArithmeticTest`, `LedgerArithmeticPropertyTest`, `LedgerDecreasePropertyTest` and `LedgerServiceStatefulPropertyTest` from the PIT `targetTests` in `pom.xml` | `mutation` | Failed | _fill_ | `B1-mutation.png` |
| B2 | `tests` | Added `CiGateProbeTest`, which always fails | `tests-and-crap` | Failed | _fill_ | `B2-tests.png` |
| B3 | `archunit` | Added `pricing.CiGateProbe`, which depends on `LedgerService` (forbidden by `PricingPackageRulesTest`) | `tests-and-crap` | Failed | _fill_ | `B3-archunit.png` |
| B4 | `lint` | Added a wildcard import (Checkstyle `AvoidStarImport`) | `lint` | Failed | _fill_ | `B4-lint.png` |

MSI values from probe B1 (copy from the "MSI above 80%" step log):

| Scope | Detected / total | MSI | Result |
|---|---|---|---|
| `ledger.LedgerService` | _fill_ | _fill_ | _fill_ |
| `ledger` (package) | _fill_ | _fill_ | _fill_ |

PIT also has an overall threshold of 81 in `pom.xml`, which can fail the job on its own. The per-class result from `MsiCheck` is what shows that the LedgerService gate works.

### 4.2 Frontend

| ID | Probe | Deliberate fault | Intended failing check (step) | Observed | PR number | Screenshot |
|---|---|---|---|---|---|---|
| F1 | `lint` | Unused variable in `src/ciGateProbe.ts` | `build-and-test` (lint) | Failed | _fill_ | `F1-lint.png` |
| F2 | `test` | Failing test `src/ciGateProbe.test.ts` | `build-and-test` (test) | Failed | _fill_ | `F2-test.png` |
| F3 | `build` | TypeScript type error in `src/ciGateProbe.ts` | `build-and-test` (build) | Failed | _fill_ | `F3-build.png` |
| F4 | `audit` | Added `lodash` 4.17.15 | `dependency-audit / audit` | Failed | _fill_ | `F4-audit.png` |

The status of the other checks on each pull request is not recorded here.

Store screenshots in `docs/testing/evidence/ci-gates/` in the backend repository, using the file names above.

## 5. Earlier failures on real findings

These were not staged. They show the dependency gates reacting to real vulnerabilities.

| Repository | Gate | Finding | Resolution |
|---|---|---|---|
| Backend | `dependency-scan` (fails at CVSS 7.0 or higher) | Tomcat and Connector/J CVEs | Patched in commit `ee62fa9`, merged by PR #3 (`5573689`) |
| Backend | `dependency-scan` | `spring-boot-devtools` matched CVE-2022-31691 | Suppressed with a reason, owner approval and expiry 2027-05-31 (exception process, ADR-0020 D6) |
| Frontend | `npm audit --audit-level=high` | High findings in `vite`, `undici` and `zod` | Lockfile updated in commit `bef9da3` |

## 6. Limits

- **Merge blocking is not enforced.** ADR-0020 records that required checks on a Free organization work only for public repositories. Open decision: upgrade the organization plan, move the repositories to a Pro personal account, make them public, or accept this as a documented limitation.
- The CRAP step (`scripts/CrapCheck.java`) had no separate probe.
- The frontend `check:dist` and web image smoke test steps had no separate probe.
- The backend dependency gate had no staged probe; section 5 is its evidence.
- Deployment is not covered by this record.
- GitHub keeps the CI artifacts for 7 days. Download the B1 `pit-report` artifact by 2026-12-07.
