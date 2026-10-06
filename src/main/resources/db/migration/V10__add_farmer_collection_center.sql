-- V10: Link a Farmer to the Collection Center where the Farmer was registered.
-- SRS: Appendix B.1 (Farmer, `collection_center_id` and `idx_farmer_collection_center`); REQ-FUNC-AUTH.3,
--      REQ-FUNC-FARMCC.1.
-- Decision: docs/adr/0006-farmer-collection-center-management.md (D1).
-- Open TBDs touched: TBD-21 is resolved by this migration (ADR-0006 D1); no other TBD is touched.
-- Depends on: V1 (farmer, collection_center).
-- Backfill risk: none. The farmer table is empty before the pilot, so NOT NULL without a default is safe.
--      Before applying to an environment, verify it holds no farmer rows; if it does, stop and decide a backfill.
-- Applied migrations are never edited; fix mistakes with a new migration.

ALTER TABLE farmer
    ADD COLUMN collection_center_id VARCHAR(36) NOT NULL AFTER farmer_id,
    ADD INDEX idx_farmer_collection_center (collection_center_id),
    ADD CONSTRAINT fk_farmer_collection_center_id FOREIGN KEY (collection_center_id)
        REFERENCES collection_center (collection_center_id);

-- Rollback (manual, never executed by Flyway):
-- ALTER TABLE farmer DROP FOREIGN KEY fk_farmer_collection_center_id;
-- ALTER TABLE farmer DROP INDEX idx_farmer_collection_center;
-- ALTER TABLE farmer DROP COLUMN collection_center_id;
