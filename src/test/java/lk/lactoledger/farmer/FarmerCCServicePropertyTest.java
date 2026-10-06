package lk.lactoledger.farmer;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.PhoneType;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.security.BankAccountProtector;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/** Property tests (jqwik) for the mobile number rule of REQ-FUNC-FARMCC.7. All values are fake. Traceability (SRS Appendix F): TC-BB-FARMCC-01, TC-BB-FARMCC-07. */
class FarmerCCServicePropertyTest {

	private static final List<Character> WHITESPACE = whitespaceChars();
	private static final String SAFE = "0123456789+-()abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";

	private final CallerScope scope = new CenterScope("center-X");

	/** Every char that String.isBlank treats as whitespace, found by scanning the whole BMP once. */
	private static List<Character> whitespaceChars() {
		List<Character> chars = new ArrayList<>();
		for (char c = 0; c < Character.MAX_VALUE; c++) {
			if (Character.isWhitespace(c)) {
				chars.add(c);
			}
		}
		return chars;
	}

	@Provide
	Arbitrary<String> whitespaceOnly() {
		return Arbitraries.of(WHITESPACE).list().ofMinSize(0).ofMaxSize(30)
				.map(list -> list.stream().map(String::valueOf).reduce("", String::concat));
	}

	/** A non-blank mobile number of 1..20 characters, with no whitespace at its ends. */
	@Provide
	Arbitrary<String> validCore() {
		return Arbitraries.strings().withChars(SAFE.toCharArray()).ofMinLength(1).ofMaxLength(20);
	}

	@Provide
	Arbitrary<String> tooLongCore() {
		return Arbitraries.strings().withChars(SAFE.toCharArray()).ofMinLength(21).ofMaxLength(40);
	}

	@Provide
	Arbitrary<String> padding() {
		return whitespaceOnly().map(s -> s.length() > 5 ? s.substring(0, 5) : s);
	}

	// Given any string made only of whitespace, the empty string included
	// When a Farmer is registered
	// Then MobileNumberRequiredException every time, and nothing is stored
	@Property(tries = 200)
	void reqFuncFarmcc7_givenAnyWhitespaceOnlyMobile_whenRegistering_thenAlwaysMobileNumberRequired(
			@ForAll("whitespaceOnly") String mobile) {
		FarmerRepository repository = mock(FarmerRepository.class);
		FarmerCCService service = new FarmerCCService(repository, Clock.systemUTC(), mock(BankAccountProtector.class));

		assertThatThrownBy(() -> service.registerFarmer(scope, mobile, PhoneType.SMARTPHONE, null))
				.isInstanceOf(MobileNumberRequiredException.class);
		verifyNoInteractions(repository);
	}

	// Given any non-blank mobile number of 1 to 20 characters, with any whitespace around it
	// When a Farmer is registered
	// Then it is accepted and stored trimmed
	@Property(tries = 200)
	void reqFuncFarmcc1_givenAnyNonBlankMobileUpToTwentyChars_whenRegistering_thenAcceptedAndTrimmed(
			@ForAll("validCore") String core, @ForAll("padding") String left, @ForAll("padding") String right) {
		FarmerRepository repository = mock(FarmerRepository.class);
		FarmerCCService service = new FarmerCCService(repository, Clock.systemUTC(), mock(BankAccountProtector.class));

		service.registerFarmer(scope, left + core + right, PhoneType.FEATURE_PHONE, null);

		verify(repository).insert(scope, new NewFarmer(core, PhoneType.FEATURE_PHONE, null));
	}

	// Given any non-blank mobile number of 21 to 40 characters
	// When a Farmer is registered
	// Then InvalidRequestException every time, and nothing is stored
	@Property(tries = 100)
	void reqFuncFarmcc1_givenAnyMobileOverTwentyChars_whenRegistering_thenAlwaysInvalidRequest(
			@ForAll("tooLongCore") String core) {
		FarmerRepository repository = mock(FarmerRepository.class);
		FarmerCCService service = new FarmerCCService(repository, Clock.systemUTC(), mock(BankAccountProtector.class));

		assertThatThrownBy(() -> service.registerFarmer(scope, core, PhoneType.SMARTPHONE, null))
				.isInstanceOf(InvalidRequestException.class);
		verifyNoInteractions(repository);
	}
}
