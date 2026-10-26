package lk.lactoledger.notification;

import java.util.Optional;

import lk.lactoledger.common.security.MobileNumberNormalizer;

/**
 * Turns a stored Farmer mobile number into Notify.lk's 9471XXXXXXX format (SRS 4.4). The Farmer table only
 * length-checks the mobile number, so the stored format varies.
 * <p>
 * ASSUMPTION A2: strip spaces, hyphens and one leading "+"; digits only, else invalid. Then 0 + 9 digits starting with
 * 7 becomes 94 + the 9 digits; 94 + 9 digits starting with 7 stays; 9 digits starting with 7 becomes 94 + the 9
 * digits. Anything else is invalid. The rule itself lives in {@link MobileNumberNormalizer}, which the blind index of
 * the mobile number also uses (ADR-0015 D11).
 */
final class NotifyLkMobileNumbers {

	private NotifyLkMobileNumbers() {
	}

	/** The 94XXXXXXXXX form, or empty when the number is not a recognised mobile number. */
	static Optional<String> normalize(String stored) {
		return MobileNumberNormalizer.recognise(stored);
	}
}
