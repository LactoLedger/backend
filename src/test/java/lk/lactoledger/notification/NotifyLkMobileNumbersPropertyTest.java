package lk.lactoledger.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/** Mobile number normalization (ASSUMPTION A2, SRS 4.4 format 9471XXXXXXX). Traceability: TC-BB-SMS-02. */
class NotifyLkMobileNumbersPropertyTest {

	@Provide
	Arbitrary<String> validNumbers() {
		Arbitrary<String> prefix = Arbitraries.of("0", "94", "+94", "");
		Arbitrary<String> rest = Arbitraries.strings().numeric().ofLength(8).map(d -> "7" + d);
		Arbitrary<List<String>> separators = Arbitraries.of("", "", " ", "-").list().ofSize(12);
		return Combinators.combine(prefix, rest, separators).as((p, r, seps) -> {
			String plain = p + r;
			StringBuilder sb = new StringBuilder();
			for (int i = 0; i < plain.length(); i++) {
				sb.append(seps.get(i)).append(plain.charAt(i));
			}
			return sb.toString();
		});
	}

	@Provide
	Arbitrary<String> invalidNumbers() {
		Arbitrary<String> withLetter = Combinators.combine(Arbitraries.strings().numeric().ofMaxLength(6),
				Arbitraries.strings().alpha().ofMinLength(1).ofMaxLength(2),
				Arbitraries.strings().numeric().ofMaxLength(6)).as((a, l, b) -> a + l + b);
		Arbitrary<String> wrongLength = Arbitraries.oneOf(Arbitraries.strings().numeric().ofMaxLength(8),
				Arbitraries.strings().numeric().ofMinLength(12).ofMaxLength(20));
		return Arbitraries.oneOf(withLetter, wrongLength);
	}

	// Given a generated valid local or international number with random spaces, hyphens and optional +
	// When normalized
	// Then the result is 94 followed by 9 digits, and normalizing it again changes nothing
	@Property
	void reqFuncSms2_givenValidFormats_whenNormalized_thenNotifyLkFormatAndIdempotent(
			@ForAll("validNumbers") String stored) {
		String normalized = NotifyLkMobileNumbers.normalize(stored).orElseThrow();

		assertThat(normalized).matches("^94[0-9]{9}$");
		assertThat(NotifyLkMobileNumbers.normalize(normalized)).contains(normalized);
	}

	// Given strings with letters or wrong lengths
	// When normalized
	// Then the result is empty
	@Property
	void reqFuncSms2_givenLettersOrWrongLength_whenNormalized_thenEmpty(@ForAll("invalidNumbers") String stored) {
		assertThat(NotifyLkMobileNumbers.normalize(stored)).isEmpty();
	}
}
