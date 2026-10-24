-- V14: Make idx_disbursement_reversal UNIQUE, so one original Disbursement has at most one Reversal.
-- SRS: Appendix B.6 (Disbursement indexes); REQ-FUNC-DISB.7, REQ-FUNC-DISB.10, Invariant 7 (INV-07), Rule 7.
-- Open TBDs touched: none.
-- Depends on: V4 (disbursement and its self-referencing foreign key).
-- One ALTER, not two: the foreign key on reversal_of_disbursement_id needs an index at every moment.
-- MySQL allows any number of NULLs under a UNIQUE index, so non-Reversal rows are unaffected.
-- Backfill risk: the ALTER fails if two rows already point at the same original. Before applying to an environment,
--      run: SELECT reversal_of_disbursement_id, COUNT(*) FROM disbursement
--           WHERE reversal_of_disbursement_id IS NOT NULL GROUP BY reversal_of_disbursement_id HAVING COUNT(*) > 1;
--      if it returns rows, stop and decide which Reversal stays (nothing is deleted automatically).
-- Applied migrations are never edited; fix mistakes with a new migration.

ALTER TABLE disbursement
    DROP INDEX idx_disbursement_reversal,
    ADD UNIQUE INDEX idx_disbursement_reversal (reversal_of_disbursement_id);

-- Rollback (manual, never executed by Flyway):
-- ALTER TABLE disbursement DROP INDEX idx_disbursement_reversal, ADD INDEX idx_disbursement_reversal (reversal_of_disbursement_id);
