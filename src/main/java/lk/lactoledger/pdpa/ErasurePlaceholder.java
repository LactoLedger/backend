package lk.lactoledger.pdpa;

import java.util.Objects;

/**
 * The text that replaces an erased Farmer's mobile number (ADR-0015 D3). It is derived from the Farmer id, so it is
 * unique per Farmer and the unique index on the number hash still holds; it contains letters, so it is never a
 * recognised mobile number and the SMS gateway client rejects it instead of sending.
 */
public final class ErasurePlaceholder {

	static final String PREFIX = "ERASED:";

	private ErasurePlaceholder() {
	}

	public static String text(String farmerId) {
		return PREFIX + Objects.requireNonNull(farmerId, "farmerId");
	}
}
