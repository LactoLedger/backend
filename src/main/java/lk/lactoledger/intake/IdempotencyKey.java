package lk.lactoledger.intake;

import java.util.Locale;
import java.util.regex.Pattern;

import lk.lactoledger.common.InvalidRequestException;

/**
 * The validated Idempotency-Key header of POST /api/v1/intakes (REQ-NF-RELY-5.2): a UUID in its 36-character form,
 * stored in lower case so the same key in two letter cases is one key. Missing is its own error (the text the client
 * is promised); anything else that is not a UUID is "Invalid request". The value is never logged or echoed.
 */
public record IdempotencyKey(String value) {

	private static final Pattern UUID_FORM = Pattern
			.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

	/**
	 * @throws IdempotencyKeyRequiredException when the header is absent
	 * @throws InvalidRequestException when it is present but not a UUID (a blank value counts as not a UUID)
	 */
	public static IdempotencyKey parse(String header) {
		if (header == null) {
			throw new IdempotencyKeyRequiredException();
		}
		if (!UUID_FORM.matcher(header).matches()) {
			throw new InvalidRequestException();
		}
		return new IdempotencyKey(header.toLowerCase(Locale.ROOT));
	}

	@Override
	public String toString() {
		return "IdempotencyKey";
	}
}
