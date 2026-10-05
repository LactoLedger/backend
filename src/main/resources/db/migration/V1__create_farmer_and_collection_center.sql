-- V1: Create the farmer and collection_center tables.
-- SRS: Appendix B.1 (Farmer), B.2 (Collection_Center); REQ-NF-SCAL-6.2 (3NF), REQ-FUNC-FARMCC.1/.2/.3/.7,
--      REQ-FUNC-AUTH.2, REQ-FUNC-LEDGER.5 (ledger_balance is written only by the Ledger-mutation module).
-- Open TBDs touched (flagged, NOT resolved): TBD-16 (farmer.bank_account_number).
-- Naming: table names are lowercase snake_case; column names are exactly as in Appendix B (see ADR-0001).
-- Applied migrations are never edited; fix mistakes with a new V8+ migration.

CREATE TABLE farmer (
    farmer_id                  VARCHAR(36)                          NOT NULL,
    mobile_number              VARCHAR(20)                          NOT NULL,
    phone_type                 ENUM ('FEATURE_PHONE', 'SMARTPHONE') NOT NULL,
    consent_signature_captured BOOLEAN                              NOT NULL DEFAULT FALSE,
    consent_timestamp          DATETIME                             NULL,
    ledger_balance             DECIMAL(15, 2)                       NOT NULL DEFAULT 0.00,
    bank_name                  VARCHAR(100)                         NULL,
    -- TBD-16 (SRS Appendix G): exact length, format validation and encryption mechanism (application layer vs
    -- database-column encryption, Constraint 4 AES-256 at rest) are unspecified. Kept as VARCHAR(50) per B.1.
    bank_account_number        VARCHAR(50)                          NULL,
    bank_account_holder_name   VARCHAR(100)                         NULL,
    contact_details            VARCHAR(255)                         NULL,
    portal_credentials_hash    VARCHAR(255)                         NULL,
    created_at                 DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at                 DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (farmer_id),
    -- Uniqueness of mobile_number is defined only by this named unique index (no column-level UNIQUE).
    UNIQUE INDEX idx_farmer_mobile_number (mobile_number),
    CONSTRAINT chk_farmer_ledger_balance CHECK (ledger_balance >= 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE collection_center (
    collection_center_id VARCHAR(36)  NOT NULL,
    name                 VARCHAR(150) NOT NULL,
    region               VARCHAR(100) NOT NULL,
    created_at           DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at           DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (collection_center_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- Rollback (manual, never executed by Flyway):
-- DROP TABLE collection_center;
-- DROP TABLE farmer;
