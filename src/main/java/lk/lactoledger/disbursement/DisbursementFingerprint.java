package lk.lactoledger.disbursement;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * The request hash stored with a Disbursement idempotency key (ADR-0022): SHA-256 over the bound fields in canonical
 * form. The amount is written without trailing zeros, so 10 and 10.00 give the same hash; the Farmer id is
 * length-prefixed. A comparison value only: the request must already be validated.
 */
final class DisbursementFingerprint {

	private DisbursementFingerprint() {
	}

	static String of(DisbursementRequest request, BigDecimal amount) {
		String canonical = request.farmerId().length() + ":" + request.farmerId() + ";" + request.method() + ";"
				+ amount.stripTrailingZeros().toPlainString() + ";" + request.date() + ";"
				+ request.frequencyContext() + ";";
		return HexFormat.of().formatHex(sha256().digest(canonical.getBytes(StandardCharsets.UTF_8)));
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
