-- V15: Add the REVERSAL_INCREASE event type to ledger_entry.event_type.
-- SRS: Appendix B.5 (Ledger_Entry); SRS Invariants 2 and 7; REQ-FUNC-LEDGER.2, .3, .6, REQ-FUNC-DISB.7, Rule 7.
-- Decision: docs/adr/0011-flag-reversal-and-reversal-ledger-effect.md (D1; resolves ADR-0008 D6).
-- Open TBDs touched: TBD-30 (the Stage 3 assumptions), TBD-03 (self-approved Reversal stays open).
-- Depends on: V5 (ledger_entry).
-- The new value is appended last and every other attribute of the column is kept (NOT NULL, no default), so existing
--      rows and the stored order of the old values do not change.
-- Backfill risk: none. Existing rows hold only INTAKE_INCREASE or DISBURSEMENT_DECREASE, both still valid.
-- Applied migrations are never edited; fix mistakes with a new migration.

ALTER TABLE ledger_entry
    MODIFY COLUMN event_type ENUM ('INTAKE_INCREASE', 'DISBURSEMENT_DECREASE', 'REVERSAL_INCREASE') NOT NULL;

-- Rollback (manual, never executed by Flyway). Safe ONLY while no row uses REVERSAL_INCREASE; otherwise MySQL
-- rejects or truncates the value and the Ledger history would be damaged, so check first:
-- SELECT COUNT(*) FROM ledger_entry WHERE event_type = 'REVERSAL_INCREASE';
-- ALTER TABLE ledger_entry MODIFY COLUMN event_type ENUM ('INTAKE_INCREASE', 'DISBURSEMENT_DECREASE') NOT NULL;
