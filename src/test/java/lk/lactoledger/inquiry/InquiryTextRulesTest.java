package lk.lactoledger.inquiry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import lk.lactoledger.common.InvalidRequestException;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Validation of Inquiry and reply text, and the strict submit body (REQ-FUNC-PORTAL.6, .8; ADR-0014 D17, D18). */
class InquiryTextRulesTest {

	@Provide
	Arbitrary<String> core() {
		return Arbitraries.strings().alpha().numeric().withChars('.', '?', '-').ofMinLength(1).ofMaxLength(1000);
	}

	@Provide
	Arbitrary<String> padding() {
		return Arbitraries.strings().withChars(' ', '\t', '\n').ofMinLength(0).ofMaxLength(5);
	}

	@Provide
	Arbitrary<String> blank() {
		return Arbitraries.strings().withChars(' ', '\t', '\n', '\r').ofMinLength(0).ofMaxLength(50);
	}

	@Provide
	Arbitrary<String> tooLong() {
		return Arbitraries.strings().alpha().ofMinLength(1001).ofMaxLength(1300);
	}

	// Given any text of 1 to 1000 characters, with whitespace around it
	// When it is validated as an Inquiry text and as a reply text
	// Then it is accepted and the trimmed text comes back
	@Property(tries = 300)
	void reqFuncPortal6_givenAnyTextWithinLimit_whenValidated_thenAcceptedTrimmed(@ForAll("core") String core,
			@ForAll("padding") String left, @ForAll("padding") String right) {
		assertThat(InquiryTextRules.inquiryText(left + core + right)).isEqualTo(core);
		assertThat(InquiryTextRules.replyText(left + core + right)).isEqualTo(core);
	}

	// Given any blank text (empty, spaces, tabs, newlines)
	// When it is validated
	// Then the Inquiry text gets its message and the reply text gets its own
	@Property(tries = 200)
	void reqFuncPortal6_givenAnyBlankText_whenValidated_thenRequiredMessages(@ForAll("blank") String blank) {
		assertThatThrownBy(() -> InquiryTextRules.inquiryText(blank)).isInstanceOf(InquiryTextRequiredException.class)
				.hasMessage("Inquiry text is required");
		assertThatThrownBy(() -> InquiryTextRules.replyText(blank)).isInstanceOf(ReplyTextRequiredException.class)
				.hasMessage("Reply text is required");
	}

	// Given any text over 1000 characters after trimming
	// When it is validated
	// Then the generic InvalidRequestException
	@Property(tries = 100)
	void reqFuncPortal6_givenAnyTextOverLimit_whenValidated_thenInvalidRequest(@ForAll("tooLong") String text,
			@ForAll("padding") String pad) {
		assertThatThrownBy(() -> InquiryTextRules.inquiryText(pad + text + pad))
				.isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> InquiryTextRules.replyText(pad + text + pad))
				.isInstanceOf(InvalidRequestException.class);
	}

	// Given null, exact limits and padding that would push the raw length over the limit
	// When validated
	// Then null is "required", 1000 and 1001 are the boundary, and only the trimmed length counts
	@Test
	void reqFuncPortal6_givenBoundaries_whenValidated_thenExactLimit() {
		assertThatThrownBy(() -> InquiryTextRules.inquiryText(null)).isInstanceOf(InquiryTextRequiredException.class);
		assertThatThrownBy(() -> InquiryTextRules.replyText(null)).isInstanceOf(ReplyTextRequiredException.class);
		assertThat(InquiryTextRules.inquiryText("a")).isEqualTo("a");
		assertThat(InquiryTextRules.inquiryText("a".repeat(1000))).hasSize(1000);
		assertThat(InquiryTextRules.inquiryText("   " + "a".repeat(1000) + "   ")).hasSize(1000);
		assertThatThrownBy(() -> InquiryTextRules.inquiryText("a".repeat(1001)))
				.isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> InquiryTextRules.replyText("a".repeat(1001))).isInstanceOf(InvalidRequestException.class);
	}

	// Given 1000 characters outside the basic plane (one character, two Java chars each)
	// When validated
	// Then they count as 1000 characters, and 1001 are refused
	@Test
	void reqFuncPortal6_givenSupplementaryCharacters_whenValidated_thenCountedAsCharacters() {
		String thousand = "😀".repeat(1000);

		assertThat(InquiryTextRules.inquiryText(thousand)).isEqualTo(thousand);
		assertThatThrownBy(() -> InquiryTextRules.inquiryText(thousand + "😀"))
				.isInstanceOf(InvalidRequestException.class);
	}

	// Given a submit body with unknown properties, parsed with the Spring Boot default of ignoring unknown properties
	// When read into SubmitInquiryRequest
	// Then the text is read, the unknown property is flagged, and the request prints only its class name
	@Test
	void reqFuncPortal6_givenUnknownBodyProperty_whenParsed_thenFlaggedNotIgnored() {
		JsonMapper mapper = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

		SubmitInquiryRequest clean = mapper.readValue("{\"inquiryText\":\"hello\"}", SubmitInquiryRequest.class);
		SubmitInquiryRequest extra = mapper.readValue("{\"inquiryText\":\"hello\",\"collectionCenterId\":\"c\"}",
				SubmitInquiryRequest.class);
		SubmitInquiryRequest onlyExtra = mapper.readValue("{\"farmerId\":\"f\"}", SubmitInquiryRequest.class);

		assertThat(clean.inquiryText()).isEqualTo("hello");
		assertThat(clean.hasUnknownProperty()).isFalse();
		assertThat(extra.hasUnknownProperty()).isTrue();
		assertThat(onlyExtra.hasUnknownProperty()).isTrue();
		assertThat(onlyExtra.inquiryText()).isNull();
		assertThat(extra.toString()).isEqualTo("SubmitInquiryRequest");
		assertThat(new InquiryReplyRequest("secret reply").toString()).isEqualTo("InquiryReplyRequest");
	}
}
