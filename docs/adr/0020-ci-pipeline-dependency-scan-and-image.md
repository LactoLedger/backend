# ADR-0020: CI pipeline, lint, dependency scan and container image

- **Status:** Accepted. The pipeline and the image are unproven until the first GitHub run.
- **Date:** 2026-11-29
- **Owner:** Y.G.P.C. Thilakarathna (project owner, sole decision-maker)
- **Amends:** ADR-0018 (workflow name and path, job list, limits).

## Context

- ADR-0018 gave two blocking jobs. It left lint, dependency scanning and a deployable image for later.
- Hosting changed to one Azure Linux VM running Docker Compose (infra repo ADR-001, ADR-002). The backend now needs an image.

## Decisions

1. **One workflow, `backend-ci`** (`.github/workflows/backend-ci.yml`; it replaces `quality-gates.yml`). Triggers are unchanged: pull request to `main`, push to `main`, manual run. Token is read-only, `persist-credentials: false`, Temurin 21, actions pinned to major tags. The concurrency group is `backend-ci-<ref>`; a running job is cancelled only for pull requests.
2. **Five jobs.** Four blocking gates: `tests-and-crap`, `mutation`, `lint`, `dependency-scan`. One publisher: `publish-image`. The gates have no `needs`, no job-level `if` and no path filter (ADR-0018 D1).
3. **`tests-and-crap`** now runs `./mvnw clean verify`. ArchUnit and the package-rule tests run under surefire in this job, so there is no second ArchUnit step.
4. **`lint`** runs `./mvnw checkstyle:check`. Checkstyle was chosen over Spotless so that no formatter rewrites the existing code. The rules are a small correctness set (no formatting rules) in `config/checkstyle/checkstyle.xml`. `UnusedImports` was left out because `EncryptedFileProofStorage` has an unused import and this change does not edit Java; add the rule back after that import is removed.
5. **`dependency-scan`** is a reusable workflow (`dependency-scan.yml`) called by `backend-ci`. It also runs weekly and on manual dispatch. It uses OWASP Dependency-Check (Maven profile `dependency-scan`) and fails the build at **CVSS 7.0 or higher**. The OSS Index analyzer is off. Test scope is skipped: test-only libraries are not shipped. The NVD data cache is restored before the scan and saved afterwards, even when the scan fails. The key `NVD_API_KEY` is optional; an empty key is never sent. Reports (HTML and JSON) are kept 7 days.
6. **Exception process.** A finding at 7.0 or higher is fixed by upgrading. If that is not possible, add a suppression to `config/dependency-check/suppressions.xml` with a reason and an expiry date (`until`). The owner approves it in the pull request. An expired suppression stops applying, so the scan fails again.
7. **`publish-image`** needs all four gates. It runs only on `refs/heads/main`, never for a pull request, and only this job has `packages: write`. It builds `linux/amd64` and pushes `ghcr.io/<lowercase repository owner>/lactoledger-backend:<full commit SHA>`. There is no `latest` tag. The image carries the OCI `source` label. Login uses `GITHUB_TOKEN`.
8. **Image contract** (infrastructure relies on it; do not change without telling the infra repo): non-root UID/GID 10001; `WORKDIR /app`; `/app/proofs` owned by 10001, to be a persistent mount; port 8080; `HEALTHCHECK` with `curl` on `http://localhost:${SERVER_PORT:-8080}/api/v1/health`; exec-form entrypoint; no heap flags, no secrets and no secret defaults in the image. Multi-stage build with Spring Boot layered extraction (`java -Djarmode=tools -jar application.jar extract --layers`). Tests are not compiled or run in the image build; CI does that.
9. **Dependabot** (`.github/dependabot.yml`): Maven, GitHub Actions and Docker, monthly, minor and patch grouped, at most 3 open pull requests each. The `NVD_API_KEY` secret must also be added to the Dependabot secrets, or Dependabot pull requests scan without a key.

## Limits

- Unproven until the first GitHub run: the workflows, the Docker build, the health check and the profile that adds the NVD key.
- Branch protection (required checks) on a Free organization works only for public repositories. Until then the four gate names are a convention, not an enforced rule.
- The first scan without a warm NVD cache is slow; the 60-minute timeout is a guess.
- Deploy is not covered. The pipeline stops at a pushed image.
- `latest` is absent on purpose: infrastructure must pin the SHA.

## Evidence map

| Evidence | Where |
|---|---|
| Workflows | `.github/workflows/backend-ci.yml`, `.github/workflows/dependency-scan.yml` |
| Lint rules | `config/checkstyle/checkstyle.xml` |
| Scan profile and suppressions | `pom.xml` (profile `dependency-scan`), `config/dependency-check/suppressions.xml` |
| Image | `Dockerfile`, `.dockerignore` |
