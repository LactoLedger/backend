-- V19: Create the data_subject_request table (the 21-day access and erasure request log).
-- SRS: Appendix B.11 (Data_Subject_Request); REQ-FUNC-PDPA.3, REQ-NF-SEC-3.6, Constraint 3.
-- Decision: docs/adr/0015-pdpa-compliance-and-data-subject-rights.md (D5, D13 to D18).
-- Open TBDs touched (flagged, NOT resolved): TBD-33 (erasure versus retention), TBD-37.
-- Depends on: V1 (farmer), V2 and V8 (collection_center_staff).
-- No collection_center_id column: the Collection Center is reached through the Farmer (ADR-0015 D5). "Overdue" is
--      derived (OPEN and due_at in the past), never stored. At most one OPEN request per Farmer per type is enforced
--      by the service inside the create transaction (MySQL has no partial unique index).
-- Backfill risk: none, the table is new.
-- Applied migrations are never edited; fix mistakes with a new migration.

CREATE TABLE data_subject_request (
    request_id           VARCHAR(36)                  NOT NULL,
    farmer_id            VARCHAR(36)                  NOT NULL,
    request_type         ENUM ('ACCESS', 'ERASURE')   NOT NULL,
    status               ENUM ('OPEN', 'FULFILLED')   NOT NULL,
    received_at          DATETIME                     NOT NULL,
    due_at               DATETIME                     NOT NULL,
    resolved_at          DATETIME                     NULL,
    logged_by_staff_id   VARCHAR(36)                  NOT NULL,
    resolved_by_staff_id VARCHAR(36)                  NULL,
    created_at           DATETIME DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (request_id),
    INDEX idx_dsr_status_due (status, due_at),
    INDEX idx_dsr_farmer (farmer_id),
    CONSTRAINT fk_dsr_farmer_id FOREIGN KEY (farmer_id) REFERENCES farmer (farmer_id),
    CONSTRAINT fk_dsr_logged_by_staff_id FOREIGN KEY (logged_by_staff_id)
        REFERENCES collection_center_staff (staff_id),
    CONSTRAINT fk_dsr_resolved_by_staff_id FOREIGN KEY (resolved_by_staff_id)
        REFERENCES collection_center_staff (staff_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- Rollback (manual, never executed by Flyway):
-- DROP TABLE data_subject_request;
