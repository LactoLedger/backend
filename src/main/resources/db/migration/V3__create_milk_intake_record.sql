-- V3: Create the milk_intake_record table.
-- SRS: Appendix B.4 (Milk_Intake_Record); REQ-NF-SCAL-6.2, REQ-FUNC-PRICE.2 (LR/CLR ambiguity).
-- Open TBDs touched (flagged, NOT resolved): TBD-01 (lr_clr).
-- Indexes: composite-only per ADR-0001 decision 1. The B.4 column table says "INDEX (B-Tree)" for
--          intake_timestamp, but the B.4 Indexes list takes precedence: no standalone index on intake_timestamp.
-- Depends on: V1 (farmer, collection_center).
-- Applied migrations are never edited; fix mistakes with a new V8+ migration.

CREATE TABLE milk_intake_record (
    intake_id            VARCHAR(36)    NOT NULL,
    farmer_id            VARCHAR(36)    NOT NULL,
    collection_center_id VARCHAR(36)    NOT NULL,
    volume_liters        DECIMAL(10, 2) NOT NULL,
    -- TBD-01 (SRS Appendix G): whether this is the raw Lactometer Reading (LR) or the Corrected Lactometer
    -- Reading (CLR) is unresolved (Rule 2b, REQ-FUNC-PRICE.2).
    lr_clr               DECIMAL(6, 2)  NOT NULL,
    fat_percent          DECIMAL(5, 2)  NOT NULL,
    snf_percent          DECIMAL(5, 2)  NOT NULL,
    nf_value             DECIMAL(8, 4)  NOT NULL,
    payout_amount        DECIMAL(15, 2) NOT NULL,
    intake_timestamp     DATETIME       NOT NULL,
    PRIMARY KEY (intake_id),
    INDEX idx_intake_farmer (farmer_id),
    -- Also serves the collection_center_id foreign key (leftmost column) and the "morning rush" query pattern.
    INDEX idx_intake_center_timestamp (collection_center_id, intake_timestamp),
    CONSTRAINT fk_milk_intake_record_farmer_id FOREIGN KEY (farmer_id) REFERENCES farmer (farmer_id),
    CONSTRAINT fk_milk_intake_record_collection_center_id FOREIGN KEY (collection_center_id)
        REFERENCES collection_center (collection_center_id),
    CONSTRAINT chk_milk_intake_record_volume_liters CHECK (volume_liters > 0),
    CONSTRAINT chk_milk_intake_record_fat_percent CHECK (fat_percent >= 0 AND fat_percent <= 100)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- Rollback (manual, never executed by Flyway):
-- DROP TABLE milk_intake_record;
