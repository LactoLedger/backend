package lk.lactoledger.farmer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.PhoneType;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.Page;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.common.security.BankAccountProtector;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * No Spring context, no database: the repository is a mock (role annotations are not exercised).
 * Traceability (SRS Appendix F): REQ-NF-PERF-1.4 (TC-PERF-04); REQ-FUNC-FARMCC.1 for the contact-details update.
 */
class FarmerReadServiceTest {

	private final CallerScope scope = new CenterScope("center-X");
	private FarmerRepository repository;
	private FarmerCCService service;

	@BeforeEach
	void setUp() {
		repository = mock(FarmerRepository.class);
		service = new FarmerCCService(repository, Clock.systemUTC(), mock(BankAccountProtector.class));
		when(repository.findPage(any(), any(), any(), any(), anyInt(), anyInt()))
				.thenReturn(new Page<>(List.of(), 0, 1, 20));
	}

	private static FarmerDetail detail() {
		return new FarmerDetail("f1", "center-X", "0771234567", PhoneType.SMARTPHONE, "Near the well", false, null,
				false, null, null, false, true);
	}

	// ---- search escaping ----------------------------------------------------------------------------------

	// Given a prefix made only of %, _ and \
	// When it is escaped for LIKE
	// Then every character is escaped, so the prefix can only match itself
	@Test
	void reqNfPerf14_givenOnlyWildcardsAndEscapeCharacters_whenEscaping_thenEveryCharacterEscaped() {
		assertThat(FarmerRepository.escapeLike("%")).isEqualTo("\\%");
		assertThat(FarmerRepository.escapeLike("_")).isEqualTo("\\_");
		assertThat(FarmerRepository.escapeLike("\\")).isEqualTo("\\\\");
		assertThat(FarmerRepository.escapeLike("%_\\%")).isEqualTo("\\%\\_\\\\\\%");
		assertThat(FarmerRepository.escapeLike("0771")).isEqualTo("0771");
	}

	// Given a search of 20 and of 21 characters, padded, blank and null
	// When the Farmers are listed
	// Then 20 is accepted (stripped), 21 is rejected, and blank or null means no search
	@Test
	void reqNfPerf14_givenSearchBoundaries_whenListing_thenTwentyAcceptedAndTwentyOneRejected() {
		service.listFarmers(scope, "  " + "7".repeat(20) + " ", null, null, 1, 20);
		verify(repository).findPage(scope, "7".repeat(20), FarmerSortField.CREATED_AT, SortDirection.DESC, 1, 20);
		assertThatThrownBy(() -> service.listFarmers(scope, "7".repeat(21), null, null, 1, 20))
				.isInstanceOf(InvalidRequestException.class);
		service.listFarmers(scope, "   ", null, null, 1, 20);
		service.listFarmers(scope, null, null, null, 1, 20);
		verify(repository, org.mockito.Mockito.times(2)).findPage(scope, null, FarmerSortField.CREATED_AT,
				SortDirection.DESC, 1, 20);
	}

	// ---- sort, order, paging ------------------------------------------------------------------------------

	// Given the allowed and unknown sort and order values
	// When the Farmers are listed
	// Then allowed values reach the repository as enums, and anything else is rejected before the repository
	@Test
	void reqNfPerf14_givenSortAndOrderValues_whenListing_thenOnlyClosedSetAccepted() {
		service.listFarmers(scope, null, "mobileNumber", "asc", 2, 10);
		verify(repository).findPage(scope, null, FarmerSortField.MOBILE_NUMBER, SortDirection.ASC, 2, 10);
		service.listFarmers(scope, null, "createdAt", "desc", 1, 10);
		for (String bad : new String[] { "MOBILENUMBER", "mobile_number", "ledger_balance", "", "createdAt; DROP" }) {
			assertThatThrownBy(() -> service.listFarmers(scope, null, bad, null, 1, 10))
					.isInstanceOf(InvalidRequestException.class);
		}
		for (String bad : new String[] { "ASC", "up", "", "desc;" }) {
			assertThatThrownBy(() -> service.listFarmers(scope, null, null, bad, 1, 10))
					.isInstanceOf(InvalidRequestException.class);
		}
	}

	// Given page and limit at and beyond their bounds
	// When the Farmers are listed
	// Then page 1 and limit 1 and 100 are accepted; page 0, limit 0 and limit 101 are rejected
	@Test
	void reqNfPerf14_givenPageAndLimitBoundaries_whenListing_thenOutOfRangeRejected() {
		service.listFarmers(scope, null, null, null, 1, 1);
		service.listFarmers(scope, null, null, null, 1, 100);
		assertThatThrownBy(() -> service.listFarmers(scope, null, null, null, 0, 20))
				.isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> service.listFarmers(scope, null, null, null, 1, 0))
				.isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> service.listFarmers(scope, null, null, null, 1, 101))
				.isInstanceOf(InvalidRequestException.class);
	}

	// ---- detail and contact details -----------------------------------------------------------------------

	// Given a Farmer that is missing or at another center
	// When the detail is requested
	// Then ResourceNotFoundException
	@Test
	void reqNfPerf14_givenMissingFarmer_whenGettingDetail_thenNotFound() {
		when(repository.findDetail(scope, "none")).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.getFarmer(scope, "none")).isInstanceOf(ResourceNotFoundException.class);
	}

	// Given padded, blank and null contact details
	// When they are updated
	// Then the stripped value, and NULL for blank and null, reach the repository
	@Test
	void reqFuncFarmcc1_givenPaddedBlankAndNullContactDetails_whenUpdating_thenStrippedOrNull() {
		when(repository.updateContactDetails(any(), anyString(), any())).thenReturn(1);
		when(repository.findDetail(scope, "f1")).thenReturn(Optional.of(detail()));

		service.updateContactDetails(scope, "f1", "  Near the well  ");
		verify(repository).updateContactDetails(scope, "f1", "Near the well");
		service.updateContactDetails(scope, "f1", "   ");
		service.updateContactDetails(scope, "f1", null);
		verify(repository, org.mockito.Mockito.times(2)).updateContactDetails(scope, "f1", null);
	}

	// Given contact details of 255 and 256 characters
	// When they are updated
	// Then 255 is accepted and 256 is rejected before any write
	@Test
	void reqFuncFarmcc1_givenContactDetailsBoundaries_whenUpdating_then255AcceptedAnd256Rejected() {
		when(repository.updateContactDetails(any(), anyString(), any())).thenReturn(1);
		when(repository.findDetail(scope, "f1")).thenReturn(Optional.of(detail()));
		service.updateContactDetails(scope, "f1", "c".repeat(255));

		FarmerRepository untouched = mock(FarmerRepository.class);
		FarmerCCService strict = new FarmerCCService(untouched, Clock.systemUTC(), mock(BankAccountProtector.class));
		assertThatThrownBy(() -> strict.updateContactDetails(scope, "f1", "c".repeat(256)))
				.isInstanceOf(InvalidRequestException.class);
		verifyNoInteractions(untouched);
	}

	// Given an update that matches no row and a re-read that finds nothing
	// When contact details are updated
	// Then ResourceNotFoundException; and a same-value update (0 rows, Farmer present) succeeds
	@Test
	void reqFuncFarmcc1_givenZeroRows_whenUpdatingContactDetails_thenMissingIs404AndUnchangedIsOk() {
		when(repository.updateContactDetails(any(), anyString(), any())).thenReturn(0);
		when(repository.findDetail(scope, "missing")).thenReturn(Optional.empty());
		when(repository.findDetail(scope, "same")).thenReturn(Optional.of(detail()));

		assertThatThrownBy(() -> service.updateContactDetails(scope, "missing", "x"))
				.isInstanceOf(ResourceNotFoundException.class);
		assertThat(service.updateContactDetails(scope, "same", "x").farmerId()).isEqualTo("f1");
	}
}
