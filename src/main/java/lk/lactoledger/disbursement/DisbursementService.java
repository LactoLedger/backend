package lk.lactoledger.disbursement;

import java.math.BigDecimal;

import lk.lactoledger.auth.AdminOnlyActions;
import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterAdmin;
import lk.lactoledger.collectioncenter.CollectionCenterService;
import lk.lactoledger.collectioncenter.DisbursementFrequency;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.farmer.FarmerCCService;
import lk.lactoledger.ledger.InsufficientLedgerBalanceException;
import lk.lactoledger.ledger.LedgerService;
import lk.lactoledger.ledger.LockedLedger;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Creates a Disbursement in INITIATED status (REQ-FUNC-DISB.1, .2, .11; SRS Appendix C.3 steps 1 to 3). Fixed order,
 * nothing written until every check has passed: shape, cadence, bank eligibility (BANK only), the Invariant 4
 * pre-check, then the insert. Creating never locks the Ledger or applies a change to it (INV-05): the balance is
 * untouched until the Proof of Payment confirms the Disbursement ({@link #uploadProofOfPayment}, ADR-0010). The amount rules mirror LedgerArithmetic.normaliseDecreaseAmount,
 * which is package-private, so they are repeated here as validation only (no balance arithmetic). No value is logged.
 */
@Service
public class DisbursementService {

	/** DECIMAL(15,2) holds 15 digits in total, two of them after the point. */
	static final int AMOUNT_SCALE = 2;
	static final int MAX_INTEGER_DIGITS = 13;

	private final CollectionCenterService centers;
	private final FarmerCCService farmers;
	private final LedgerService ledger;
	private final DisbursementRepository repository;
	private final ProofStorage storage;
	private final ProofFileValidator validator;
	private final TransactionOperations transactions;

	public DisbursementService(CollectionCenterService centers, FarmerCCService farmers, LedgerService ledger,
			DisbursementRepository repository, ProofStorage storage, ProofFileValidator validator,
			TransactionOperations transactions) {
		this.centers = centers;
		this.farmers = farmers;
		this.ledger = ledger;
		this.repository = repository;
		this.storage = storage;
		this.validator = validator;
		this.transactions = transactions;
	}

	/**
	 * @throws InvalidRequestException when a field is missing or invalid, or frequencyContext differs from the center's
	 *         configured cadence (400 "Invalid request")
	 * @throws FarmerNotBankEligibleException when BANK is requested for a Farmer with no bank details (400)
	 * @throws InsufficientLedgerBalanceException when the amount is more than the current balance (409)
	 * @throws ResourceNotFoundException when the Farmer is missing or in another Collection Center (404)
	 */
	// TBD-07: Admin-only is an ASSUMPTION (CREATE_DISBURSEMENT).
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.CREATE_DISBURSEMENT)
	@Transactional
	public DisbursementResponse createDisbursement(CallerScope scope, String initiatingStaffId,
			DisbursementRequest request) {
		BigDecimal amount = requireShape(request);
		requireConfiguredCadence(scope, request.frequencyContext());
		requireBankEligibilityWhenBank(scope, request);
		requireSufficientBalance(scope, request.farmerId(), amount);
		String id = repository.insert(scope, toNew(initiatingStaffId, request, amount));
		return repository.findById(scope, id).orElseThrow(ResourceNotFoundException::new).toResponse();
	}

	/**
	 * Takes the Proof of Payment of an INITIATED Disbursement and confirms it: the only place the Ledger decreases
	 * (REQ-FUNC-DISB.3, .4, .5; INV-05; ADR-0008 D2; ADR-0010 D5). Deliberately not @Transactional: file IO stays outside
	 * the database transaction. Order: find (404), state (409), validate the file (400), save the encrypted file, then
	 * one transaction (lock the Ledger first, re-read, move to PROOF_UPLOADED, move to CONFIRMED, apply the decrease
	 * once). Any failure after the file was saved deletes it. The row stays INITIATED when the transaction fails.
	 *
	 * @throws ResourceNotFoundException when the Disbursement is missing or its Farmer is in another center (404)
	 * @throws DisbursementNotAwaitingProofException when it is not INITIATED, now or under the lock (409)
	 * @throws InvalidProofOfPaymentException when the file is missing, empty, oversize or not PDF/JPEG/PNG (400)
	 * @throws InsufficientLedgerBalanceException when the amount is more than the locked balance (409)
	 */
	// TBD-07: Admin-only is an ASSUMPTION (CONFIRM_DISBURSEMENT).
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.CONFIRM_DISBURSEMENT)
	public DisbursementResponse uploadProofOfPayment(CallerScope scope, String disbursementId, ProofUpload upload) {
		Disbursement current = requireInScope(scope, disbursementId);
		requireAwaitingProof(current);
		ValidatedProof proof = validator.validate(upload);
		String reference = storage.save(proof.type(), proof.content());
		confirmOrDiscard(scope, current, reference);
		return requireInScope(scope, disbursementId).toResponse();
	}

	private Disbursement requireInScope(CallerScope scope, String disbursementId) {
		return repository.findById(scope, disbursementId).orElseThrow(ResourceNotFoundException::new);
	}

	/** The transition map decides, not a status comparison: only a status that may move to PROOF_UPLOADED passes. */
	private static void requireAwaitingProof(Disbursement disbursement) {
		requireTransition(disbursement.status(), DisbursementStatus.PROOF_UPLOADED);
	}

	private static void requireTransition(DisbursementStatus from, DisbursementStatus to) {
		if (!from.canTransitionTo(to)) {
			throw new DisbursementNotAwaitingProofException();
		}
	}

	private static void requireMoved(int rows) {
		if (rows != 1) {
			throw new DisbursementNotAwaitingProofException();
		}
	}

	/** Step 5 in one transaction; whatever it throws, the stored file is removed and the exception goes on. */
	private void confirmOrDiscard(CallerScope scope, Disbursement current, String reference) {
		try {
			transactions.executeWithoutResult(status -> confirm(scope, current, reference));
		}
		catch (Throwable failed) {
			storage.deleteQuietly(reference);
			throw failed;
		}
	}

	/** Lock first (ADR-0008 D2), then the row, then both moves, then the one Ledger decrease. */
	private void confirm(CallerScope scope, Disbursement current, String reference) {
		LockedLedger locked = ledger.lockLedger(scope, current.farmerId());
		Disbursement fresh = requireInScope(scope, current.disbursementId());
		requireAwaitingProof(fresh);
		requireMoved(repository.moveToProofUploaded(scope, fresh.disbursementId(), reference));
		requireTransition(DisbursementStatus.PROOF_UPLOADED, DisbursementStatus.CONFIRMED);
		requireMoved(repository.moveToConfirmed(scope, fresh.disbursementId()));
		ledger.applyDisbursementDecrease(locked, fresh.disbursementId(), fresh.amount());
	}

	/** Step 1: shape only. Returns the amount at scale 2. */
	private static BigDecimal requireShape(DisbursementRequest request) {
		if (request == null || isBlank(request.farmerId()) || request.method() == null || request.date() == null
				|| request.frequencyContext() == null) {
			throw new InvalidRequestException();
		}
		return validAmount(request.amount());
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}

	/** Positive, at most 2 decimals, at most 13 integer digits; the same rules as LedgerArithmetic. */
	private static BigDecimal validAmount(BigDecimal amount) {
		if (amount == null || amount.signum() <= 0 || amount.precision() - amount.scale() > MAX_INTEGER_DIGITS) {
			throw new InvalidRequestException();
		}
		try {
			return amount.setScale(AMOUNT_SCALE);
		}
		catch (ArithmeticException tooManyDecimals) {
			throw new InvalidRequestException();
		}
	}

	/** Step 2: the center's own cadence decides (D2); the request only has to agree with it. */
	private void requireConfiguredCadence(CallerScope scope, DisbursementFrequency requested) {
		if (centers.findDisbursementFrequency(scope) != requested) {
			throw new InvalidRequestException();
		}
	}

	/** Step 3: BANK only. A missing or other-center Farmer is a 404 from the eligibility call. */
	private void requireBankEligibilityWhenBank(CallerScope scope, DisbursementRequest request) {
		if (request.method() == DisbursementMethod.BANK && !farmers.isBankEligible(scope, request.farmerId())) {
			throw new FarmerNotBankEligibleException();
		}
	}

	/** Step 4: Invariant 4 pre-check. For CASH it is also what turns a missing or other-center Farmer into a 404. */
	private void requireSufficientBalance(CallerScope scope, String farmerId, BigDecimal amount) {
		if (ledger.wouldGoNegative(scope, farmerId, amount)) {
			throw new InsufficientLedgerBalanceException();
		}
	}

	private static NewDisbursement toNew(String initiatingStaffId, DisbursementRequest request, BigDecimal amount) {
		return new NewDisbursement(request.farmerId(), initiatingStaffId, request.method(), amount, request.date(),
				request.frequencyContext());
	}
}
