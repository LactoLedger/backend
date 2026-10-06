-- V12: Make the consent flag and the consent timestamp of a Farmer always agree.
-- SRS: Appendix B.1 (Farmer, `consent_signature_captured` and `consent_timestamp`); REQ-FUNC-FARMCC.2.
-- Decision: docs/adr/0006-farmer-collection-center-management.md (addendum 4, item g).
-- Open TBDs touched: none.
-- Depends on: V1 (farmer).
-- Backfill risk: none. The table is empty before the pilot; before applying to an environment, check that no row
--      violates the rule: SELECT COUNT(*) FROM farmer WHERE NOT ((consent_signature_captured = 0 AND
--      consent_timestamp IS NULL) OR (consent_signature_captured = 1 AND consent_timestamp IS NOT NULL));
--      if the count is not 0, stop and decide how to repair those rows first.
-- Applied migrations are never edited; fix mistakes with a new migration.

ALTER TABLE farmer
    ADD CONSTRAINT chk_farmer_consent_consistency CHECK (
        (consent_signature_captured = 0 AND consent_timestamp IS NULL)
        OR (consent_signature_captured = 1 AND consent_timestamp IS NOT NULL));

-- Rollback (manual, never executed by Flyway):
-- ALTER TABLE farmer DROP CHECK chk_farmer_consent_consistency;
