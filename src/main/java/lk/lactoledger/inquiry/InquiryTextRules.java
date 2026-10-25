package lk.lactoledger.inquiry;

import java.util.function.Supplier;

import lk.lactoledger.common.InvalidRequestException;

/**
 * Validation of Inquiry and reply text (ADR-0014 D17, ASSUMPTION): required, not blank after trimming, 1 to 1000
 * characters after trimming. Returns the trimmed text, which is what gets stored. Pure, no I/O. A blank text gets its
 * own fixed message; an over-long one gets the generic "Invalid request". Nothing here keeps or prints the text.
 */
public final class InquiryTextRules {

	public static final int MAX_LENGTH = 1000;

	private InquiryTextRules() {
	}

	/** @throws InquiryTextRequiredException when blank; InvalidRequestException when over the limit */
	public static String inquiryText(String raw) {
		return trimmed(raw, InquiryTextRequiredException::new);
	}

	/** @throws ReplyTextRequiredException when blank; InvalidRequestException when over the limit */
	public static String replyText(String raw) {
		return trimmed(raw, ReplyTextRequiredException::new);
	}

	private static String trimmed(String raw, Supplier<? extends RuntimeException> ifBlank) {
		if (raw == null || raw.isBlank()) {
			throw ifBlank.get();
		}
		String text = raw.strip();
		if (text.codePointCount(0, text.length()) > MAX_LENGTH) {
			throw new InvalidRequestException();
		}
		return text;
	}
}
