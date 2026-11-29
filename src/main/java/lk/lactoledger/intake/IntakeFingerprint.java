package lk.lactoledger.intake;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * The request hash stored with an idempotency key (ADR-0019 D2): SHA-256 over the five bound fields in canonical form.
 * A decimal is written without trailing zeros and without an exponent, so 10 and 10.00 give the same hash; the two ids
 * are length-prefixed, so no pair of different requests shares a text. This is a comparison value only: there is no
 * pricing or balance arithmetic here, and the request must already be validated (no null measurement).
 */
final class IntakeFingerprint {

	private IntakeFingerprint() {
	}

	static String of(IntakeRequest request) {
		String canonical = id(request.farmerId()) + id(request.collectionCenterId()) + decimal(request.volumeLiters())
				+ decimal(request.lr()) + decimal(request.fatPercent());
		return HexFormat.of().formatHex(sha256().digest(canonical.getBytes(StandardCharsets.UTF_8)));
	}

	private static String id(String value) {
		return value.length() + ":" + value + ";";
	}

	private static String decimal(BigDecimal value) {
		return value.stripTrailingZeros().toPlainString() + ";";
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
