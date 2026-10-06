package lk.lactoledger.auth;

/**
 * What data a caller may touch, derived once from the verified token (ADR-0005, G1). Repositories take it as a
 * parameter and let it decide the SQL, so isolation is enforced at the data-access layer (SRS Invariants 6 and 9),
 * not by a controller or UI filter. Records never print the ids they carry.
 */
public sealed interface CallerScope {

	/** Collection Center Staff and Admin: only rows of their own Collection Center (TBD-07: both roles identical). */
	record CenterScope(String collectionCenterId) implements CallerScope {

		@Override
		public String toString() {
			return "CenterScope";
		}
	}

	/** A Farmer: only that Farmer's own rows (Invariant 9). */
	record FarmerScope(String farmerId) implements CallerScope {

		@Override
		public String toString() {
			return "FarmerScope";
		}
	}

	/** Aggregator Management: aggregate, cross-center figures only, never individual records (REQ-FUNC-AUTH.4). */
	record AggregateScope() implements CallerScope {
	}

	/** The only factory. The switch is exhaustive, so a new Role cannot compile without a scope. */
	static CallerScope from(AuthenticatedPrincipal principal) {
		return switch (principal.role()) {
			case FARMER -> new FarmerScope(principal.farmerId());
			case COLLECTION_CENTER_STAFF, COLLECTION_CENTER_ADMIN -> new CenterScope(principal.collectionCenterId());
			case AGGREGATOR_MANAGEMENT -> new AggregateScope();
		};
	}
}
