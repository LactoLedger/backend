package lk.lactoledger.notification;

/**
 * Builds the SMS body of an Inquiry reply (REQ-FUNC-SMS.4): the brand name first (SRS 4.4 Notes), then the reply.
 * ASSUMPTION A1: the SRS is silent on long replies. A reply that would exceed the 621 character gateway limit is cut
 * and ends with "...", because the client would otherwise reject it and the Farmer would get nothing. The cut never
 * leaves half of a surrogate pair. Prints and logs nothing. The caller skips blank text.
 */
final class InquiryReplyMessageFormatter {

	static final String BRAND = "LactoLedger: ";
	static final int MAX_LENGTH = 621;
	private static final String ELLIPSIS = "...";

	private InquiryReplyMessageFormatter() {
	}

	static String format(String replyText) {
		String body = BRAND + replyText.strip();
		return body.length() <= MAX_LENGTH ? body : cut(body);
	}

	private static String cut(String body) {
		int end = MAX_LENGTH - ELLIPSIS.length();
		if (Character.isHighSurrogate(body.charAt(end - 1))) {
			end--;
		}
		return body.substring(0, end) + ELLIPSIS;
	}
}
