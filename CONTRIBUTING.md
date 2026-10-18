# Contributing

Solo-developer workflow.

- Work is tracked on a Kanban board with a WIP limit of 1.
- Ship small, finished increments.
- Use Conventional Commits: `feat`, `fix`, `chore`, `docs`, `test`, `refactor`.
- `main` is always buildable.
- No secrets in commits; secrets come from environment variables only.
- Every feature comes with tests.
- Pricing engine gate (MSI > 80%, `docs/knowledge_base.md` 6b): `./mvnw -Pmutation test-compile org.pitest:pitest-maven:mutationCoverage`. Keep every pricing method at CRAP <= 5 (6a); JaCoCo's XML is in `target/site/jacoco/` after `./mvnw test`.
- Business rules live in `docs/knowledge_base.md` and `docs/SRS.md`. Change them there first, then the code.
