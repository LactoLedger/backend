package lk.lactoledger.farmer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.PhoneType;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.security.BankAccountProtector;
import lk.lactoledger.common.ResourceNotFoundException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** No Spring context, no database: the repository is a mock, so the role annotations are not exercised here. Traceability (SRS Appendix F): TC-BB-FARMCC-01, TC-BB-FARMCC-02, TC-BB-FARMCC-07. */
class FarmerCCServiceTest {

	private static final Instant NOW = Instant.parse("2026-10-07T04:30:15.789Z");
	private static final LocalDateTime NOW_TRUNCATED = LocalDateTime.of(2026, 10, 7, 4, 30, 15);

	private final CallerScope scope = new CenterScope("center-X");
	private FarmerRepository repository;
	private FarmerCCService service;

	@BeforeEach
	void setUp() {
		repository = mock(FarmerRepository.class);
		service = new FarmerCCService(repository, Clock.fixed(NOW, ZoneOffset.UTC), mock(BankAccountProtector.class));
		when(repository.lockAndReadErased(any(), org.mockito.ArgumentMatchers.anyString())).thenReturn(Optional.of(false));
	}

	private static Farmer farmer(boolean consent, LocalDateTime timestamp) {
		return new Farmer("farmer-1", "center-X", "0771234567", PhoneType.FEATURE_PHONE, consent, timestamp);
	}

	// ---- FARMCC.7 / TC-BB-FARMCC-07 -----------------------------------------------------------------------------------------

	// Given a null, empty and whitespace-only mobile number
	// When a Farmer is registered
	// Then MobileNumberRequiredException with the exact text, and nothing is stored
	@Test
	void reqFuncFarmcc7_givenNullEmptyOrBlankMobile_whenRegistering_thenMobileNumberRequired() {
		for (String mobile : new String[] { null, "", " ", "   ", "\t\n", " " }) {
			assertThatThrownBy(() -> service.registerFarmer(scope, mobile, PhoneType.SMARTPHONE, null))
					.isInstanceOf(MobileNumberRequiredException.class)
					.hasMessage("Registered mobile number is required");
		}
		verifyNoInteractions(repository);
	}

	// Given a valid mobile number but no phone type
	// When a Farmer is registered
	// Then InvalidRequestException, and nothing is stored
	@Test
	void reqFuncFarmcc1_givenNoPhoneType_whenRegistering_thenInvalidRequest() {
		assertThatThrownBy(() -> service.registerFarmer(scope, "0771234567", null, null))
				.isInstanceOf(InvalidRequestException.class);
		verifyNoInteractions(repository);
	}

	// Given a mobile number of 20 and of 21 characters, and contact details of 255 and 256 characters
	// When a Farmer is registered
	// Then 20 and 255 are accepted and 21 and 256 are rejected as invalid
	@Test
	void reqFuncFarmcc1_givenLengthBoundaries_whenRegistering_thenAtMostTwentyAndTwoFiftyFiveAccepted() {
		when(repository.insert(any(), any())).thenReturn(farmer(false, null));
		service.registerFarmer(scope, "1".repeat(20), PhoneType.SMARTPHONE, "c".repeat(255));
		assertThatThrownBy(() -> service.registerFarmer(scope, "1".repeat(21), PhoneType.SMARTPHONE, null))
				.isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> service.registerFarmer(scope, "1", PhoneType.SMARTPHONE, "c".repeat(256)))
				.isInstanceOf(InvalidRequestException.class);
	}

	// ---- FARMCC.1 / TC-BB-FARMCC-01 -----------------------------------------------------------------------------------------

	// Given a mobile number and contact details with surrounding whitespace
	// When a Farmer is registered by a caller of Collection Center X
	// Then the repository receives the caller's own scope and the trimmed values
	@Test
	void reqFuncFarmcc1_givenPaddedInput_whenRegistering_thenTrimmedValuesAndCallerScopePassedDown() {
		when(repository.insert(any(), any())).thenReturn(farmer(false, null));

		service.registerFarmer(scope, "  0771234567 \n", PhoneType.FEATURE_PHONE, "  Near the well  ");

		ArgumentCaptor<NewFarmer> captured = ArgumentCaptor.forClass(NewFarmer.class);
		verify(repository).insert(org.mockito.ArgumentMatchers.same(scope), captured.capture());
		assertThat(captured.getValue()).isEqualTo(new NewFarmer("0771234567", PhoneType.FEATURE_PHONE, "Near the well"));
	}

	// Given blank contact details
	// When a Farmer is registered
	// Then no contact details are stored (null), not an empty string
	@Test
	void reqFuncFarmcc1_givenBlankContactDetails_whenRegistering_thenStoredAsNull() {
		when(repository.insert(any(), any())).thenReturn(farmer(false, null));

		service.registerFarmer(scope, "0771234567", PhoneType.SMARTPHONE, "   ");

		ArgumentCaptor<NewFarmer> captured = ArgumentCaptor.forClass(NewFarmer.class);
		verify(repository).insert(org.mockito.ArgumentMatchers.same(scope), captured.capture());
		assertThat(captured.getValue().contactDetails()).isNull();
	}

	// ---- FARMCC.2 / TC-BB-FARMCC-02 -----------------------------------------------------------------------------------------

	// Given the server clock reads 04:30:15.789
	// When consent is recorded
	// Then the repository gets the clock reading truncated to the second, and the re-read record is returned
	@Test
	void reqFuncFarmcc2_givenFixedClock_whenRecordingConsent_thenServerTimeTruncatedToSecondsIsStored() {
		Farmer after = farmer(true, NOW_TRUNCATED);
		when(repository.markConsentCaptured(scope, "farmer-1", NOW_TRUNCATED)).thenReturn(1);
		when(repository.findById(scope, "farmer-1")).thenReturn(Optional.of(after));

		assertThat(service.recordConsent(scope, "farmer-1")).isSameAs(after);
		verify(repository).markConsentCaptured(scope, "farmer-1", NOW_TRUNCATED);
	}

	// Given a Farmer whose consent was already captured earlier
	// When consent is recorded again
	// Then the stored record comes back unchanged (idempotent), with the original timestamp
	@Test
	void reqFuncFarmcc2_givenConsentAlreadyCaptured_whenRecordingAgain_thenOriginalRecordReturned() {
		Farmer original = farmer(true, LocalDateTime.of(2026, 10, 1, 8, 0, 0));
		when(repository.markConsentCaptured(scope, "farmer-1", NOW_TRUNCATED)).thenReturn(0);
		when(repository.findById(scope, "farmer-1")).thenReturn(Optional.of(original));

		assertThat(service.recordConsent(scope, "farmer-1").consentTimestamp())
				.isEqualTo(LocalDateTime.of(2026, 10, 1, 8, 0, 0));
	}

	// Given a Farmer that is missing or at another center (the repository finds nothing)
	// When consent is recorded
	// Then ResourceNotFoundException
	@Test
	void reqFuncFarmcc2_givenMissingOrOtherCenterFarmer_whenRecordingConsent_thenNotFound() {
		when(repository.markConsentCaptured(any(), any(), any())).thenReturn(0);
		when(repository.findById(any(), any())).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.recordConsent(scope, "nobody")).isInstanceOf(ResourceNotFoundException.class);
	}

	// ---- FARMCC.2 / TC-BB-FARMCC-02 gate ------------------------------------------------------------------------------------

	// Given no Farmer, a Farmer without consent, a flag without timestamp, and a complete Farmer
	// When the gate is applied
	// Then only the complete one passes; the other three fail with the same exception
	@Test
	void reqFuncFarmcc2_givenIncompleteOrMissingFarmer_whenRequiringRegisteredFarmer_thenSameExceptionOtherwiseOk() {
		when(repository.findById(scope, "missing")).thenReturn(Optional.empty());
		when(repository.findById(scope, "no-consent")).thenReturn(Optional.of(farmer(false, null)));
		when(repository.findById(scope, "no-timestamp")).thenReturn(Optional.of(farmer(true, null)));
		when(repository.findById(scope, "complete")).thenReturn(Optional.of(farmer(true, NOW_TRUNCATED)));

		for (String id : new String[] { "missing", "no-consent", "no-timestamp" }) {
			assertThatThrownBy(() -> service.requireRegisteredFarmer(scope, id))
					.isInstanceOf(FarmerNotRegisteredException.class)
					.hasMessage("Farmer not found or registration incomplete");
		}
		assertThat(service.requireRegisteredFarmer(scope, "complete"))
				.isEqualTo(new RegisteredFarmer("farmer-1", "center-X", "0771234567"));
		verify(repository, never()).markConsentCaptured(any(), any(), any());
	}
}
