package lk.lactoledger.collectioncenter;

import lk.lactoledger.auth.StaffRole;

/** The API view of a created Staff/Admin account: never the password or the hash. */
public record StaffAccountView(String staffId, String username, StaffRole role, String collectionCenterId) {

	@Override
	public String toString() {
		return "StaffAccountView";
	}
}
