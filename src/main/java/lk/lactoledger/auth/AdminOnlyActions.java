package lk.lactoledger.auth;

import java.util.Set;

/**
 * Seam for TBD-07 (SRS Appendix G, REQ-FUNC-AUTH.6): which actions only a Collection Center Admin may perform.
 * ADR-0006 D5 lists two: creating a Collection Center and creating a Staff/Admin account. A third,
 * VIEW_LEDGER_AUDIT (the Ledger balance-replay audit), is an ASSUMPTION under TBD-07 (see ADR-0008 D7), not a
 * decision. Every other action stays open to Staff and Admin with identical permissions until the project owner
 * decides the rest of TBD-07. Each entry is enforced through {@link RequiresCollectionCenterAdmin}.
 */
public final class AdminOnlyActions {

	public static final String CREATE_COLLECTION_CENTER = "CREATE_COLLECTION_CENTER";
	public static final String CREATE_STAFF_ACCOUNT = "CREATE_STAFF_ACCOUNT";

	/** ASSUMPTION under TBD-07: the Ledger balance-replay audit (REQ-FUNC-LEDGER.7) is Admin-only until decided. */
	public static final String VIEW_LEDGER_AUDIT = "VIEW_LEDGER_AUDIT";

	/** ASSUMPTION under TBD-07: every Disbursement endpoint is Admin-only until decided (REQ-FUNC-DISB.1). */
	public static final String CREATE_DISBURSEMENT = "CREATE_DISBURSEMENT";

	/** ASSUMPTION under TBD-07: uploading the Proof of Payment, which confirms a Disbursement, is Admin-only (ADR-0010 D9). */
	public static final String CONFIRM_DISBURSEMENT = "CONFIRM_DISBURSEMENT";

	/** ASSUMPTION under TBD-07: flagging a CONFIRMED Disbursement for reversal is Admin-only (ADR-0011 D10). */
	public static final String FLAG_DISBURSEMENT = "FLAG_DISBURSEMENT";

	/** ASSUMPTION under TBD-07: creating a Reversal Disbursement is Admin-only (ADR-0011 D10). */
	public static final String REVERSE_DISBURSEMENT = "REVERSE_DISBURSEMENT";

	/** ASSUMPTION under TBD-07: the Disbursement audit history is Admin-only (ADR-0012). */
	public static final String VIEW_DISBURSEMENT_HISTORY = "VIEW_DISBURSEMENT_HISTORY";

	/** ASSUMPTION under TBD-07: setting a Collection Center's Disbursement cadence is Admin-only (ADR-0013 D1). */
	public static final String SET_DISBURSEMENT_FREQUENCY = "SET_DISBURSEMENT_FREQUENCY";

	/** ASSUMPTION under TBD-07: replying to an Inquiry is Admin-only, as BR-06 says (ADR-0014 D14); the inbox is open to Staff. */
	public static final String REPLY_TO_INQUIRY = "REPLY_TO_INQUIRY";

	/** ASSUMPTION under TBD-07: listing Data Subject requests is Admin-only (ADR-0015 D4). */
	public static final String VIEW_DATA_SUBJECT_REQUESTS = "VIEW_DATA_SUBJECT_REQUESTS";

	/** ASSUMPTION under TBD-07: fulfilling a Data Subject request, which can erase a Farmer, is Admin-only (ADR-0015 D4). */
	public static final String FULFIL_DATA_SUBJECT_REQUEST = "FULFIL_DATA_SUBJECT_REQUEST";

	public static final Set<String> ACTIONS = Set.of(CREATE_COLLECTION_CENTER, CREATE_STAFF_ACCOUNT,
			VIEW_LEDGER_AUDIT, CREATE_DISBURSEMENT, CONFIRM_DISBURSEMENT, FLAG_DISBURSEMENT, REVERSE_DISBURSEMENT,
			VIEW_DISBURSEMENT_HISTORY, SET_DISBURSEMENT_FREQUENCY, REPLY_TO_INQUIRY, VIEW_DATA_SUBJECT_REQUESTS,
			FULFIL_DATA_SUBJECT_REQUEST);

	private AdminOnlyActions() {
	}
}
