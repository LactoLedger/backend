package lk.lactoledger.auth;

import java.util.Set;

/**
 * Seam for TBD-07 (SRS Appendix G, REQ-FUNC-AUTH.6): which actions only a Collection Center Admin may perform.
 * Empty on purpose: no permission is invented until the project owner decides the Staff-vs-Admin split.
 * Assumption made: until then Staff and Admin are treated as having the same permissions.
 */
public final class AdminOnlyActions {

	public static final Set<String> ACTIONS = Set.of();

	private AdminOnlyActions() {
	}
}
