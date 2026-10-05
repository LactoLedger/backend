-- V9: Create the aggregator_management_official table (identity of Aggregator Management).
-- SRS: Appendix B.10 (Aggregator_Management_Official); REQ-FUNC-AUTH.4, REQ-NF-SCAL-6.2.
-- Decision: docs/adr/0002-auth-decisions.md (D3).
-- Open TBDs touched (flagged, NOT resolved): TBD-18 (how these identities are provisioned is unspecified).
-- Depends on: none (no foreign keys; Aggregator Management is cross-center by definition).
-- Applied migrations are never edited; fix mistakes with a new migration.

CREATE TABLE aggregator_management_official (
    official_id      VARCHAR(36)  NOT NULL,
    username         VARCHAR(50)  NOT NULL,
    credentials_hash VARCHAR(255) NOT NULL,
    created_at       DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at       DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (official_id),
    UNIQUE INDEX idx_aggregator_official_username (username)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- Rollback (manual, never executed by Flyway):
-- DROP TABLE aggregator_management_official;
