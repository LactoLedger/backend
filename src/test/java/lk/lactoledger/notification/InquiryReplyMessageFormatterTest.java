package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import org.junit.jupiter.api.Test;

/** The Inquiry-reply SMS body (REQ-FUNC-SMS.4, SRS 4.4 limit of 621 characters, ASSUMPTION A1). */
class InquiryReplyMessageFormatterTest {

	// Given a short reply with surrounding whitespace
	// When formatted
	// Then it is the brand prefix plus the stripped text
	@Test
	void reqFuncSms4_givenShortReply_whenFormatted_thenBrandPlusTextUnchanged() {
		assertThat(InquiryReplyMessageFormatter.format("  Payment on Friday \n")).isEqualTo(
				"LactoLedger: Payment on Friday");
	}

	// Given a reply that makes the body longer than 621
	// When formatted
	// Then it is cut to at most 621 and ends with "..."
	@Test
	void reqFuncSms4_givenLongReply_whenFormatted_thenCutWithEllipsis() {
		String body = InquiryReplyMessageFormatter.format("a".repeat(1000));

		assertThat(body).hasSize(621).endsWith("...").startsWith("LactoLedger: aaa");
		assertThat(InquiryReplyMessageFormatter.format("a".repeat(608))).hasSize(621).doesNotEndWith("...");
	}

	// Given a surrogate pair that straddles the cut
	// When formatted
	// Then the pair is dropped whole, never half
	@Test
	void reqFuncSms4_givenSurrogatePairAtCut_whenFormatted_thenNoLoneHighSurrogate() {
		String body = InquiryReplyMessageFormatter.format("a".repeat(604) + "😀" + "b".repeat(50));

		assertThat(body).endsWith("a...").hasSize(620);
		assertThat(Character.isHighSurrogate(body.charAt(body.length() - 4))).isFalse();
	}

	@Provide
	Arbitrary<String> replies() {
		Arbitrary<Integer> codePoints = Arbitraries.oneOf(Arbitraries.integers().between(0x20, 0x7E),
				Arbitraries.integers().between(0x0D80, 0x0DFF), Arbitraries.integers().between(0x1F300, 0x1F64F));
		return codePoints.list().ofMinSize(1).ofMaxSize(900).map(list -> {
			StringBuilder sb = new StringBuilder();
			list.forEach(sb::appendCodePoint);
			return sb.toString();
		});
	}

	// Given arbitrary text with Sinhala letters and surrogate pairs
	// When formatted
	// Then it starts with the brand, is at most 621 chars and never ends in a lone high surrogate
	@Property
	void reqFuncSms4_givenAnyReply_whenFormatted_thenBrandLengthAndSurrogatesHold(@ForAll("replies") String reply) {
		String body = InquiryReplyMessageFormatter.format(reply);

		assertThat(body).startsWith("LactoLedger: ");
		assertThat(body.length()).isLessThanOrEqualTo(621);
		assertThat(Character.isHighSurrogate(body.charAt(body.length() - 1))).isFalse();
	}
}
