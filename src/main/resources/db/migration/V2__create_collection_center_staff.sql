-- V2: Create the collection_center_staff table.
-- SRS: Appendix B.3 (Collection_Center_Staff); REQ-FUNC-AUTH.1 (hashed credentials), REQ-FUNC-AUTH.6,
--      REQ-FUNC-FARMCC.6 (single affiliation).
-- Open TBDs touched (flagged, NOT resolved): TBD-07 (role), TBD-08 (single Collection Center affiliation).
-- Depends on: V1 (collection_center).
-- Applied migrations are never edited; fix mistakes with a new V8+ migration.

CREATE TABLE collection_center_staff (
    staff_id             VARCHAR(36)             NOT NULL,
    -- TBD-08 (SRS Appendix G): one Collection Center per account is an adopted default (REQ-FUNC-FARMCC.6);
    -- multi-center affiliation is unresolved.
    collection_center_id VARCHAR(36)             NOT NULL,
    -- TBD-07 (SRS Appendix G): which actions are Admin-only vs Staff-permitted is unresolved (REQ-FUNC-AUTH.6).
    role                 ENUM ('STAFF', 'ADMIN') NOT NULL,
    credentials_hash     VARCHAR(255)            NOT NULL,
    created_at           DATETIME DEFAULT CURRENT_TIMESTAMP,
    updated_at           DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (staff_id),
    INDEX idx_staff_collection_center (collection_center_id),
    CONSTRAINT fk_collection_center_staff_collection_center_id FOREIGN KEY (collection_center_id)
        REFERENCES collection_center (collection_center_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- Rollback (manual, never executed by Flyway):
-- DROP TABLE collection_center_staff;
