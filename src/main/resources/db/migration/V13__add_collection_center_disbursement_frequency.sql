-- V13: Add the per-center Disbursement cadence to collection_center.
-- SRS: Appendix B.2 (Collection_Center, `disbursement_frequency`); REQ-FUNC-DISB.1, REQ-FUNC-DISB.11,
--      REQ-FUNC-FARMCC.5, REQ-FUNC-FARMCC.8, Rule 5.
-- Open TBDs touched: TBD-28 (default cadence MONTHLY, no endpoint to change it).
-- Depends on: V1 (collection_center).
-- Backfill risk: every existing row becomes MONTHLY through the column default. A center that really pays weekly
--      must be changed by hand after this migration (UPDATE collection_center SET disbursement_frequency = 'WEEKLY'
--      WHERE collection_center_id = ...), otherwise its Admin gets 400 for frequencyContext = WEEKLY.
-- Applied migrations are never edited; fix mistakes with a new migration.

ALTER TABLE collection_center
    ADD COLUMN disbursement_frequency ENUM ('WEEKLY', 'MONTHLY') NOT NULL DEFAULT 'MONTHLY' AFTER region;

-- Rollback (manual, never executed by Flyway):
-- ALTER TABLE collection_center DROP COLUMN disbursement_frequency;
