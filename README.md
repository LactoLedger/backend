# LactoLedger (backend)

LactoLedger is a ledger and payment-tracking platform for dairy collection centres and their farmers. This repository holds the Spring Boot backend, organised as modules under `lk.lactoledger` (auth, farmer, collectioncenter, intake, pricing, ledger, disbursement, notification, portal, inquiry, pdpa, common).

Final-year academic project, ESOFT Metro Campus / London Metropolitan University.

## Prerequisites

- JDK 21
- No global Maven needed (use the bundled `./mvnw`)

## Run locally

The values below are placeholders, not real secrets.

```sh
CORS_ORIGIN=http://localhost:5173 JWT_SECRET=dummy ./mvnw spring-boot:run
```

On Windows PowerShell, set the variables first (`$env:CORS_ORIGIN="http://localhost:5173"`), then run `./mvnw spring-boot:run`. See `.env.example` for all keys.

Health check: `GET http://localhost:8080/api/v1/health`

## Docs

See [`docs/`](docs/).
