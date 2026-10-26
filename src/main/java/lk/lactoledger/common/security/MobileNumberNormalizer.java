package lk.lactoledger.common.security;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The one rule for what counts as "the same" mobile number (ADR-0015 D11, ASSUMPTION). It is the A2 rule of ADR-0009:
 * strip spaces, hyphens and one leading "+"; digits only, else not recognised. Then 0 + 9 digits starting with 7
 * becomes 94 + the 9 digits; 94 + 9 digits starting with 7 stays; 9 digits starting with 7 becomes 94 + the 9 digits.
 * Anything else is not recognised. {@link #forIndex} falls back to the cleaned text for an unrecognised number, so
 * registration, Farmer Portal login, the duplicate check and the list search all hash the same input.
 */
public final class MobileNumberNormalizer {

	private static final Pattern DIGITS = Pattern.compile("[0-9]+");
	private static final Pattern LOCAL = Pattern.compile("07[0-9]{8}");
	private static final Pattern INTERNATIONAL = Pattern.compile("947[0-9]{8}");
	private static final Pattern BARE = Pattern.compile("7[0-9]{8}");

	private MobileNumberNormalizer() {
	}

	/** The 94XXXXXXXXX form, or empty when the number is not a recognised mobile number. */
	public static Optional<String> recognise(String stored) {
		if (stored == null) {
			return Optional.empty();
		}
		String cleaned = clean(stored);
		return DIGITS.matcher(cleaned).matches() ? toInternational(cleaned) : Optional.empty();
	}

	private static Optional<String> toInternational(String digits) {
		if (LOCAL.matcher(digits).matches()) {
			return Optional.of("94" + digits.substring(1));
		}
		if (INTERNATIONAL.matcher(digits).matches()) {
			return Optional.of(digits);
		}
		if (BARE.matcher(digits).matches()) {
			return Optional.of("94" + digits);
		}
		return Optional.empty();
	}

	/** The text the blind index hashes: the 94XXXXXXXXX form when recognised, otherwise the cleaned value. */
	public static String forIndex(String mobileNumber) {
		return recognise(mobileNumber).orElseGet(() -> clean(mobileNumber.strip()));
	}

	private static String clean(String value) {
		String cleaned = value.replace(" ", "").replace("-", "");
		return cleaned.startsWith("+") ? cleaned.substring(1) : cleaned;
	}
}
