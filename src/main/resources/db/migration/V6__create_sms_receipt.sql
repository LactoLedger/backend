-- V6: Create the sms_receipt table.
-- SRS: Appendix B.7 (SMS_Receipt); SRS Invariant 3 (exactly one SMS Receipt per Milk Intake Record);
--      REQ-FUNC-FARMCC.7; REQ-NF-SCAL-6.2.
-- Open TBDs touched: none.
-- Depends on: V3 (milk_intake_record).
-- Applied migrations are never edited; fix mistakes with a new V8+ migration.

CREATE TABLE sms_receipt (
    sms_receipt_id             VARCHAR(36)    NOT NULL,
    intake_id                  VARCHAR(36)    NOT NULL,
    farmer_mobile_number       VARCHAR(20)    NOT NULL,
    volume_liters              DECIMAL(10, 2) NOT NULL,
    lr_clr                     DECIMAL(6, 2)  NOT NULL,
    fat_percent                DECIMAL(5, 2)  NOT NULL,
    snf_percent                DECIMAL(5, 2)  NOT NULL,
    accumulated_ledger_balance DECIMAL(15, 2) NOT NULL,
    delivery_timestamp         DATETIME       NOT NULL,
    PRIMARY KEY (sms_receipt_id),
    -- Enforces SRS Invariant 3 at schema level; defined only here (no column-level UNIQUE) and also serves the FK.
    UNIQUE INDEX idx_sms_receipt_intake (intake_id),
    CONSTRAINT fk_sms_receipt_intake_id FOREIGN KEY (intake_id) REFERENCES milk_intake_record (intake_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- Rollback (manual, never executed by Flyway):
-- DROP TABLE sms_receipt;
