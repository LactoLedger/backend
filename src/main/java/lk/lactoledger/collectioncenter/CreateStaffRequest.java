package lk.lactoledger.collectioncenter;

import lk.lactoledger.auth.StaffRole;

/**
 * Body of POST /api/v1/collection-centers/{id}/staff. The center is the path id, checked against the token; a
 * collectionCenterId in the body is ignored. Never prints the username or the password.
 */
public record CreateStaffRequest(String username, String password, StaffRole role) {

	@Override
	public String toString() {
		return "CreateStaffRequest[redacted]";
	}
}
