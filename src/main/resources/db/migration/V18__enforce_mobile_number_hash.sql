-- V18: Make the mobile number hash mandatory and unique; the old unique index on the (now encrypted) number goes.
-- SRS: Appendix B.1 (Farmer, `mobile_number_hash`, indexes); REQ-FUNC-FARMCC.7, REQ-FUNC-PORTAL.1.
-- Decision: docs/adr/0015-pdpa-compliance-and-data-subject-rights.md (D1, D9).
-- Open TBDs touched: TBD-37.
-- Depends on: V16 (the columns) and V17 (Java: fills the hash and encrypts the numbers).
-- One ALTER, so the table is never left without a unique index on the number.
-- Backfill risk: the ALTER FAILS while any row still has a NULL hash, which is intended: it means V17 did not run to
--      the end. Check first: SELECT COUNT(*) FROM farmer WHERE mobile_number_hash IS NULL;
-- Applied migrations are never edited; fix mistakes with a new migration.

ALTER TABLE farmer
    MODIFY COLUMN mobile_number_hash CHAR(64) NOT NULL,
    ADD UNIQUE INDEX idx_farmer_mobile_number_hash (mobile_number_hash),
    DROP INDEX idx_farmer_mobile_number;

-- Rollback (manual, never executed by Flyway):
-- WARNING: the unique index on mobile_number only makes sense on plaintext numbers: run the reverse of V17 first, and
-- back up first.
-- ALTER TABLE farmer DROP INDEX idx_farmer_mobile_number_hash, ADD UNIQUE INDEX idx_farmer_mobile_number (mobile_number);
-- ALTER TABLE farmer MODIFY COLUMN mobile_number_hash CHAR(64) NULL;
