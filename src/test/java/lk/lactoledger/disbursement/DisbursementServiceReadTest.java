package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.collectioncenter.CollectionCenterService;
import lk.lactoledger.collectioncenter.DisbursementFrequency;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.Page;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.farmer.FarmerCCService;
import lk.lactoledger.ledger.LedgerService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;

/**
 * DisbursementService.list and get with a mocked repository (REQ-NF-PERF-1.4, REQ-FUNC-DISB.10, REQ-FUNC-AUTH.3; TBD-39).
 * The SQL filters and the scope are proved against a real database in DisbursementReadIntegrationTest. Fake values only.
 */
class DisbursementServiceReadTest {

	private static final CenterScope SCOPE = new CenterScope("center-1");

	private DisbursementRepository repository;
	private LedgerService ledger;
	private DisbursementService service;

	private static DisbursementView view(String id) {
		return new DisbursementView(id, "farmer-1", "staff-1", DisbursementMethod.CASH, new BigDecimal("10.00"),
				LocalDate.of(2026, 10, 25), DisbursementFrequency.MONTHLY, DisbursementStatus.CONFIRMED, null, null,
				null, null);
	}

	@BeforeEach
	void setUp() {
		repository = mock(DisbursementRepository.class);
		ledger = mock(LedgerService.class);
		service = new DisbursementService(mock(CollectionCenterService.class), mock(FarmerCCService.class), ledger,
				repository, mock(ProofStorage.class), mock(ProofFileValidator.class),
				mock(TransactionOperations.class), Clock.systemUTC());
	}

	// Given page 3 and limit 10
	// When listing
	// Then the repository gets limit 10 and offset 20, and the total is passed through to the page
	@Test
	void reqNfPerf14_givenPageThree_whenListing_thenOffsetIsTwentyAndTotalPassedThrough() {
		List<DisbursementView> rows = List.of(view("d-1"));
		when(repository.findViewPage(SCOPE, null, null, 10, 20)).thenReturn(rows);
		when(repository.countViews(SCOPE, null, null)).thenReturn(42L);

		Page<DisbursementView> result = service.list(SCOPE, null, null, 3, 10);

		assertThat(result.rows()).isEqualTo(rows);
		assertThat(result.total()).isEqualTo(42L);
		assertThat(result.page()).isEqualTo(3);
		assertThat(result.limit()).isEqualTo(10);
	}

	// Given page 0, limit 0 or limit 101
	// When listing
	// Then it is Invalid request and the repository is never asked
	@Test
	void reqNfPerf14_givenPageOrLimitOutOfBounds_whenListing_thenInvalidRequest() {
		assertThatThrownBy(() -> service.list(SCOPE, null, null, 0, 20)).isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> service.list(SCOPE, null, null, 1, 0)).isInstanceOf(InvalidRequestException.class);
		assertThatThrownBy(() -> service.list(SCOPE, null, null, 1, 101)).isInstanceOf(InvalidRequestException.class);
		verifyNoInteractions(repository);
	}

	// Given the largest allowed limit
	// When listing
	// Then it is accepted
	@Test
	void reqNfPerf14_givenLimitOneHundred_whenListing_thenAccepted() {
		assertThat(service.list(SCOPE, null, null, 1, 100).limit()).isEqualTo(100);
	}

	// Given a blank, an empty and a set farmerId
	// When listing
	// Then blank and empty mean no filter, and a set id is passed on with the status
	@Test
	void reqFuncDisb10_givenBlankOrSetFarmerId_whenListing_thenBlankIsNoFilter() {
		service.list(SCOPE, null, "  ", 1, 20);
		service.list(SCOPE, null, "", 1, 20);
		verify(repository, org.mockito.Mockito.times(2)).findViewPage(SCOPE, null, null, 20, 0);
		verify(repository, org.mockito.Mockito.times(2)).countViews(SCOPE, null, null);

		service.list(SCOPE, DisbursementStatus.DISPUTED, "farmer-9", 1, 20);
		verify(repository).findViewPage(SCOPE, DisbursementStatus.DISPUTED, "farmer-9", 20, 0);
		verify(repository).countViews(SCOPE, DisbursementStatus.DISPUTED, "farmer-9");
		verifyNoInteractions(ledger);
	}

	// Given an id the repository does not find (missing or in another center)
	// When getting it
	// Then it is Resource not found
	@Test
	void reqFuncAuth3_givenUnknownOrForeignId_whenGetting_thenNotFound() {
		when(repository.findView(SCOPE, "nope")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.get(SCOPE, "nope")).isInstanceOf(ResourceNotFoundException.class);
	}

	// Given an id in the caller's center
	// When getting it
	// Then the view is returned and the Ledger is never touched
	@Test
	void reqFuncDisb10_givenOwnId_whenGetting_thenViewReturnedWithoutLedger() {
		DisbursementView found = view("d-1");
		when(repository.findView(SCOPE, "d-1")).thenReturn(Optional.of(found));

		assertThat(service.get(SCOPE, "d-1")).isSameAs(found);
		verifyNoInteractions(ledger);
	}
}
