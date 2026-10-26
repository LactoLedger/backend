package lk.lactoledger.farmer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.PhoneType;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.common.security.BankAccountProtector;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** No Spring context, no database: the repository and the protector are mocks (role annotations are not exercised). Traceability (SRS Appendix F): TC-BB-FARMCC-03, TC-BB-FARMCC-04. */
class FarmerBankDetailsServiceTest {

	private static final String STORED = "v1:stored-by-the-fake-protector";

	private final CallerScope scope = new CenterScope("center-X");
	private FarmerRepository repository;
	private BankAccountProtector protector;
	private FarmerCCService service;

	@BeforeEach
	void setUp() {
		repository = mock(FarmerRepository.class);
		protector = mock(BankAccountProtector.class);
		when(protector.protect(anyString(), anyString())).thenReturn(STORED);
		when(repository.updateBankDetails(any(), anyString(), anyString(), anyString(), anyString())).thenReturn(1);
		service = new FarmerCCService(repository, Clock.systemUTC(), protector);
		when(repository.lockAndReadErased(any(), anyString())).thenReturn(Optional.of(false));
	}

	private BankDetailsView add(String bank, String account, String holder) {
		return service.addBankDetails(scope, "farmer-1", bank, account, holder);
	}

	// ---- FARMCC.3 / TC-BB-FARMCC-03 validation ------------------------------------------------------------------------------

	// Given length boundaries for bank name (100), account number (50) and holder name (100)
	// When bank details are added
	// Then the boundary values are accepted and one more character is rejected
	@Test
	void reqFuncFarmcc3_givenLengthBoundaries_whenAddingBankDetails_thenLimitAcceptedAndOneOverRejected() {
		assertThat(add("b".repeat(100), "9".repeat(50), "h".repeat(100)).farmerId()).isEqualTo("farmer-1");
		assertThatThrownBy(() -> add("b".repeat(101), "1", "h")).isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> add("b", "9".repeat(51), "h")).isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> add("b", "1", "h".repeat(101))).isInstanceOf(InvalidRequestException.class);
	}

	// Given 50 characters that need 200 bytes in UTF-8
	// When bank details are added
	// Then they are rejected, because the encrypted value would not fit the column
	@Test
	void reqFuncFarmcc3_givenFiftyFourByteCharacters_whenAddingBankDetails_thenRejectedForSize() {
		String wide = "😀".repeat(50);
		assertThatThrownBy(() -> add("b", wide, "h")).isInstanceOf(InvalidRequestException.class);
		verifyNoInteractions(protector);
	}

	// Given null, empty and blank values in each position
	// When bank details are added
	// Then the generic InvalidRequestException, and nothing is encrypted or stored
	@Test
	void reqFuncFarmcc3_givenNullOrBlankValues_whenAddingBankDetails_thenInvalidRequestAndNothingStored() {
		String[] bad = { null, "", "   " };
		for (String value : bad) {
			assertThatThrownBy(() -> add(value, "1234", "holder")).isInstanceOf(InvalidRequestException.class);
			assertThatThrownBy(() -> add("bank", value, "holder")).isInstanceOf(InvalidRequestException.class);
			assertThatThrownBy(() -> add("bank", "1234", value)).isInstanceOf(InvalidRequestException.class);
		}
		verifyNoInteractions(protector);
		verify(repository, never()).updateBankDetails(any(), any(), any(), any(), any());
	}

	// Given padded values
	// When bank details are added
	// Then the stripped values are used, the account number is encrypted for that Farmer, and only the ciphertext
	//      reaches the repository
	@Test
	void reqFuncFarmcc3_givenPaddedValues_whenAddingBankDetails_thenStrippedAndOnlyCiphertextStored() {
		BankDetailsView view = add("  Fake Bank ", "  12345678901  ", " A. Holder ");

		verify(protector).protect("farmer-1", "12345678901");
		verify(repository).updateBankDetails(scope, "farmer-1", "Fake Bank", STORED, "A. Holder");
		assertThat(view.bankName()).isEqualTo("Fake Bank");
		assertThat(view.accountHolderName()).isEqualTo("A. Holder");
		assertThat(view.bankDisbursementEligible()).isTrue();
	}

	// Given a Farmer that is missing or at another center (the update matches no row)
	// When bank details are added
	// Then ResourceNotFoundException
	@Test
	void reqFuncFarmcc3_givenNoMatchingFarmer_whenAddingBankDetails_thenNotFound() {
		when(repository.updateBankDetails(any(), anyString(), anyString(), anyString(), anyString())).thenReturn(0);
		assertThatThrownBy(() -> add("bank", "1234", "holder")).isInstanceOf(ResourceNotFoundException.class);
	}

	// ---- masking ------------------------------------------------------------------------------------------

	// Given account numbers of 7, 8 and 12 characters
	// When bank details are added
	// Then 7 is fully masked, and 8 and 12 show only their last four characters
	@Test
	void reqFuncFarmcc3_givenSevenEightAndTwelveCharacters_whenMasking_thenOnlyLongNumbersShowLastFour() {
		assertThat(add("b", "1234567", "h").maskedAccountNumber()).isEqualTo("****");
		assertThat(add("b", "12345678", "h").maskedAccountNumber()).isEqualTo("****5678");
		assertThat(add("b", "123456789012", "h").maskedAccountNumber()).isEqualTo("****9012");
		assertThat(add("b", "1", "h").maskedAccountNumber()).isEqualTo("****");
	}

	// ---- eligibility --------------------------------------------------------------------------------------

	// Given a Farmer with bank details on file, one without, and one that is missing
	// When eligibility is asked
	// Then true, false, and ResourceNotFoundException
	@Test
	void reqFuncFarmcc3_givenBankOnFileOrNotOrMissing_whenAskingEligibility_thenTrueFalseOrNotFound() {
		when(repository.findBankEligibility(scope, "with")).thenReturn(Optional.of(true));
		when(repository.findBankEligibility(scope, "without")).thenReturn(Optional.of(false));
		when(repository.findBankEligibility(scope, "missing")).thenReturn(Optional.empty());

		assertThat(service.isBankEligible(scope, "with")).isTrue();
		assertThat(service.isBankEligible(scope, "without")).isFalse();
		assertThatThrownBy(() -> service.isBankEligible(scope, "missing")).isInstanceOf(ResourceNotFoundException.class);
	}

	// ---- FARMCC.4 / TC-BB-FARMCC-04 -----------------------------------------------------------------------------------------

	// Given SMARTPHONE and FEATURE_PHONE
	// When the phone type is updated
	// Then portal eligibility is true only for SMARTPHONE
	@Test
	void reqFuncFarmcc4_givenEachPhoneType_whenUpdating_thenPortalEligibleOnlyForSmartphone() {
		when(repository.updatePhoneType(any(), anyString(), any())).thenReturn(1);

		assertThat(service.updatePhoneType(scope, "f", PhoneType.SMARTPHONE).farmerPortalEligible()).isTrue();
		PhoneTypeView feature = service.updatePhoneType(scope, "f", PhoneType.FEATURE_PHONE);
		assertThat(feature.farmerPortalEligible()).isFalse();
		assertThat(feature.phoneType()).isEqualTo(PhoneType.FEATURE_PHONE);
	}

	// Given a null phone type
	// When the phone type is updated
	// Then InvalidRequestException and nothing is stored
	@Test
	void reqFuncFarmcc4_givenNullPhoneType_whenUpdating_thenInvalidRequest() {
		assertThatThrownBy(() -> service.updatePhoneType(scope, "f", null)).isInstanceOf(InvalidRequestException.class);
		verifyNoInteractions(repository);
	}

	// Given an update that matches no row, for a missing Farmer and for a Farmer already at that phone type
	// When the phone type is updated
	// Then the missing Farmer is ResourceNotFoundException and the same-value case is a successful no-op
	@Test
	void reqFuncFarmcc4_givenZeroRows_whenUpdating_thenMissingIs404AndSameValueIsOk() {
		when(repository.updatePhoneType(any(), anyString(), any())).thenReturn(0);
		when(repository.findById(scope, "missing")).thenReturn(Optional.empty());
		when(repository.findById(scope, "same")).thenReturn(Optional.of(new Farmer("same", "center-X", "0771234567",
				PhoneType.SMARTPHONE, false, (LocalDateTime) null)));

		assertThatThrownBy(() -> service.updatePhoneType(scope, "missing", PhoneType.SMARTPHONE))
				.isInstanceOf(ResourceNotFoundException.class);
		assertThat(service.updatePhoneType(scope, "same", PhoneType.SMARTPHONE).phoneType())
				.isEqualTo(PhoneType.SMARTPHONE);
		verify(repository, never()).markConsentCaptured(any(), eq("same"), any());
	}
}
