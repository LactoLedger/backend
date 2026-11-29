# Contributing

Solo-developer workflow.

- Work is tracked on a Kanban board with a WIP limit of 1.
- Ship small, finished increments.
- Use Conventional Commits: `feat`, `fix`, `chore`, `docs`, `test`, `refactor`.
- `main` is always buildable.
- No secrets in commits; secrets come from environment variables only.
- Every feature comes with tests.
- The `backend-ci` workflow has four blocking checks: `tests-and-crap`, `mutation`, `lint` and `dependency-scan`. All must pass before merge to `main`. A fifth job, `publish-image`, runs only on `main` after the four pass. Run the same checks locally:
  - `./mvnw clean verify`, then `java scripts/CrapCheck.java target/site/jacoco/jacoco.xml`
  - `./mvnw -Pmutation test-compile org.pitest:pitest-maven:mutationCoverage`, then `java scripts/MsiCheck.java target/pit-reports/mutations.xml`
  - `./mvnw checkstyle:check` (lint)
  - `./mvnw -Pdependency-scan dependency-check:check` (dependency scan; slow without `NVD_API_KEY` in your environment)
  - Keep CRAP <= 5 and MSI > 80%.
- `NVD_API_KEY` is an optional repository secret. Add it under both Actions secrets and Dependabot secrets. Without it the scan still runs but is slow.
- The scan fails at CVSS 7.0 or higher. To accept a finding, upgrade first. If that is not possible, add a suppression to `config/dependency-check/suppressions.xml` with a reason and an expiry date. The owner approves it in the pull request. See [ADR-0020](docs/adr/0020-ci-pipeline-dependency-scan-and-image.md).
- Business rules live in `docs/knowledge_base.md` and `docs/SRS.md`. Change them there first, then the code.
