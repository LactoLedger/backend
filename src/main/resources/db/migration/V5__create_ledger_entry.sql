-- V5: Create the ledger_entry table (append-only Ledger history underlying farmer.ledger_balance).
-- SRS: Appendix B.5 (Ledger_Entry); REQ-FUNC-LEDGER.5, REQ-FUNC-LEDGER.7, SRS Invariants 2, 4, 5; REQ-NF-SCAL-6.2.
-- Open TBDs touched: none.
-- Depends on: V1 (farmer), V3 (milk_intake_record), V4 (disbursement).
-- Indexes: composite-only per ADR-0001 decision 1. The B.5 column table says "INDEX (B-Tree)" for created_at, but
--          the B.5 Indexes list takes precedence: no standalone index on created_at.
-- Implicit indexes: source_intake_id and source_disbursement_id have no Appendix B index, so InnoDB creates
--          indexes named after their FKs.
-- Applied migrations are never edited; fix mistakes with a new V8+ migration.

CREATE TABLE ledger_entry (
    ledger_entry_id        VARCHAR(36)                                       NOT NULL,
    farmer_id              VARCHAR(36)                                       NOT NULL,
    event_type             ENUM ('INTAKE_INCREASE', 'DISBURSEMENT_DECREASE') NOT NULL,
    amount                 DECIMAL(15, 2)                                    NOT NULL,
    source_intake_id       VARCHAR(36)                                       NULL,
    source_disbursement_id VARCHAR(36)                                       NULL,
    resulting_balance      DECIMAL(15, 2)                                    NOT NULL,
    created_at             DATETIME                                          NOT NULL,
    PRIMARY KEY (ledger_entry_id),
    -- Also serves the farmer_id foreign key (leftmost column) and balance-history replay (REQ-FUNC-LEDGER.7).
    INDEX idx_ledger_farmer_created (farmer_id, created_at),
    CONSTRAINT fk_ledger_entry_farmer_id FOREIGN KEY (farmer_id) REFERENCES farmer (farmer_id),
    CONSTRAINT fk_ledger_entry_source_intake_id FOREIGN KEY (source_intake_id)
        REFERENCES milk_intake_record (intake_id),
    CONSTRAINT fk_ledger_entry_source_disbursement_id FOREIGN KEY (source_disbursement_id)
        REFERENCES disbursement (disbursement_id),
    CONSTRAINT chk_ledger_entry_resulting_balance CHECK (resulting_balance >= 0)
    -- Application layer, not SQL (B.5, REQ-FUNC-LEDGER.5): exactly one of source_intake_id / source_disbursement_id
    -- must be non-NULL and must match event_type; the sign of amount must match event_type. These are enforced in
    -- the single Ledger-mutation module. No such CHECK constraints exist here, by design (Appendix B).
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- Rollback (manual, never executed by Flyway):
-- DROP TABLE ledger_entry;
