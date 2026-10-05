package lk.lactoledger.auth;

/**
 * Value of the {@code collection_center_staff.role} database ENUM. This is the single place where the database
 * values ('STAFF', 'ADMIN') are mapped to {@link Role} (ADR-0002, D4).
 * Whether the two sub-roles have different permissions is TBD-07 (SRS Appendix G).
 */
public enum StaffRole {
	STAFF(Role.COLLECTION_CENTER_STAFF),
	ADMIN(Role.COLLECTION_CENTER_ADMIN);

	private final Role role;

	StaffRole(Role role) {
		this.role = role;
	}

	public Role role() {
		return role;
	}

	/** @throws IllegalArgumentException if the database value is not one of the ENUM values */
	public static Role fromDatabaseValue(String value) {
		return valueOf(value).role;
	}
}
