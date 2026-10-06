-- V11: Widen farmer.bank_account_number so it can hold the encrypted value ("v1:" + base64 text).
-- SRS: Appendix B.1 (Farmer, `bank_account_number`); REQ-FUNC-FARMCC.3; Constraint 4 (AES-256 at rest).
-- Decision: docs/adr/0006-farmer-collection-center-management.md (D3 and the Prompt 2 addendum).
-- Open TBDs touched (flagged, NOT resolved): TBD-16 (plaintext length and format, key rotation).
-- Depends on: V1 (farmer), V10 (farmer.collection_center_id).
-- Backfill risk: none. The column is empty before the pilot; before applying to an environment, verify it holds no
--      bank account numbers (an existing plaintext value would stay readable as plaintext), otherwise stop and decide.
-- Applied migrations are never edited; fix mistakes with a new migration.

ALTER TABLE farmer
    MODIFY COLUMN bank_account_number VARCHAR(255) NULL;

-- Rollback (manual, never executed by Flyway):
-- WARNING: narrowing back to VARCHAR(50) fails (strict mode) or truncates once ciphertext is stored, because the
-- encrypted value is longer than 50 characters. Clear the column first: UPDATE farmer SET bank_account_number = NULL;
-- ALTER TABLE farmer MODIFY COLUMN bank_account_number VARCHAR(50) NULL;
