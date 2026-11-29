package lk.lactoledger.auth;

/**
 * The identity carried by a verified JWT (REQ-FUNC-AUTH.1, .2, .4). Illegal role/claim combinations cannot be built.
 * TBD-08 (SRS Appendix G): one Collection Center per staff account is the adopted default.
 *
 * @param identityId         staff_id, farmer_id or official_id, depending on the role
 * @param collectionCenterId required for the two Collection Center roles, absent otherwise
 * @param farmerId           required for FARMER, absent otherwise
 */
public record AuthenticatedPrincipal(String identityId, Role role, String collectionCenterId, String farmerId) {

	public AuthenticatedPrincipal {
		if (identityId == null || identityId.isBlank()) {
			throw new IllegalArgumentException("identityId is required");
		}
		if (role == null) {
			throw new IllegalArgumentException("role is required");
		}
		requireClaim(collectionCenterId, role.isCollectionCenterRole(), "collectionCenterId", role);
		requireClaim(farmerId, role == Role.FARMER, "farmerId", role);
	}

	private static void requireClaim(String value, boolean required, String name, Role role) {
		boolean present = value != null;
		if (present && value.isBlank()) {
			throw new IllegalArgumentException(name + " must not be blank");
		}
		requirePresence(present, required, name, role);
	}

	private static void requirePresence(boolean present, boolean required, String name, Role role) {
		if (required != present) {
			throw new IllegalArgumentException(name + (required ? " is required for " : " is not allowed for ") + role);
		}
	}
}
