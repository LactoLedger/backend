package lk.lactoledger.disbursement;

/**
 * The part an entry plays in a Disbursement's audit history (REQ-FUNC-DISB.10, Rule 7 item 4). A correcting Disbursement
 * is linked to its original only by Farmer and creation time (B.6 has no column), hence the cautious name
 * SUBSEQUENT_DISBURSEMENT (TBD-31).
 */
public enum HistoryRole {
	ORIGINAL, REVERSAL, SUBSEQUENT_DISBURSEMENT
}
