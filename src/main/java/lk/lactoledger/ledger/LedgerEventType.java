package lk.lactoledger.ledger;

/** The only events that may change a Ledger (REQ-FUNC-LEDGER.2, .3, .6; Invariant 2). Mirrors ledger_entry.event_type. */
enum LedgerEventType {
	INTAKE_INCREASE, DISBURSEMENT_DECREASE, REVERSAL_INCREASE;

	/** @throws UnsupportedLedgerMutationException when there is no event type (REQ-FUNC-LEDGER.6) */
	static void requireSupported(LedgerEventType type) {
		if (type == null) {
			throw new UnsupportedLedgerMutationException();
		}
	}
}
