-- V4: Create the disbursement table (before ledger_entry, which references it).
-- SRS: Appendix B.6 (Disbursement); REQ-FUNC-DISB.3 (Proof of Payment), REQ-FUNC-DISB.6, REQ-FUNC-DISB.10,
--      REQ-FUNC-DISB.11, Rule 5, Rule 7; REQ-NF-SCAL-6.2.
-- Open TBDs touched: none.
-- Depends on: V1 (farmer), V2 (collection_center_staff).
-- Implicit index: initiating_staff_id has no Appendix B index, so InnoDB creates one named after its FK.
-- Applied migrations are never edited; fix mistakes with a new V8+ migration.

CREATE TABLE disbursement (
    disbursement_id                 VARCHAR(36)                                                       NOT NULL,
    farmer_id                       VARCHAR(36)                                                       NOT NULL,
    initiating_staff_id             VARCHAR(36)                                                       NOT NULL,
    method                          ENUM ('BANK', 'CASH')                                             NOT NULL,
    amount                          DECIMAL(15, 2)                                                    NOT NULL,
    disbursement_date               DATE                                                              NOT NULL,
    frequency_context               ENUM ('WEEKLY', 'MONTHLY')                                        NOT NULL,
    status                          ENUM ('INITIATED', 'PROOF_UPLOADED', 'CONFIRMED', 'DISPUTED', 'FLAGGED')
                                                                                                      NOT NULL DEFAULT 'INITIATED',
    proof_of_payment_file_ref       VARCHAR(255)                                                      NULL,
    dispute_reason                  VARCHAR(500)                                                      NULL,
    -- Self-referencing FK: set only on a Reversal Disbursement (Rule 7, SRS Invariant 7).
    reversal_of_disbursement_id     VARCHAR(36)                                                       NULL,
    reversal_justification_file_ref VARCHAR(255)                                                      NULL,
    created_at                      DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at                      DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (disbursement_id),
    INDEX idx_disbursement_farmer (farmer_id),
    INDEX idx_disbursement_status (status),
    INDEX idx_disbursement_reversal (reversal_of_disbursement_id),
    CONSTRAINT fk_disbursement_farmer_id FOREIGN KEY (farmer_id) REFERENCES farmer (farmer_id),
    CONSTRAINT fk_disbursement_initiating_staff_id FOREIGN KEY (initiating_staff_id)
        REFERENCES collection_center_staff (staff_id),
    CONSTRAINT fk_disbursement_reversal_of_disbursement_id FOREIGN KEY (reversal_of_disbursement_id)
        REFERENCES disbursement (disbursement_id),
    CONSTRAINT chk_disbursement_amount CHECK (amount > 0)
    -- Application layer, not SQL: a CONFIRMED Disbursement's core fields (farmer_id, amount, method,
    -- disbursement_date) are never updated in place (SRS Invariant 8), enforced in the Disbursement-lifecycle service.
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- Rollback (manual, never executed by Flyway; drop ledger_entry (V5) first):
-- DROP TABLE disbursement;
