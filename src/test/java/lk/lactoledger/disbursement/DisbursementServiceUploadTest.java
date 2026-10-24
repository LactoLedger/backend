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
import java.time.LocalDate;
import java.util.Optional;
import java.util.function.Consumer;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.collectioncenter.CollectionCenterService;
import lk.lactoledger.collectioncenter.DisbursementFrequency;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.farmer.FarmerCCService;
import lk.lactoledger.ledger.InsufficientLedgerBalanceException;
import lk.lactoledger.ledger.LedgerService;
import lk.lactoledger.ledger.LockedLedger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionOperations;

/**
 * DisbursementService.uploadProofOfPayment with mocked collaborators (REQ-FUNC-DISB.3, .4, .5; INV-05; REQ-NF-RELY-5.5;
 * ADR-0008 D2; ADR-0010 D5, D6). The transaction mock just runs its callback. Fake ids and values only.
 * Traceability (SRS Appendix F): TC-BB-DISB-03, TC-BB-DISB-04, TC-BB-DISB-05, TC-WB-DISB-03, TC-WB-DISB-04, TC-WB-DISB-05.
 */
class DisbursementServiceUploadTest {

	private static final CenterScope SCOPE = new CenterScope("center-1");
	private static final LocalDate DATE = LocalDate.of(2026, 10, 24);
	private static final ValidatedProof PROOF = new ValidatedProof(ProofFileType.PDF, new byte[] { '%', 'P', 'D', 'F', '-' });

	private DisbursementRepository repository;
	private LedgerService ledger;
	private ProofStorage storage;
	private ProofFileValidator validator;
	private LockedLedger locked;
	private DisbursementService service;

	private static Disbursement row(DisbursementMethod method, DisbursementStatus status) {
		return new Disbursement("disbursement-1", "farmer-1", "staff-1", method, new BigDecimal("40.00"), DATE,
				DisbursementFrequency.MONTHLY, status, null);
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
				repository, storage, validator, transactions, java.time.Clock.systemUTC());
	}

	private void happyPath(DisbursementMethod method) {
		when(repository.findById(SCOPE, "disbursement-1")).thenReturn(Optional.of(row(method, DisbursementStatus.INITIATED)),
				Optional.of(row(method, DisbursementStatus.INITIATED)),
				Optional.of(row(method, DisbursementStatus.CONFIRMED)));
		when(validator.validate(any())).thenReturn(PROOF);
		when(storage.save(any(), any())).thenReturn("file-1.pdf");
		when(ledger.lockLedger(SCOPE, "farmer-1")).thenReturn(locked);
		when(repository.moveToProofUploaded(SCOPE, "disbursement-1", "file-1.pdf")).thenReturn(1);
		when(repository.moveToConfirmed(SCOPE, "disbursement-1")).thenReturn(1);
	}

	// Given an INITIATED Disbursement and a valid file, BANK and CASH alike
	// When the Proof of Payment is uploaded
	// Then find -> validate -> save -> lock -> re-read -> moveToProofUploaded -> moveToConfirmed -> apply run in this order,
	//      the Ledger is locked before any row is moved, the decrease is applied once, last, with the row's amount, the
	//      file is kept, and the response is the CONFIRMED record
	@Test
	void reqFuncDisb5_givenInitiatedBankOrCash_whenUploading_thenOrderedStepsAndConfirmed() {
		for (DisbursementMethod method : DisbursementMethod.values()) {
			setUp();
			happyPath(method);

			DisbursementResponse response = service.uploadProofOfPayment(SCOPE, "disbursement-1", upload());

			InOrder order = inOrder(repository, validator, storage, ledger);
			order.verify(repository).findById(SCOPE, "disbursement-1");
			order.verify(validator).validate(any());
			order.verify(storage).save(ProofFileType.PDF, PROOF.content());
			order.verify(ledger).lockLedger(SCOPE, "farmer-1");
			order.verify(repository).findById(SCOPE, "disbursement-1");
			order.verify(repository).moveToProofUploaded(SCOPE, "disbursement-1", "file-1.pdf");
			order.verify(repository).moveToConfirmed(SCOPE, "disbursement-1");
			order.verify(ledger).applyDisbursementDecrease(locked, "disbursement-1", new BigDecimal("40.00"));
			verify(ledger).applyDisbursementDecrease(any(), any(), any());
			verify(storage, never()).deleteQuietly(anyString());
			assertThat(response.status()).isEqualTo(DisbursementStatus.CONFIRMED);
			assertThat(response.method()).isEqualTo(method);
		}
	}

	// Given a missing or out-of-scope Disbursement
	// When uploading
	// Then ResourceNotFoundException before any validation, file or Ledger call
	@Test
	void reqFuncDisb3_givenMissingDisbursement_whenUploading_thenNotFoundBeforeAnythingElse() {
		when(repository.findById(SCOPE, "disbursement-1")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.uploadProofOfPayment(SCOPE, "disbursement-1", upload()))
				.isInstanceOf(ResourceNotFoundException.class);

		verifyNoInteractions(validator, storage, ledger);
	}

	// Given a Disbursement that is PROOF_UPLOADED, CONFIRMED, DISPUTED or FLAGGED, and an INVALID file
	// When uploading
	// Then 409 (DisbursementNotAwaitingProofException) comes first: the file is not even validated, nothing is written
	@Test
	void reqFuncDisb4_givenNotInitiated_whenUploading_thenConflictBeforeValidationOrWrite() {
		for (DisbursementStatus status : new DisbursementStatus[] { DisbursementStatus.PROOF_UPLOADED,
				DisbursementStatus.CONFIRMED, DisbursementStatus.DISPUTED, DisbursementStatus.FLAGGED }) {
			when(repository.findById(SCOPE, "disbursement-1"))
					.thenReturn(Optional.of(row(DisbursementMethod.CASH, status)));

			assertThatThrownBy(() -> service.uploadProofOfPayment(SCOPE, "disbursement-1", null))
					.as("%s", status).isInstanceOf(DisbursementNotAwaitingProofException.class)
					.hasMessage("Disbursement is not in a state that accepts Proof of Payment");
		}
		verifyNoInteractions(validator, storage, ledger);
	}

	// Given an INITIATED Disbursement and an upload the validator rejects
	// When uploading
	// Then InvalidProofOfPaymentException, no file is written, the Ledger and the row are never touched
	@Test
	void reqFuncDisb3_givenInvalidUpload_whenUploading_thenRejectedWithNoFileAndNoLedgerCall() {
		when(repository.findById(SCOPE, "disbursement-1"))
				.thenReturn(Optional.of(row(DisbursementMethod.BANK, DisbursementStatus.INITIATED)));
		when(validator.validate(any())).thenThrow(new InvalidProofOfPaymentException());

		assertThatThrownBy(() -> service.uploadProofOfPayment(SCOPE, "disbursement-1", upload()))
				.isInstanceOf(InvalidProofOfPaymentException.class);

		verifyNoInteractions(storage, ledger);
		verify(repository, never()).moveToProofUploaded(any(), any(), any());
	}

	// Given a Ledger that refuses the decrease (the amount no longer fits)
	// When uploading
	// Then the exception goes on unchanged and the stored file is deleted
	@Test
	void reqFuncDisb5_givenLedgerFailure_whenUploading_thenFileDeletedAndExceptionRethrown() {
		happyPath(DisbursementMethod.CASH);
		when(ledger.applyDisbursementDecrease(any(), any(), any())).thenThrow(new InsufficientLedgerBalanceException());

		assertThatThrownBy(() -> service.uploadProofOfPayment(SCOPE, "disbursement-1", upload()))
				.isInstanceOf(InsufficientLedgerBalanceException.class);

		verify(storage).deleteQuietly("file-1.pdf");
	}

	// Given a compare-and-set that matches no row at the first move, and one at the second
	// When uploading
	// Then 409 each time, the file is deleted, and the Ledger decrease is never applied
	@Test
	void reqFuncDisb4_givenCompareAndSetLost_whenUploading_thenConflictFileDeletedNoDecrease() {
		happyPath(DisbursementMethod.BANK);
		when(repository.moveToProofUploaded(SCOPE, "disbursement-1", "file-1.pdf")).thenReturn(0);

		assertThatThrownBy(() -> service.uploadProofOfPayment(SCOPE, "disbursement-1", upload()))
				.isInstanceOf(DisbursementNotAwaitingProofException.class);
		verify(repository, never()).moveToConfirmed(any(), any());
		verify(ledger, never()).applyDisbursementDecrease(any(), any(), any());
		verify(storage).deleteQuietly("file-1.pdf");

		setUp();
		happyPath(DisbursementMethod.BANK);
		when(repository.moveToConfirmed(SCOPE, "disbursement-1")).thenReturn(0);

		assertThatThrownBy(() -> service.uploadProofOfPayment(SCOPE, "disbursement-1", upload()))
				.isInstanceOf(DisbursementNotAwaitingProofException.class);
		verify(ledger, never()).applyDisbursementDecrease(any(), any(), any());
		verify(storage).deleteQuietly("file-1.pdf");
	}

	// Given a Disbursement that another request confirmed between the first read and the Ledger lock
	// When the re-read under the lock shows it is no longer INITIATED
	// Then 409, no row is moved, no decrease, and the file is deleted
	@Test
	void reqFuncDisb5_givenConfirmedByAnotherRequest_whenReReadUnderLock_thenConflictAndNothingMoved() {
		happyPath(DisbursementMethod.CASH);
		when(repository.findById(SCOPE, "disbursement-1")).thenReturn(
				Optional.of(row(DisbursementMethod.CASH, DisbursementStatus.INITIATED)),
				Optional.of(row(DisbursementMethod.CASH, DisbursementStatus.CONFIRMED)));

		assertThatThrownBy(() -> service.uploadProofOfPayment(SCOPE, "disbursement-1", upload()))
				.isInstanceOf(DisbursementNotAwaitingProofException.class);

		InOrder order = inOrder(ledger, repository);
		order.verify(ledger).lockLedger(SCOPE, "farmer-1");
		verify(repository, never()).moveToProofUploaded(any(), any(), any());
		verify(ledger, never()).applyDisbursementDecrease(any(), any(), any());
		verify(storage).deleteQuietly("file-1.pdf");
	}

	// Given a Farmer that cannot be locked (missing)
	// When uploading
	// Then ResourceNotFoundException and the stored file is deleted
	@Test
	void reqNfRely55_givenLockFails_whenUploading_thenFileDeleted() {
		happyPath(DisbursementMethod.CASH);
		when(ledger.lockLedger(SCOPE, "farmer-1")).thenThrow(new ResourceNotFoundException());

		assertThatThrownBy(() -> service.uploadProofOfPayment(SCOPE, "disbursement-1", upload()))
				.isInstanceOf(ResourceNotFoundException.class);

		verify(storage).deleteQuietly("file-1.pdf");
		verify(repository, never()).moveToProofUploaded(any(), any(), any());
	}

	// Given a failure of the file storage itself
	// When uploading
	// Then nothing in the database is touched and no delete is attempted (there is no reference yet)
	@Test
	void reqNfRely55_givenStorageFails_whenUploading_thenNoLedgerCallAndNoDelete() {
		when(repository.findById(SCOPE, "disbursement-1"))
				.thenReturn(Optional.of(row(DisbursementMethod.CASH, DisbursementStatus.INITIATED)));
		when(validator.validate(any())).thenReturn(PROOF);
		when(storage.save(any(), any())).thenThrow(new IllegalStateException("Proof of Payment cannot be stored"));

		assertThatThrownBy(() -> service.uploadProofOfPayment(SCOPE, "disbursement-1", upload()))
				.isInstanceOf(IllegalStateException.class);

		verifyNoInteractions(ledger);
		verify(storage, never()).deleteQuietly(anyString());
	}
}
