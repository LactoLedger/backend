-- V20: Make room for the encrypted contact details, bank name and account holder name.
-- SRS: Appendix B.1 (Farmer, `contact_details`, `bank_name`, `bank_account_holder_name`); REQ-FUNC-PDPA.4,
--      REQ-NF-SEC-3.1, REQ-FUNC-FARMCC.3, Constraint 4 (AES-256 at rest).
-- Decision: docs/adr/0015-pdpa-compliance-and-data-subject-rights.md (D19, D21).
-- Open TBDs touched (flagged, NOT resolved): TBD-16 (key rotation), TBD-37.
-- Depends on: V1 (farmer). Followed by V21 (Java: encrypts the existing values).
-- Width arithmetic (no input limit is shortened; the service limits stay 255, 100 and 100 characters):
--      stored form = "v1:" + base64(12-byte IV || ciphertext || 16-byte tag), ciphertext = plaintext bytes (GCM adds none),
--      plaintext bytes <= 4 * characters (utf8mb4), base64 length = 4 * ceil(bytes / 3), all stored text is ASCII.
--      contact_details:          255 chars -> 1020 bytes -> 1048 bytes -> 1400 base64 chars -> 1403 stored. Column: 1536.
--      bank_name:                100 chars ->  400 bytes ->  428 bytes ->  572 base64 chars ->  575 stored. Column:  640.
--      bank_account_holder_name: 100 chars ->  400 bytes ->  428 bytes ->  572 base64 chars ->  575 stored. Column:  640.
--      The margin (about 9 to 11 percent) covers a later change of the version prefix.
-- Backfill risk: none in this file. The widened columns still hold plaintext until V21 runs. Back up first.
-- Applied migrations are never edited; fix mistakes with a new migration.

ALTER TABLE farmer
    MODIFY COLUMN bank_name VARCHAR(640) NULL,
    MODIFY COLUMN bank_account_holder_name VARCHAR(640) NULL,
    MODIFY COLUMN contact_details VARCHAR(1536) NULL;

-- Rollback (manual, never executed by Flyway):
-- WARNING: narrowing back fails (strict mode) or truncates once ciphertext is stored. Run the reverse of V21 first
-- (decrypt-and-restore with the same PII_ENCRYPTION_KEY), and back up first.
-- ALTER TABLE farmer MODIFY COLUMN contact_details VARCHAR(255) NULL;
-- ALTER TABLE farmer MODIFY COLUMN bank_account_holder_name VARCHAR(100) NULL;
-- ALTER TABLE farmer MODIFY COLUMN bank_name VARCHAR(100) NULL;
