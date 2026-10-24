package lk.lactoledger.disbursement;

/** How a Disbursement is paid (Rule 5): BANK needs bank details on file (REQ-FUNC-DISB.2), CASH needs nothing. */
public enum DisbursementMethod {
	BANK, CASH
}
