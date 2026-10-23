package lk.lactoledger.notification;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Turns a stored Farmer mobile number into Notify.lk's 9471XXXXXXX format (SRS 4.4). The Farmer table only
 * length-checks mobile_number, so the stored format varies.
 * <p>
 * ASSUMPTION A2: strip spaces, hyphens and one leading "+"; digits only, else invalid. Then 0 + 9 digits starting
 * with 7 becomes 94 + the 9 digits; 94 + 9 digits starting with 7 stays; 9 digits starting with 7 becomes 94 + the
 * 9 digits. Anything else is invalid.
 */
final class NotifyLkMobileNumbers {

	private static final Pattern DIGITS = Pattern.compile("[0-9]+");
	private static final Pattern LOCAL = Pattern.compile("07[0-9]{8}");
	private static final Pattern INTERNATIONAL = Pattern.compile("947[0-9]{8}");
	private static final Pattern BARE = Pattern.compile("7[0-9]{8}");

	private NotifyLkMobileNumbers() {
	}

	/** The 94XXXXXXXXX form, or empty when the number is not a recognised mobile number. */
	static Optional<String> normalize(String stored) {
		if (stored == null) {
			return Optional.empty();
		}
		String cleaned = stored.replace(" ", "").replace("-", "");
		if (cleaned.startsWith("+")) {
			cleaned = cleaned.substring(1);
		}
		if (!DIGITS.matcher(cleaned).matches()) {
			return Optional.empty();
		}
		if (LOCAL.matcher(cleaned).matches()) {
			return Optional.of("94" + cleaned.substring(1));
		}
		if (INTERNATIONAL.matcher(cleaned).matches()) {
			return Optional.of(cleaned);
		}
		if (BARE.matcher(cleaned).matches()) {
			return Optional.of("94" + cleaned);
		}
		return Optional.empty();
	}
}
