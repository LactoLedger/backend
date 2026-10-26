package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.collectioncenter.CollectionCenterService;
import lk.lactoledger.collectioncenter.DisbursementFrequency;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.farmer.FarmerCCService;
import lk.lactoledger.ledger.InsufficientLedgerBalanceException;
import lk.lactoledger.ledger.LedgerService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/**
 * DisbursementService with mocked collaborators (REQ-FUNC-DISB.1, .2, .11; SRS Appendix C.3 steps 1 to 3; INV-04,
 * INV-05). Fake ids and amounts only. The Ledger mock proves the service only ever asks the pre-check question and
 * never locks or mutates the Ledger.
 * Traceability (SRS Appendix F): TC-BB-DISB-01, TC-BB-DISB-02, TC-BB-DISB-11, TC-WB-DISB-01, TC-WB-DISB-02.
 */
class DisbursementServiceTest {

	private static final CenterScope SCOPE = new CenterScope("center-1");
	private static final LocalDate DATE = LocalDate.of(2026, 10, 24);

	private CollectionCenterService centers;
	private FarmerCCService farmers;
	private LedgerService ledger;
	private DisbursementRepository repository;
	private DisbursementService service;

	private static BigDecimal d(String value) {
		return new BigDecimal(value);
	}

	private static DisbursementRequest request(DisbursementMethod method, String amount) {
		return new DisbursementRequest("farmer-1", method, amount == null ? null : d(amount), DATE,
				DisbursementFrequency.MONTHLY);
	}

	@BeforeEach
	void setUp() {
		centers = mock(CollectionCenterService.class);
		farmers = mock(FarmerCCService.class);
		ledger = mock(LedgerService.class);
		repository = mock(DisbursementRepository.class);
		service = new DisbursementService(centers, farmers, ledger, repository, mock(ProofStorage.class),
				mock(ProofFileValidator.class), mock(org.springframework.transaction.support.TransactionOperations.class),
				java.time.Clock.systemUTC());
		when(centers.findDisbursementFrequency(SCOPE)).thenReturn(DisbursementFrequency.MONTHLY);
		when(repository.insert(any(), any())).thenReturn("disbursement-1");
		when(repository.findById(SCOPE, "disbursement-1")).thenAnswer(invocation -> Optional.of(created()));
	}

	private static Disbursement created() {
		return new Disbursement("disbursement-1", "farmer-1", "staff-1", DisbursementMethod.CASH, d("1500.00"), DATE,
				DisbursementFrequency.MONTHLY, DisbursementStatus.INITIATED, null);
	}

	private void bankDetailsOnFile(boolean onFile) {
		when(farmers.isBankEligible(SCOPE, "farmer-1")).thenReturn(onFile);
	}

	private void enoughBalance(boolean enough) {
		when(ledger.wouldGoNegative(any(), any(), any())).thenReturn(!enough);
	}

	private void assertNothingWritten() {
		verify(repository, never()).insert(any(), any());
	}

	private void assertLedgerOnlyAsked() {
		assertThat(mockingDetails(ledger).getInvocations()).extracting(i -> i.getMethod().getName())
				.allMatch("wouldGoNegative"::equals);
	}

	// Given a Farmer with bank details, enough balance and the center's cadence
	// When a BANK Disbursement is created
	// Then cadence -> eligibility -> pre-check -> insert -> read-back run in that order with exact arguments, the amount
	//      is stored at scale 2, and the response is the stored INITIATED record
	@Test
	void reqFuncDisb1_givenBankWithDetailsAndBalance_whenCreating_thenOrderedStepsAndInitiatedRecord() {
		bankDetailsOnFile(true);
		enoughBalance(true);

		DisbursementResponse response = service.createDisbursement(SCOPE, "staff-1",
				request(DisbursementMethod.BANK, "1500"));

		InOrder order = inOrder(centers, farmers, ledger, repository);
		order.verify(centers).findDisbursementFrequency(SCOPE);
		order.verify(farmers).requireNotErased(SCOPE, "farmer-1");
		order.verify(farmers).isBankEligible(SCOPE, "farmer-1");
		order.verify(ledger).wouldGoNegative(SCOPE, "farmer-1", d("1500.00"));
		order.verify(repository).insert(SCOPE, new NewDisbursement("farmer-1", "staff-1", DisbursementMethod.BANK,
				d("1500.00"), DATE, DisbursementFrequency.MONTHLY));
		order.verify(repository).findById(SCOPE, "disbursement-1");
		assertThat(response).isEqualTo(created().toResponse());
		assertThat(response.status()).isEqualTo(DisbursementStatus.INITIATED);
		assertThat(response.amount().scale()).isEqualTo(2);
	}

	// Given any accepted Disbursement
	// When the service finishes
	// Then the Ledger was only asked wouldGoNegative (no lock, no apply: INV-05, DISB.1 Gherkin)
	@Test
	void reqFuncDisb1_givenAcceptedDisbursement_whenCreated_thenLedgerOnlyAskedWouldGoNegative() {
		enoughBalance(true);

		service.createDisbursement(SCOPE, "staff-1", request(DisbursementMethod.CASH, "10.00"));

		verify(ledger).wouldGoNegative(SCOPE, "farmer-1", d("10.00"));
		verifyNoMoreInteractions(ledger);
		assertLedgerOnlyAsked();
	}

	// Given a Farmer with no bank details
	// When a BANK Disbursement is requested
	// Then FarmerNotBankEligibleException with the fixed text, and the Ledger and the repository are never touched
	@Test
	void reqFuncDisb2_givenBankWithoutDetails_whenCreating_thenRejectedAndNothingWritten() {
		bankDetailsOnFile(false);

		assertThatThrownBy(() -> service.createDisbursement(SCOPE, "staff-1", request(DisbursementMethod.BANK, "5.00")))
				.isInstanceOf(FarmerNotBankEligibleException.class)
				.hasMessage("Farmer is not eligible for Bank Disbursement");
		verifyNoInteractions(ledger, repository);
	}

	// Given a Farmer with no bank details
	// When a CASH Disbursement is requested
	// Then the eligibility call is skipped and the Disbursement is accepted
	@Test
	void reqFuncDisb2_givenCashWithoutDetails_whenCreating_thenEligibilityNotCalledAndAccepted() {
		enoughBalance(true);

		service.createDisbursement(SCOPE, "staff-1", request(DisbursementMethod.CASH, "5.00"));

		verify(farmers, never()).isBankEligible(any(), any());
		verify(repository).insert(any(), any());
	}

	// Given an amount larger than the balance
	// When creating
	// Then InsufficientLedgerBalanceException (409 text) and no insert (INV-04)
	@Test
	void reqFuncDisb1_givenAmountOverBalance_whenCreating_thenInsufficientAndNothingInserted() {
		enoughBalance(false);

		assertThatThrownBy(() -> service.createDisbursement(SCOPE, "staff-1", request(DisbursementMethod.CASH, "100.01")))
				.isInstanceOf(InsufficientLedgerBalanceException.class)
				.hasMessage("Disbursement amount exceeds available Ledger balance");
		assertNothingWritten();
	}

	// Given an amount equal to the balance (the pre-check says it would not go negative)
	// When creating
	// Then accepted: the boundary is inclusive
	@Test
	void reqFuncDisb1_givenAmountEqualToBalance_whenCreating_thenAccepted() {
		enoughBalance(true);

		DisbursementResponse response = service.createDisbursement(SCOPE, "staff-1",
				request(DisbursementMethod.CASH, "100.00"));

		assertThat(response.status()).isEqualTo(DisbursementStatus.INITIATED);
		verify(repository).insert(any(), any());
	}

	// Given a request whose frequencyContext differs from the center's cadence
	// When creating
	// Then InvalidRequestException, and no Farmer, Ledger or repository call follows
	@Test
	void reqFuncDisb11_givenCadenceMismatch_whenCreating_thenInvalidRequestAndNothingElseCalled() {
		when(centers.findDisbursementFrequency(SCOPE)).thenReturn(DisbursementFrequency.WEEKLY);

		assertThatThrownBy(() -> service.createDisbursement(SCOPE, "staff-1", request(DisbursementMethod.BANK, "5.00")))
				.isInstanceOf(InvalidRequestException.class).hasMessage("Invalid request");
		verifyNoInteractions(farmers, ledger, repository);
	}

	// Given a center with a WEEKLY cadence
	// When a WEEKLY request is created
	// Then it is accepted and stored with WEEKLY
	@Test
	void reqFuncDisb11_givenWeeklyCenterAndWeeklyRequest_whenCreating_thenAcceptedWithWeekly() {
		when(centers.findDisbursementFrequency(SCOPE)).thenReturn(DisbursementFrequency.WEEKLY);
		enoughBalance(true);

		service.createDisbursement(SCOPE, "staff-1", new DisbursementRequest("farmer-1", DisbursementMethod.CASH,
				d("5.00"), DATE, DisbursementFrequency.WEEKLY));

		verify(repository).insert(SCOPE, new NewDisbursement("farmer-1", "staff-1", DisbursementMethod.CASH,
				d("5.00"), DATE, DisbursementFrequency.WEEKLY));
	}

	// Given invalid amounts: null, zero, negative, 3 decimals, 14 integer digits, a huge exponent
	// When creating
	// Then InvalidRequestException before any collaborator is called (the Ledger would throw IllegalArgumentException)
	@Test
	void reqFuncDisb1_givenInvalidAmount_whenCreating_thenInvalidRequestBeforeAnyCollaborator() {
		for (String amount : new String[] { null, "0", "0.00", "-1.00", "1.001", "10000000000000.00", "1E+20",
				"0.001" }) {
			assertThatThrownBy(() -> service.createDisbursement(SCOPE, "staff-1",
					request(DisbursementMethod.BANK, amount))).as("amount %s", amount)
					.isInstanceOf(InvalidRequestException.class);
		}
		verifyNoInteractions(centers, farmers, ledger, repository);
	}

	// Given the largest amount DECIMAL(15,2) holds, and an amount written with trailing zeros
	// When creating
	// Then both are accepted, at scale 2
	@Test
	void reqFuncDisb1_givenLargestAndTrailingZeroAmounts_whenCreating_thenAcceptedAtScaleTwo() {
		enoughBalance(true);

		service.createDisbursement(SCOPE, "staff-1", request(DisbursementMethod.CASH, "9999999999999.99"));
		service.createDisbursement(SCOPE, "staff-1", request(DisbursementMethod.CASH, "2.500"));

		verify(ledger).wouldGoNegative(SCOPE, "farmer-1", d("9999999999999.99"));
		verify(ledger).wouldGoNegative(SCOPE, "farmer-1", d("2.50"));
	}

	// Given a null request, a blank farmerId, and a null method, date or frequencyContext
	// When creating
	// Then InvalidRequestException and nothing is called
	@Test
	void reqFuncDisb1_givenMissingFields_whenCreating_thenInvalidRequestAndNothingCalled() {
		List<DisbursementRequest> bad = java.util.Arrays.asList(null,
				new DisbursementRequest(" ", DisbursementMethod.CASH, d("1.00"), DATE, DisbursementFrequency.MONTHLY),
				new DisbursementRequest(null, DisbursementMethod.CASH, d("1.00"), DATE, DisbursementFrequency.MONTHLY),
				new DisbursementRequest("farmer-1", null, d("1.00"), DATE, DisbursementFrequency.MONTHLY),
				new DisbursementRequest("farmer-1", DisbursementMethod.CASH, d("1.00"), null,
						DisbursementFrequency.MONTHLY),
				new DisbursementRequest("farmer-1", DisbursementMethod.CASH, d("1.00"), DATE, null));
		for (DisbursementRequest request : bad) {
			assertThatThrownBy(() -> service.createDisbursement(SCOPE, "staff-1", request))
					.isInstanceOf(InvalidRequestException.class);
		}
		verifyNoInteractions(centers, farmers, ledger, repository);
	}

	// Given a Farmer that is missing or in another center
	// When creating CASH (the pre-check throws) and BANK (the eligibility call throws)
	// Then ResourceNotFoundException both times, and nothing is inserted
	@Test
	void reqFuncDisb1_givenMissingOrForeignFarmer_whenCreating_thenResourceNotFoundAndNothingInserted() {
		when(ledger.wouldGoNegative(any(), any(), any())).thenThrow(new ResourceNotFoundException());
		when(farmers.isBankEligible(SCOPE, "farmer-1")).thenThrow(new ResourceNotFoundException());

		assertThatThrownBy(() -> service.createDisbursement(SCOPE, "staff-1", request(DisbursementMethod.CASH, "1.00")))
				.isInstanceOf(ResourceNotFoundException.class);
		assertThatThrownBy(() -> service.createDisbursement(SCOPE, "staff-1", request(DisbursementMethod.BANK, "1.00")))
				.isInstanceOf(ResourceNotFoundException.class);
		assertNothingWritten();
	}

	// Given a request that is wrong in several ways at once
	// When creating
	// Then the first failing check in the fixed order wins: shape, then cadence, then bank eligibility, then balance
	@Test
	void reqFuncDisb1_givenSeveralFailures_whenCreating_thenFixedCheckOrder() {
		when(centers.findDisbursementFrequency(SCOPE)).thenReturn(DisbursementFrequency.WEEKLY);
		bankDetailsOnFile(false);
		enoughBalance(false);

		assertThatThrownBy(() -> service.createDisbursement(SCOPE, "staff-1", request(DisbursementMethod.BANK, "0")))
				.isInstanceOf(InvalidRequestException.class);
		verifyNoInteractions(centers);

		assertThatThrownBy(() -> service.createDisbursement(SCOPE, "staff-1", request(DisbursementMethod.BANK, "5.00")))
				.isInstanceOf(InvalidRequestException.class);
		verifyNoInteractions(farmers);

		when(centers.findDisbursementFrequency(SCOPE)).thenReturn(DisbursementFrequency.MONTHLY);
		assertThatThrownBy(() -> service.createDisbursement(SCOPE, "staff-1", request(DisbursementMethod.BANK, "5.00")))
				.isInstanceOf(FarmerNotBankEligibleException.class);
		verifyNoInteractions(ledger);

		bankDetailsOnFile(true);
		assertThatThrownBy(() -> service.createDisbursement(SCOPE, "staff-1", request(DisbursementMethod.BANK, "5.00")))
				.isInstanceOf(InsufficientLedgerBalanceException.class);
		assertNothingWritten();
	}

	// Given the records of this package
	// When printing them
	// Then no id and no amount appears
	@Test
	void givenDisbursementRecords_whenPrinted_thenNoIdOrAmount() {
		DisbursementRequest request = request(DisbursementMethod.BANK, "1234.56");
		assertThat(request.toString()).doesNotContain("farmer-1", "1234.56");
		assertThat(created().toString()).doesNotContain("farmer-1", "disbursement-1", "1500");
		assertThat(created().toResponse().toString()).doesNotContain("farmer-1", "disbursement-1", "1500");
		assertThat(new NewDisbursement("farmer-1", "staff-1", DisbursementMethod.CASH, d("1.00"), DATE,
				DisbursementFrequency.WEEKLY).toString()).doesNotContain("farmer-1", "staff-1");
	}
}
