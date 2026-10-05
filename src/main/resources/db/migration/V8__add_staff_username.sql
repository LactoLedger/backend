-- V8: Add the login identifier to collection_center_staff.
-- SRS: Appendix B.3 (Collection_Center_Staff, `username` and `idx_staff_username`); REQ-FUNC-AUTH.1.
-- Decision: docs/adr/0002-auth-decisions.md (D2).
-- Open TBDs touched (flagged, NOT resolved): TBD-07 and TBD-08 (same table; no change to role or affiliation).
-- Depends on: V2 (collection_center_staff).
-- Backfill risk: none. The table is empty before the pilot, so NOT NULL without a default is safe.
-- Applied migrations are never edited; fix mistakes with a new migration.

ALTER TABLE collection_center_staff
    ADD COLUMN username VARCHAR(50) NOT NULL AFTER staff_id,
    ADD UNIQUE INDEX idx_staff_username (username);

-- Rollback (manual, never executed by Flyway):
-- ALTER TABLE collection_center_staff DROP INDEX idx_staff_username;
-- ALTER TABLE collection_center_staff DROP COLUMN username;
