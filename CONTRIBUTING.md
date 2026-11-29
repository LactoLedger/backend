# Contributing

Solo-developer workflow.

- Work is tracked on a Kanban board with a WIP limit of 1.
- Ship small, finished increments.
- Use Conventional Commits: `feat`, `fix`, `chore`, `docs`, `test`, `refactor`.
- `main` is always buildable.
- No secrets in commits; secrets come from environment variables only.
- Every feature comes with tests.
- Both CI checks (`tests-and-crap`, `mutation`) must pass before merge to `main`. Run the same three commands locally: `./mvnw test`, `java scripts/CrapCheck.java target/site/jacoco/jacoco.xml`, `./mvnw -Pmutation test-compile org.pitest:pitest-maven:mutationCoverage` then `java scripts/MsiCheck.java target/pit-reports/mutations.xml`. Keep CRAP <= 5 and MSI > 80%.
- Business rules live in `docs/knowledge_base.md` and `docs/SRS.md`. Change them there first, then the code.
