package lk.lactoledger.auth;

/**
 * The four JWT role values of SRS §4.3.1 (REQ-FUNC-AUTH.7): exactly three Glossary tiers, with Collection Center
 * Staff/Admin split in two. No generic role exists or may be added.
 */
public enum Role {
	FARMER,
	COLLECTION_CENTER_STAFF,
	COLLECTION_CENTER_ADMIN,
	AGGREGATOR_MANAGEMENT;

	/** True for the two roles that are affiliated with exactly one Collection Center. */
	public boolean isCollectionCenterRole() {
		return this == COLLECTION_CENTER_STAFF || this == COLLECTION_CENTER_ADMIN;
	}
}
