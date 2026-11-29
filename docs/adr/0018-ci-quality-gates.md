# ADR-0018: CI quality gates (blocking)

- **Status:** Accepted. Amended by ADR-0020. The workflow is unproven until its first run on GitHub.
- **Date:** 2026-11-29
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)
- **Supersedes:** the "no CI pipeline" part of ADR-0008 D9.

## Context

- ADR-0008 D9 recorded that the project has no CI pipeline.
- A stale test double (`lockFarmer`, commit 8006f97) went unnoticed until a later manual run. Nothing ran the full suite on every change.

## Decisions

1. **Two parallel blocking jobs**, `tests-and-crap` and `mutation`, in `.github/workflows/backend-ci.yml` (formerly `quality-gates.yml`), on pull requests to `main`, pushes to `main` and manual dispatch. There is no `needs`, no job-level `if` and no path filter: a skipped required job counts as success, and a path-filtered workflow leaves the required check pending.
2. **`tests-and-crap`** runs all JUnit and jqwik tests (Testcontainers MySQL 8.4), then CRAP <= 5 for all of `lk/lactoledger` (`scripts/CrapCheck.java`).
3. **`mutation`** runs PIT with threshold 81 (set in `pom.xml`), then `scripts/MsiCheck.java` requires MSI strictly above 80% for every gated class and package. The aggregate threshold alone can hide a weak class.
4. The explicit PIT class list is kept (ADR-0012 D4).
5. **Supply chain:** read-only token (`contents: read`), no secrets, `persist-credentials: false`. Official actions are pinned to major tags, not commit SHAs. Trade-off: tags receive fixes automatically but can move; SHA pinning is stricter but needs manual bumps.
6. **Timeouts** are 30 minutes per job.
7. **jqwik seeds stay random.** To reproduce a failure, rerun with the seed printed in the log.

## Limits

- Linux runs the POSIX permission test that is skipped on Windows, so test counts can differ slightly.
- The workflow is unproven until its first run on GitHub.
- Blocking needs branch protection with the checks required, set by hand.
- Frontend CI and deploy are not covered. Lint, dependency scanning and the image are in ADR-0020.

## Evidence map

| Evidence | Where |
|---|---|
| INV-01..09 properties | `docs/testing/invariant-coverage.md` |
| Shape-only tests (TBD-01/02/04 stay open) | `PricingShapeOnlyPropertyTest` |
| MSI and accepted equivalent mutants | `docs/testing/quality-gates-report.md` |
| CI | `.github/workflows/backend-ci.yml` |
