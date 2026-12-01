-- V23: Create the disbursement_idempotency_key table (the key store of POST /api/v1/disbursements).
-- SRS: Appendix B.13 (Disbursement_Idempotency_Key); REQ-NF-RELY-5.2, Invariant 4; SRS 4.3.4 (POST /api/v1/disbursements).
-- Decision: docs/adr/0022-disbursement-idempotency.md (same contract as docs/adr/0019-intake-idempotency.md).
-- Open TBDs touched (flagged, NOT resolved): TBD-24 (key retention: nothing is purged), TBD-32 (implemented as an assumption).
-- Depends on: V1 (collection_center), V4 (disbursement).
-- A key is scoped to a Collection Center: the primary key is (collection_center_id, idempotency_key).
-- request_hash is the SHA-256 (hex) of the canonical request values. It holds no personal data and cannot be
--      reversed to a Farmer or an amount.
-- disbursement_id is NULL only inside the transaction that claims the key: the key is claimed BEFORE the Disbursement
--      exists and is filled in by the same transaction. After commit it is never NULL. UNIQUE allows many NULLs in
--      MySQL, so it still means "one key per Disbursement".
-- The foreign key to disbursement cascades on delete: the application never deletes a Disbursement, so this only keeps
--      test cleanup unchanged.
-- Backfill risk: none, the table is new. Existing Disbursements simply have no key.
-- Applied migrations are never edited; fix mistakes with a new migration.

CREATE TABLE disbursement_idempotency_key (
    collection_center_id VARCHAR(36) NOT NULL,
    idempotency_key      CHAR(36)    NOT NULL,
    request_hash         CHAR(64)    NOT NULL,
    disbursement_id      VARCHAR(36) NULL,
    created_at           DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (collection_center_id, idempotency_key),
    UNIQUE INDEX uq_disbursement_idempotency (disbursement_id),
    CONSTRAINT fk_disb_idempotency_collection_center_id FOREIGN KEY (collection_center_id)
        REFERENCES collection_center (collection_center_id),
    CONSTRAINT fk_disb_idempotency_disbursement_id FOREIGN KEY (disbursement_id)
        REFERENCES disbursement (disbursement_id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci;

-- Rollback (manual, never executed by Flyway):
-- DROP TABLE disbursement_idempotency_key;
-- Effect: replay protection is lost (a retry can create a duplicate Disbursement again, TBD-32). No Disbursement,
-- Ledger entry or balance is touched, because the table only points at Disbursements.
