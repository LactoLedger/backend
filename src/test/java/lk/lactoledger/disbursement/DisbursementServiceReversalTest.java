package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.function.Consumer;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.collectioncenter.CollectionCenterService;
import lk.lactoledger.collectioncenter.DisbursementFrequency;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.farmer.FarmerCCService;
import lk.lactoledger.ledger.LedgerService;
import lk.lactoledger.ledger.LockedLedger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionOperations;

/**
 * DisbursementService.createReversal with mocked collaborators (REQ-FUNC-DISB.7, .8; INV-07; Rule 7 item 2; REQ-NF-RELY-5.5;
 * ADR-0011 D5 to D7, D9). The transaction mock just runs its callback. Fake ids and values only.
 * Traceability (SRS Appendix F): TC-BB-DISB-07, TC-BB-DISB-08, TC-WB-DISB-07, TC-WB-DISB-08.
 */
class DisbursementServiceReversalTest {

	private static final CenterScope SCOPE = new CenterScope("center-1");
	private static final LocalDate DATE = LocalDate.of(2026, 10, 24);
	private static final LocalDate TODAY = LocalDate.of(2026, 10, 25);
	private static final ValidatedProof PROOF = new ValidatedProof(ProofFileType.PDF, new byte[] { '%', 'P', 'D', 'F', '-' });

	private DisbursementRepository repository;
	private LedgerService ledger;
	private ProofStorage storage;
	private ProofFileValidator validator;
	private LockedLedger locked;
	private DisbursementService service;

	private static Disbursement original(DisbursementStatus status) {
		return new Disbursement("original-1", "farmer-1", "staff-1", DisbursementMethod.BANK, new BigDecimal("40.00"), DATE,
				DisbursementFrequency.MONTHLY, status, null);
	}

	private static Disbursement reversalRow() {
		return new Disbursement("new-id", "farmer-1", "staff-2", DisbursementMethod.BANK, new BigDecimal("40.00"), TODAY,
				DisbursementFrequency.MONTHLY, DisbursementStatus.CONFIRMED, "original-1");
	}

	private static ProofUpload upload() {
		return new ProofUpload(5, new ByteArrayInputStream(new byte[] { '%', 'P', 'D', 'F', '-' }));
	}

	@BeforeEach
	void setUp() {
		repository = mock(DisbursementRepository.class);
		ledger = mock(LedgerService.class);
		storage = mock(ProofStorage.class);
		validator = mock(ProofFileValidator.class);
		locked = mock(LockedLedger.class);
		TransactionOperations transactions = mock(TransactionOperations.class);
		doAnswer(call -> {
			call.<Consumer<TransactionStatus>>getArgument(0).accept(null);
			return null;
		}).when(transactions).executeWithoutResult(any());
		service = new DisbursementService(mock(CollectionCenterService.class), mock(FarmerCCService.class), ledger,
				repository, storage, validator, transactions,
				Clock.fixed(Instant.parse("2026-10-25T10:00:00Z"), ZoneOffset.UTC));
	}

	/** First read and the in-transaction re-read return the flagged original; the last read returns the Reversal row. */
	private void happyPath(DisbursementStatus flagged) {
		when(repository.findById(any(), anyString())).thenAnswer(call -> "original-1".equals(call.getArgument(1))
				? Optional.of(original(flagged)) : Optional.of(reversalRow()));
		when(validator.validate(any())).thenReturn(PROOF);
		when(storage.save(any(), any())).thenReturn("file-1.pdf");
		when(ledger.lockLedger(SCOPE, "farmer-1")).thenReturn(locked);
		when(repository.findReversalOf(SCOPE, "original-1")).thenReturn(Optional.empty());
		when(repository.insertReversal(any(), any(), any(), any(), any(), any())).thenReturn(1);
	}

	// Given a DISPUTED original, a valid file and a reason, and an approving staff id different from the original's
	// When the Reversal is created
	// Then find -> validate -> save -> lock -> re-read -> existence check -> insert -> apply run in this order, the lock is
	//      taken before the insert and the increase comes last with the same new id and the original's amount, the date
	//      is today, the approving caller is used unchecked (TBD-03: self-approval works), and nothing is deleted
	@Test
	void reqFuncDisb8_givenFlaggedOriginal_whenReversed_thenOrderedStepsAndSelfApprovalAccepted() {
		happyPath(DisbursementStatus.DISPUTED);

		ReversalResponse response = service.createReversal(SCOPE, "staff-2", "original-1", "wrong amount", upload());

		ArgumentCaptor<String> newId = ArgumentCaptor.forClass(String.class);
		InOrder order = inOrder(repository, validator, storage, ledger);
		order.verify(repository).findById(SCOPE, "original-1");
		order.verify(validator).validate(any());
		order.verify(storage).save(ProofFileType.PDF, PROOF.content());
		order.verify(ledger).lockLedger(SCOPE, "farmer-1");
		order.verify(repository).findById(SCOPE, "original-1");
		order.verify(repository).findReversalOf(SCOPE, "original-1");
		order.verify(repository).insertReversal(org.mockito.ArgumentMatchers.eq(SCOPE),
				org.mockito.ArgumentMatchers.eq("original-1"), newId.capture(),
				org.mockito.ArgumentMatchers.eq("staff-2"), org.mockito.ArgumentMatchers.eq(TODAY),
				org.mockito.ArgumentMatchers.eq("file-1.pdf"));
		order.verify(ledger).applyReversalIncrease(locked, newId.getValue(), new BigDecimal("40.00"));
		verify(ledger).applyReversalIncrease(any(), any(), any());
		verify(storage, never()).deleteQuietly(anyString());
		assertThat(response.reversalOfDisbursementId()).isEqualTo("original-1");
		assertThat(response.status()).isEqualTo(DisbursementStatus.CONFIRMED);
	}

	// Given the same Admin who created the original, and a FLAGGED original
	// When the Reversal is created
	// Then it is accepted too (the approver is never compared with initiating_staff_id)
	@Test
	void reqFuncDisb8_givenSameAdminAndFlaggedStatus_whenReversed_thenAccepted() {
		happyPath(DisbursementStatus.FLAGGED);

		service.createReversal(SCOPE, "staff-1", "original-1", "reason", upload());

		verify(ledger).applyReversalIncrease(any(), any(), any());
	}

	// Given a missing or out-of-scope original
	// When a Reversal is created
	// Then ResourceNotFoundException before any validation, file or Ledger call
	@Test
	void reqFuncDisb7_givenMissingOriginal_whenReversed_thenNotFoundBeforeAnythingElse() {
		when(repository.findById(SCOPE, "original-1")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.createReversal(SCOPE, "staff-1", "original-1", "reason", upload()))
				.isInstanceOf(ResourceNotFoundException.class);

		verifyNoInteractions(validator, storage, ledger);
	}

	// Given an INITIATED, PROOF_UPLOADED or CONFIRMED original, a bad reason and a null file
	// When a Reversal is created
	// Then DisbursementNotFlaggedException (400 text) comes first: no validation, no file, no Ledger
	@Test
	void reqFuncDisb7_givenNotFlagged_whenReversed_thenNotFlaggedBeforeReasonAndFile() {
		for (DisbursementStatus status : new DisbursementStatus[] { DisbursementStatus.INITIATED,
				DisbursementStatus.PROOF_UPLOADED, DisbursementStatus.CONFIRMED }) {
			when(repository.findById(SCOPE, "original-1")).thenReturn(Optional.of(original(status)));

			assertThatThrownBy(() -> service.createReversal(SCOPE, "staff-1", "original-1", " ", null)).as("%s", status)
					.isInstanceOf(DisbursementNotFlaggedException.class)
					.hasMessage("Disbursement must be flagged before a Reversal can be created");
		}
		verifyNoInteractions(validator, storage, ledger);
	}

	// Given a flagged original and a null, empty, blank or 501-character reason, with an invalid file
	// When a Reversal is created
	// Then InvalidRequestException (the reason is checked before the justification), and nothing is validated or saved
	@Test
	void reqFuncDisb7_givenBadReason_whenReversed_thenInvalidRequestBeforeJustification() {
		when(repository.findById(SCOPE, "original-1")).thenReturn(Optional.of(original(DisbursementStatus.DISPUTED)));
		for (String reason : new String[] { null, "", "   ", "x".repeat(501) }) {
			assertThatThrownBy(() -> service.createReversal(SCOPE, "staff-1", "original-1", reason, null))
					.isInstanceOf(InvalidRequestException.class).hasMessage("Invalid request");
		}
		verifyNoInteractions(validator, storage, ledger);
	}

	// Given a flagged original and a justification the validator rejects
	// When a Reversal is created
	// Then InvalidJustificationException (its own text), no file is written, and the Ledger and rows are never touched
	@Test
	void reqFuncDisb7_givenInvalidJustification_whenReversed_thenRejectedWithNoFileAndNoLedgerCall() {
		when(repository.findById(SCOPE, "original-1")).thenReturn(Optional.of(original(DisbursementStatus.DISPUTED)));
		when(validator.validate(any())).thenThrow(new InvalidProofOfPaymentException());

		assertThatThrownBy(() -> service.createReversal(SCOPE, "staff-1", "original-1", "reason", upload()))
				.isInstanceOf(InvalidJustificationException.class)
				.hasMessage("A Proof of Payment / justification file is required for a Reversal");

		verifyNoInteractions(storage, ledger);
		verify(repository, never()).insertReversal(any(), any(), any(), any(), any(), any());
	}

	// Given a Ledger that fails after the Reversal row was inserted
	// When a Reversal is created
	// Then the exception goes on unchanged and the stored file is deleted
	@Test
	void reqNfRely55_givenLedgerFailure_whenReversed_thenFileDeletedAndExceptionRethrown() {
		happyPath(DisbursementStatus.DISPUTED);
		when(ledger.applyReversalIncrease(any(), any(), any())).thenThrow(new IllegalStateException("fixed"));

		assertThatThrownBy(() -> service.createReversal(SCOPE, "staff-1", "original-1", "reason", upload()))
				.isInstanceOf(IllegalStateException.class).hasMessage("fixed");

		verify(storage).deleteQuietly("file-1.pdf");
	}

	// Given an insert that matches no row (the original changed meanwhile)
	// When a Reversal is created
	// Then 400 (not flagged), the file is deleted and the increase is never applied
	@Test
	void reqFuncDisb7_givenInsertMatchesNothing_whenReversed_thenNotFlaggedFileDeletedNoIncrease() {
		happyPath(DisbursementStatus.DISPUTED);
		when(repository.insertReversal(any(), any(), any(), any(), any(), any())).thenReturn(0);

		assertThatThrownBy(() -> service.createReversal(SCOPE, "staff-1", "original-1", "reason", upload()))
				.isInstanceOf(DisbursementNotFlaggedException.class);

		verify(storage).deleteQuietly("file-1.pdf");
		verify(ledger, never()).applyReversalIncrease(any(), any(), any());
	}

	// Given an original that already has a Reversal
	// When a second Reversal is created
	// Then 409 (already reversed) before any insert, the file is deleted and the increase is never applied
	@Test
	void reqFuncDisb7_givenAlreadyReversed_whenReversedAgain_thenConflictBeforeInsertFileDeleted() {
		happyPath(DisbursementStatus.DISPUTED);
		when(repository.findReversalOf(SCOPE, "original-1")).thenReturn(Optional.of("existing-reversal"));

		assertThatThrownBy(() -> service.createReversal(SCOPE, "staff-1", "original-1", "reason", upload()))
				.isInstanceOf(DisbursementAlreadyReversedException.class)
				.hasMessage("Disbursement has already been reversed");

		verify(repository, never()).insertReversal(any(), any(), any(), any(), any(), any());
		verify(storage).deleteQuietly("file-1.pdf");
		verify(ledger, never()).applyReversalIncrease(any(), any(), any());
	}

	// Given the unique index rejecting a concurrent second Reversal (the repository's backstop)
	// When a Reversal is created
	// Then the same 409 exception goes on, and the file is deleted
	@Test
	void reqFuncDisb7_givenUniqueIndexBackstop_whenReversed_thenAlreadyReversedAndFileDeleted() {
		happyPath(DisbursementStatus.DISPUTED);
		when(repository.insertReversal(any(), any(), any(), any(), any(), any()))
				.thenThrow(new DisbursementAlreadyReversedException());

		assertThatThrownBy(() -> service.createReversal(SCOPE, "staff-1", "original-1", "reason", upload()))
				.isInstanceOf(DisbursementAlreadyReversedException.class);

		verify(storage).deleteQuietly("file-1.pdf");
		verify(ledger, never()).applyReversalIncrease(any(), any(), any());
	}

	// Given an original that another request moved out of DISPUTED between the first read and the Ledger lock
	// When the re-read under the lock shows it
	// Then 400 (not flagged), nothing is inserted, and the file is deleted
	@Test
	void reqFuncDisb7_givenOriginalUnflaggedUnderLock_whenReversed_thenNotFlaggedAndFileDeleted() {
		happyPath(DisbursementStatus.DISPUTED);
		when(repository.findById(SCOPE, "original-1")).thenReturn(Optional.of(original(DisbursementStatus.DISPUTED)),
				Optional.of(original(DisbursementStatus.CONFIRMED)));

		assertThatThrownBy(() -> service.createReversal(SCOPE, "staff-1", "original-1", "reason", upload()))
				.isInstanceOf(DisbursementNotFlaggedException.class);

		verify(repository, never()).insertReversal(any(), any(), any(), any(), any(), any());
		verify(storage).deleteQuietly("file-1.pdf");
	}

	// Given a Farmer that cannot be locked
	// When a Reversal is created
	// Then ResourceNotFoundException and the stored file is deleted
	@Test
	void reqNfRely55_givenLockFails_whenReversed_thenFileDeleted() {
		happyPath(DisbursementStatus.DISPUTED);
		when(ledger.lockLedger(SCOPE, "farmer-1")).thenThrow(new ResourceNotFoundException());

		assertThatThrownBy(() -> service.createReversal(SCOPE, "staff-1", "original-1", "reason", upload()))
				.isInstanceOf(ResourceNotFoundException.class);

		verify(storage).deleteQuietly("file-1.pdf");
	}
}
