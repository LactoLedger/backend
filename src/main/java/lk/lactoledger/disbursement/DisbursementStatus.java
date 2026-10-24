package lk.lactoledger.disbursement;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The Disbursement lifecycle (Rule 5, Rule 7, REQ-FUNC-DISB.4, SRS Appendix B.6): INITIATED to PROOF_UPLOADED to
 * CONFIRMED, then DISPUTED or FLAGGED. Later stages only ever write DISPUTED; FLAGGED is a reserved synonym. The table
 * below is the only place the transitions are written. It throws nothing: each operation chooses its own SRS error.
 */
public enum DisbursementStatus {

	INITIATED, PROOF_UPLOADED, CONFIRMED, DISPUTED, FLAGGED;

	private static final Map<DisbursementStatus, Set<DisbursementStatus>> NEXT = transitions();
	/** The two flagged statuses; only DISPUTED is ever written, FLAGGED is accepted when read (D1). */
	private static final Set<DisbursementStatus> FLAGGED_STATES = Collections
			.unmodifiableSet(EnumSet.of(DISPUTED, FLAGGED));

	/** Whether this status is DISPUTED or FLAGGED, the only states a Reversal may start from (Rule 7 item 2). */
	public boolean isDisputedOrFlagged() {
		return FLAGGED_STATES.contains(this);
	}

	/** True only for an edge of the table; false for itself, for a skip and for null. */
	public boolean canTransitionTo(DisbursementStatus next) {
		return NEXT.get(this).contains(next);
	}

	private static Map<DisbursementStatus, Set<DisbursementStatus>> transitions() {
		Map<DisbursementStatus, Set<DisbursementStatus>> table = new EnumMap<>(DisbursementStatus.class);
		table.put(INITIATED, Collections.unmodifiableSet(EnumSet.of(PROOF_UPLOADED)));
		table.put(PROOF_UPLOADED, Collections.unmodifiableSet(EnumSet.of(CONFIRMED)));
		table.put(CONFIRMED, Collections.unmodifiableSet(EnumSet.of(DISPUTED, FLAGGED)));
		table.put(DISPUTED, Collections.unmodifiableSet(EnumSet.noneOf(DisbursementStatus.class)));
		table.put(FLAGGED, Collections.unmodifiableSet(EnumSet.noneOf(DisbursementStatus.class)));
		return Collections.unmodifiableMap(table);
	}
}
