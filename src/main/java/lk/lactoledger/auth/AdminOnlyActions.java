package lk.lactoledger.auth;

import java.util.Set;

/**
 * Seam for TBD-07 (SRS Appendix G, REQ-FUNC-AUTH.6): which actions only a Collection Center Admin may perform.
 * ADR-0006 D5 lists two: creating a Collection Center and creating a Staff/Admin account. Every other action stays
 * open to Staff and Admin with identical permissions until the project owner decides the rest of TBD-07.
 * Each entry is enforced through {@link RequiresCollectionCenterAdmin}.
 */
public final class AdminOnlyActions {

	public static final String CREATE_COLLECTION_CENTER = "CREATE_COLLECTION_CENTER";
	public static final String CREATE_STAFF_ACCOUNT = "CREATE_STAFF_ACCOUNT";

	public static final Set<String> ACTIONS = Set.of(CREATE_COLLECTION_CENTER, CREATE_STAFF_ACCOUNT);

	private AdminOnlyActions() {
	}
}
