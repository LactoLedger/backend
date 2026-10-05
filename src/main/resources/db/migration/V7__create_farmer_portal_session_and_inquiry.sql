-- V7: Create the farmer_portal_session and inquiry tables.
-- SRS: Appendix B.8 (Farmer_Portal_Session), B.9 (Inquiry); REQ-FUNC-PORTAL.1, REQ-FUNC-PORTAL.6, SRS Invariant 6;
--      REQ-NF-SCAL-6.2.
-- Open TBDs touched (flagged, NOT resolved): TBD-06 (expires_at), TBD-17 (inquiry.status).
-- Depends on: V1 (farmer, collection_center).
-- Applied migrations are never edited; fix mistakes with a new V8+ migration.

CREATE TABLE farmer_portal_session (
    session_id    VARCHAR(36)  NOT NULL,
    -- Only valid for Farmers with phone_type = 'SMARTPHONE' (REQ-FUNC-PORTAL.1), enforced at the application layer.
    farmer_id     VARCHAR(36)  NOT NULL,
    session_token VARCHAR(500) NOT NULL,
    created_at    DATETIME DEFAULT CURRENT_TIMESTAMP,
    -- TBD-06 (SRS Appendix G): the exact session expiry duration is unspecified (see also the JWT-expiry TBD in
    -- REQ-FUNC-AUTH.1).
    expires_at    DATETIME     NOT NULL,
    PRIMARY KEY (session_id),
    INDEX idx_portal_session_farmer (farmer_id),
    CONSTRAINT fk_farmer_portal_session_farmer_id FOREIGN KEY (farmer_id) REFERENCES farmer (farmer_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

CREATE TABLE inquiry (
    inquiry_id           VARCHAR(36) NOT NULL,
    farmer_id            VARCHAR(36) NOT NULL,
    -- Inherited from the submitting Farmer's registered Collection Center, never client-supplied (REQ-FUNC-PORTAL.6).
    collection_center_id VARCHAR(36) NOT NULL,
    inquiry_text         TEXT        NOT NULL,
    submission_timestamp DATETIME    NOT NULL,
    -- TBD-17 (SRS Appendix G): the status value set is not enumerated, so this stays VARCHAR(50) as specified in
    -- B.9. No ENUM is guessed; an ENUM replaces it only once the values are confirmed.
    status               VARCHAR(50) NOT NULL,
    reply_text           TEXT        NULL,
    reply_timestamp      DATETIME    NULL,
    PRIMARY KEY (inquiry_id),
    -- Supports data-access-layer isolation: every Admin Inquiry query filters on this column (SRS Invariant 6,
    -- REQ-FUNC-PORTAL.6).
    INDEX idx_inquiry_collection_center (collection_center_id),
    INDEX idx_inquiry_farmer (farmer_id),
    CONSTRAINT fk_inquiry_farmer_id FOREIGN KEY (farmer_id) REFERENCES farmer (farmer_id),
    CONSTRAINT fk_inquiry_collection_center_id FOREIGN KEY (collection_center_id)
        REFERENCES collection_center (collection_center_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- Rollback (manual, never executed by Flyway):
-- DROP TABLE inquiry;
-- DROP TABLE farmer_portal_session;
