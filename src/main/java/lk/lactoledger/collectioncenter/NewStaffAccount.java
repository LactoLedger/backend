package lk.lactoledger.collectioncenter;

import lk.lactoledger.auth.StaffRole;

/** A validated Collection Center Staff/Admin account to insert. The center comes from the CallerScope. */
public record NewStaffAccount(String username, StaffRole role, String credentialsHash) {

	/** Never prints the username or the hash. */
	@Override
	public String toString() {
		return "NewStaffAccount";
	}
}
