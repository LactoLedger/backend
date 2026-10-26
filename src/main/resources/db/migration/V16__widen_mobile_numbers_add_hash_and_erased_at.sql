-- V16: Make room for the encrypted mobile number, add its blind-index hash column and the erasure marker.
-- SRS: Appendix B.1 (Farmer, `mobile_number`, `mobile_number_hash`, `erased_at`), B.7 (SMS_Receipt, `farmer_mobile_number`);
--      REQ-FUNC-PDPA.4, REQ-NF-SEC-3.1, Constraint 4 (AES-256 at rest).
-- Decision: docs/adr/0015-pdpa-compliance-and-data-subject-rights.md (D1, D3, D9).
-- Open TBDs touched (flagged, NOT resolved): TBD-16 (key rotation), TBD-37.
-- Depends on: V1 (farmer), V6 (sms_receipt). Followed by V17 (Java: encrypts the existing numbers and fills the hash)
--      and V18 (hash NOT NULL, unique index on the hash, old unique index dropped).
-- idx_farmer_mobile_number is kept for now: it still enforces uniqueness until V18.
-- Backfill risk: none in this file. The widened columns still hold plaintext until V17 runs. The pilot database is
--      empty (ADR-0001), so the risk is mainly in developer databases: back up first.
-- Applied migrations are never edited; fix mistakes with a new migration.

ALTER TABLE farmer
    MODIFY COLUMN mobile_number VARCHAR(255) NOT NULL,
    ADD COLUMN mobile_number_hash CHAR(64) NULL AFTER mobile_number,
    ADD COLUMN erased_at DATETIME NULL AFTER portal_credentials_hash;

ALTER TABLE sms_receipt
    MODIFY COLUMN farmer_mobile_number VARCHAR(255) NOT NULL;

-- Rollback (manual, never executed by Flyway):
-- WARNING: narrowing back to VARCHAR(20) fails (strict mode) or truncates once ciphertext is stored. Run the reverse of
-- V17 first (decrypt-and-restore with the same keys), and back up first.
-- ALTER TABLE sms_receipt MODIFY COLUMN farmer_mobile_number VARCHAR(20) NOT NULL;
-- ALTER TABLE farmer DROP COLUMN erased_at;
-- ALTER TABLE farmer DROP COLUMN mobile_number_hash;
-- ALTER TABLE farmer MODIFY COLUMN mobile_number VARCHAR(20) NOT NULL;
