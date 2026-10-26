package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.collectioncenter.CollectionCenterService;
import lk.lactoledger.collectioncenter.DisbursementFrequency;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.farmer.FarmerCCService;
import lk.lactoledger.ledger.LedgerService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.support.TransactionOperations;

/**
 * DisbursementService.flagDisbursement with mocked collaborators (REQ-FUNC-DISB.6; INV-08; Rule 7 item 1; ADR-0011 D3,
 * D4). The Ledger, the storage and the validator are never touched by a flag. Fake ids and values only.
 * Traceability (SRS Appendix F): TC-BB-DISB-06, TC-WB-DISB-06.
 */
class DisbursementServiceFlagTest {

	private static final CenterScope SCOPE = new CenterScope("center-1");
	private static final LocalDate DATE = LocalDate.of(2026, 10, 24);

	private DisbursementRepository repository;
	private FarmerCCService farmers;
	private LedgerService ledger;
	private ProofStorage storage;
	private ProofFileValidator validator;
	private DisbursementService service;

	private static Disbursement row(DisbursementStatus status, String reversalOf) {
		return new Disbursement("disbursement-1", "farmer-1", "staff-1", DisbursementMethod.BANK, new BigDecimal("40.00"),
				DATE, DisbursementFrequency.MONTHLY, status, reversalOf);
	}

	@BeforeEach
	void setUp() {
		repository = mock(DisbursementRepository.class);
		ledger = mock(LedgerService.class);
		storage = mock(ProofStorage.class);
		validator = mock(ProofFileValidator.class);
		farmers = mock(FarmerCCService.class);
		service = new DisbursementService(mock(CollectionCenterService.class), farmers, ledger,
				repository, storage, validator, mock(TransactionOperations.class), Clock.systemUTC());
	}

	private void assertNothingMarked() {
		verify(repository, never()).markDisputed(any(), any(), any());
		verifyNoInteractions(ledger, storage, validator, farmers);
	}

	// Given a CONFIRMED Disbursement
	// When it is flagged with a reason that has surrounding spaces
	// Then find -> Farmer row lock -> markDisputed (with the stripped reason) -> find run in order (ADR-0015 D28: the
	//      Farmer is locked before the Disbursement row), the response is the DISPUTED record, and the Ledger, the
	//      storage and the validator are never touched
	@Test
	void reqFuncDisb6_givenConfirmed_whenFlagged_thenOrderedStepsAndLedgerUntouched() {
		when(repository.findById(SCOPE, "disbursement-1")).thenReturn(Optional.of(row(DisbursementStatus.CONFIRMED, null)),
				Optional.of(row(DisbursementStatus.DISPUTED, null)));
		when(repository.markDisputed(SCOPE, "disbursement-1", "wrong amount")).thenReturn(1);

		DisbursementResponse response = service.flagDisbursement(SCOPE, "disbursement-1",
				new FlagRequest("  wrong amount  "));

		InOrder order = inOrder(repository, farmers);
		order.verify(repository).findById(SCOPE, "disbursement-1");
		order.verify(farmers).lockFarmer(SCOPE, "farmer-1");
		order.verify(repository).markDisputed(SCOPE, "disbursement-1", "wrong amount");
		order.verify(repository).findById(SCOPE, "disbursement-1");
		assertThat(response.status()).isEqualTo(DisbursementStatus.DISPUTED);
		verifyNoInteractions(ledger, storage, validator);
	}

	// Given a missing or out-of-scope Disbursement
	// When flagged
	// Then ResourceNotFoundException before anything else
	@Test
	void reqFuncDisb6_givenMissing_whenFlagged_thenNotFound() {
		when(repository.findById(SCOPE, "disbursement-1")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.flagDisbursement(SCOPE, "disbursement-1", new FlagRequest("reason")))
				.isInstanceOf(ResourceNotFoundException.class);

		assertNothingMarked();
	}

	// Given an INITIATED, PROOF_UPLOADED, DISPUTED or FLAGGED Disbursement
	// When flagged (with a bad reason too)
	// Then 409 (not flaggable) comes first, with the fixed text, and nothing is updated
	@Test
	void reqFuncDisb6_givenNotConfirmed_whenFlagged_thenNotFlaggableBeforeReasonCheck() {
		for (DisbursementStatus status : new DisbursementStatus[] { DisbursementStatus.INITIATED,
				DisbursementStatus.PROOF_UPLOADED, DisbursementStatus.DISPUTED, DisbursementStatus.FLAGGED }) {
			when(repository.findById(SCOPE, "disbursement-1")).thenReturn(Optional.of(row(status, null)));

			assertThatThrownBy(() -> service.flagDisbursement(SCOPE, "disbursement-1", new FlagRequest(" ")))
					.as("%s", status).isInstanceOf(DisbursementNotFlaggableException.class)
					.hasMessage("Only a CONFIRMED Disbursement may be flagged for reversal");
		}
		assertNothingMarked();
	}

	// Given a Reversal row (CONFIRMED, linked to an original)
	// When flagged
	// Then it is refused: a Reversal cannot itself be reversed (ADR-0011 D4)
	@Test
	void reqFuncDisb7_givenReversalRow_whenFlagged_thenNotFlaggable() {
		when(repository.findById(SCOPE, "disbursement-1"))
				.thenReturn(Optional.of(row(DisbursementStatus.CONFIRMED, "original-1")));

		assertThatThrownBy(() -> service.flagDisbursement(SCOPE, "disbursement-1", new FlagRequest("reason")))
				.isInstanceOf(DisbursementNotFlaggableException.class);

		assertNothingMarked();
	}

	// Given a CONFIRMED Disbursement and a null request, a null, empty or blank reason, or 501 characters
	// When flagged
	// Then InvalidRequestException and nothing is updated; exactly 500 characters (one of them a surrogate pair) is accepted
	@Test
	void reqFuncDisb6_givenBadReason_whenFlagged_thenInvalidRequestAndBoundaryAccepted() {
		when(repository.findById(SCOPE, "disbursement-1")).thenReturn(Optional.of(row(DisbursementStatus.CONFIRMED, null)));
		FlagRequest[] bad = { null, new FlagRequest(null), new FlagRequest(""), new FlagRequest("   "),
				new FlagRequest("x".repeat(501)) };
		for (FlagRequest request : bad) {
			assertThatThrownBy(() -> service.flagDisbursement(SCOPE, "disbursement-1", request))
					.isInstanceOf(InvalidRequestException.class).hasMessage("Invalid request");
		}
		assertNothingMarked();

		String boundary = "x".repeat(499) + "😀";
		when(repository.markDisputed(SCOPE, "disbursement-1", boundary)).thenReturn(1);
		service.flagDisbursement(SCOPE, "disbursement-1", new FlagRequest(boundary));
		verify(repository).markDisputed(SCOPE, "disbursement-1", boundary);
	}

	// Given a CONFIRMED Disbursement that another request flagged first (the compare-and-set matches no row)
	// When flagged
	// Then 409 (not flaggable)
	@Test
	void reqFuncDisb6_givenCompareAndSetLost_whenFlagged_thenNotFlaggable() {
		when(repository.findById(SCOPE, "disbursement-1")).thenReturn(Optional.of(row(DisbursementStatus.CONFIRMED, null)));
		when(repository.markDisputed(SCOPE, "disbursement-1", "reason")).thenReturn(0);

		assertThatThrownBy(() -> service.flagDisbursement(SCOPE, "disbursement-1", new FlagRequest("reason")))
				.isInstanceOf(DisbursementNotFlaggableException.class);
	}

	// Given the five statuses
	// When asking which are DISPUTED or FLAGGED
	// Then exactly those two (typed by hand)
	@Test
	void reqFuncDisb6_givenAllStatuses_whenAskingDisputedOrFlagged_thenExactlyTwo() {
		assertThat(DisbursementStatus.DISPUTED.isDisputedOrFlagged()).isTrue();
		assertThat(DisbursementStatus.FLAGGED.isDisputedOrFlagged()).isTrue();
		assertThat(DisbursementStatus.INITIATED.isDisputedOrFlagged()).isFalse();
		assertThat(DisbursementStatus.PROOF_UPLOADED.isDisputedOrFlagged()).isFalse();
		assertThat(DisbursementStatus.CONFIRMED.isDisputedOrFlagged()).isFalse();
	}
}
