package lk.lactoledger.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.NumericChars;
import net.jqwik.api.constraints.StringLength;

import org.junit.jupiter.api.Test;

/** Plain JUnit and jqwik: the single normalisation rule of ADR-0015 D11 (rule A2 of ADR-0009). Fake numbers. */
class MobileNumberNormalizerTest {

	// Given the recognised spellings of one number
	// When recognised
	// Then all give 94XXXXXXXXX
	@Test
	void reqFuncPdpa4_givenRecognisedSpellings_whenNormalising_thenInternationalForm() {
		for (String spelling : new String[] { "0712345678", "+94712345678", "94712345678", "712345678", " 071 234-5678 ",
				"+94-71 234 5678" }) {
			assertThat(MobileNumberNormalizer.recognise(spelling)).as(spelling).contains("94712345678");
			assertThat(MobileNumberNormalizer.forIndex(spelling)).as(spelling).isEqualTo("94712345678");
		}
	}

	// Given values that are not recognised mobile numbers
	// When recognised
	// Then empty, and forIndex falls back to the trimmed text with spaces, hyphens and one leading "+" removed
	@Test
	void reqFuncPdpa4_givenUnrecognisedValues_whenNormalising_thenEmptyAndFallbackIsCleanedText() {
		for (String value : new String[] { "", "abc", "0112345678", "07123", "+947123456789", "9471234567x" }) {
			assertThat(MobileNumberNormalizer.recognise(value)).as(value).isEqualTo(Optional.empty());
		}
		assertThat(MobileNumberNormalizer.recognise(null)).isEmpty();
		assertThat(MobileNumberNormalizer.forIndex("  +M-abc d  ")).isEqualTo("Mabcd");
		assertThat(MobileNumberNormalizer.forIndex("++94712")).isEqualTo("+94712");
		assertThat(MobileNumberNormalizer.forIndex("%99")).isEqualTo("%99");
	}

	// Given any 9 digits starting with 7
	// When spelled in the four forms
	// Then they all normalise to the same value
	@Property(tries = 200)
	void reqFuncPdpa4_givenAnyNineDigitNumber_whenSpelledInFourForms_thenOneValue(
			@ForAll @NumericChars @StringLength(8) String tail) {
		String bare = "7" + tail;
		String expected = "94" + bare;
		assertThat(MobileNumberNormalizer.forIndex("0" + bare)).isEqualTo(expected);
		assertThat(MobileNumberNormalizer.forIndex("+94" + bare)).isEqualTo(expected);
		assertThat(MobileNumberNormalizer.forIndex("94" + bare)).isEqualTo(expected);
		assertThat(MobileNumberNormalizer.forIndex(bare)).isEqualTo(expected);
	}
}
