package lk.lactoledger.disbursement;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;

import lk.lactoledger.auth.AdminOnlyActions;
import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterAdmin;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.collectioncenter.CollectionCenterService;
import lk.lactoledger.collectioncenter.DisbursementFrequency;
import java.util.List;

import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.Page;
import lk.lactoledger.common.PageParams;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.farmer.FarmerCCService;
import lk.lactoledger.ledger.InsufficientLedgerBalanceException;
import lk.lactoledger.ledger.LedgerService;
import lk.lactoledger.ledger.LockedLedger;
import lk.lactoledger.pdpa.FarmerAlreadyErasedException;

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
	/** The dispute reason column is VARCHAR(500). */
	static final int MAX_REASON_CHARACTERS = 500;

	private final CollectionCenterService centers;
	private final FarmerCCService farmers;
	private final LedgerService ledger;
	private final DisbursementRepository repository;
	private final ProofStorage storage;
	private final ProofFileValidator validator;
	private final TransactionOperations transactions;
	private final Clock clock;

	public DisbursementService(CollectionCenterService centers, FarmerCCService farmers, LedgerService ledger,
			DisbursementRepository repository, ProofStorage storage, ProofFileValidator validator,
			TransactionOperations transactions, Clock clock) {
		this.centers = centers;
		this.farmers = farmers;
		this.ledger = ledger;
		this.repository = repository;
		this.storage = storage;
		this.validator = validator;
		this.transactions = transactions;
		this.clock = clock;
	}

	/**
	 * @throws InvalidRequestException when a field is missing or invalid, or frequencyContext differs from the center's
	 *         configured cadence (400 "Invalid request")
	 * @throws FarmerNotBankEligibleException when BANK is requested for a Farmer with no bank details (400)
	 * @throws InsufficientLedgerBalanceException when the amount is more than the current balance (409)
	 * @throws ResourceNotFoundException when the Farmer is missing or in another Collection Center (404)
	 * @throws FarmerAlreadyErasedException when the Farmer was erased (409, ADR-0015 D20)
	 */
	// TBD-07: Admin-only is an ASSUMPTION (CREATE_DISBURSEMENT).
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.CREATE_DISBURSEMENT)
	@Transactional
	public DisbursementResponse createDisbursement(CallerScope scope, String initiatingStaffId,
			DisbursementRequest request) {
		BigDecimal amount = requireShape(request);
		requireConfiguredCadence(scope, request.frequencyContext());
		farmers.requireNotErased(scope, request.farmerId());
		requireBankEligibilityWhenBank(scope, request);
		requireSufficientBalance(scope, request.farmerId(), amount);
		String id = repository.insert(scope, toNew(initiatingStaffId, request, amount));
		return repository.findById(scope, id).orElseThrow(ResourceNotFoundException::new).toResponse();
	}

	/**
	 * Creates the correcting Disbursement that Rule 7 item 3 asks for after a Reversal (REQ-FUNC-DISB.9, SRS Appendix C.3
	 * CreateCorrectingDisbursement). It delegates entirely to {@link #createDisbursement}: a brand-new INITIATED
	 * Disbursement that goes through the normal lifecycle, never a resurrection of the original or its Reversal. It never
	 * reads, reopens or edits either of them. It exists only to name the Rule 7 item 3 path and has NO route of its own:
	 * clients use POST /api/v1/disbursements (ADR-0012 D1, TBD-31). It repeats the role and transaction annotations,
	 * because a call from inside the class bypasses the proxy and would otherwise skip both.
	 */
	// TBD-07: Admin-only is an ASSUMPTION (CREATE_DISBURSEMENT).
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.CREATE_DISBURSEMENT)
	@Transactional
	public DisbursementResponse createCorrectingDisbursement(CallerScope scope, String initiatingStaffId,
			DisbursementRequest request) {
		return createDisbursement(scope, initiatingStaffId, request);
	}

	/**
	 * The audit chain of a flagged and reversed Disbursement as one flat, paginated list (REQ-FUNC-DISB.10, Rule 7 item
	 * 4; ADR-0012 D2): the original, its Reversal, then the subsequent Disbursements of the same Farmer. The id may be the
	 * original or its Reversal. A Disbursement that was never flagged returns just itself. Read-only: no lock, no write.
	 *
	 * @throws InvalidRequestException when page is below 1 or limit is outside 1..100 (400)
	 * @throws ResourceNotFoundException when the Disbursement is missing or in another Collection Center (404)
	 */
	// TBD-07: Admin-only is an ASSUMPTION (VIEW_DISBURSEMENT_HISTORY).
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.VIEW_DISBURSEMENT_HISTORY)
	@Transactional(readOnly = true)
	public Page<DisbursementHistoryEntry> history(CallerScope scope, String disbursementId, int page, int limit) {
		PageParams params = PageParams.of(page, limit);
		String originalId = originalIdOf(requireInScope(scope, disbursementId));
		List<DisbursementHistoryEntry> rows = repository.findHistory(scope, originalId, params.limit(), params.offset());
		return new Page<>(rows, repository.countHistory(scope, originalId), params.page(), params.limit());
	}

	/**
	 * One page of Disbursements of the caller's center, newest first (TBD-39). A blank farmerId means no filter; a
	 * Farmer of another center simply matches nothing. Read-only: no lock, no Ledger call.
	 *
	 * @throws InvalidRequestException when page is below 1 or limit is outside 1..100 (400)
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional(readOnly = true)
	public Page<DisbursementView> list(CallerScope scope, DisbursementStatus status, String farmerId, int page,
			int limit) {
		PageParams params = PageParams.of(page, limit);
		String farmer = farmerId == null || farmerId.isBlank() ? null : farmerId;
		return new Page<>(repository.findViewPage(scope, status, farmer, params.limit(), params.offset()),
				repository.countViews(scope, status, farmer), params.page(), params.limit());
	}

	/** @throws ResourceNotFoundException when the Disbursement is missing or in another Collection Center (404) */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional(readOnly = true)
	public DisbursementView get(CallerScope scope, String disbursementId) {
		return repository.findView(scope, disbursementId).orElseThrow(ResourceNotFoundException::new);
	}

	/** A Reversal id resolves to its original. */
	private static String originalIdOf(Disbursement requested) {
		return requested.isReversal() ? requested.reversalOfDisbursementId() : requested.disbursementId();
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

	/**
	 * Marks a CONFIRMED Disbursement DISPUTED with a reason (REQ-FUNC-DISB.6, Rule 7 item 1; ADR-0011 D3). No Ledger call:
	 * the balance does not change, and no core field is touched (INV-08). Order: find (404), the transition map and the
	 * Reversal-row check (409), reason (400), the Farmer row lock, compare-and-set update (409 when it lost). The Farmer
	 * row is locked BEFORE the Disbursement row is updated, the same order as the confirmation and the Reversal, because
	 * the update's join takes a shared lock on the Farmer row and the opposite order could deadlock (ADR-0015 D28).
	 *
	 * @throws ResourceNotFoundException when the Disbursement is missing or in another Collection Center (404)
	 * @throws DisbursementNotFlaggableException when it cannot move to DISPUTED, or is a Reversal row (409)
	 * @throws InvalidRequestException when the reason is missing, blank or over 500 characters (400)
	 */
	// TBD-07: Admin-only is an ASSUMPTION (FLAG_DISBURSEMENT).
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.FLAG_DISBURSEMENT)
	@Transactional
	public DisbursementResponse flagDisbursement(CallerScope scope, String disbursementId, FlagRequest request) {
		Disbursement current = requireInScope(scope, disbursementId);
		requireFlaggable(current);
		String reason = requireReason(request == null ? null : request.reason());
		farmers.lockFarmer(scope, current.farmerId());
		if (repository.markDisputed(scope, disbursementId, reason) != 1) {
			throw new DisbursementNotFlaggableException();
		}
		return requireInScope(scope, disbursementId).toResponse();
	}

	private static void requireFlaggable(Disbursement disbursement) {
		if (disbursement.isReversal() || !disbursement.status().canTransitionTo(DisbursementStatus.DISPUTED)) {
			throw new DisbursementNotFlaggableException();
		}
	}

	/** The stripped reason, which must be non-blank and at most 500 characters. */
	private static String requireReason(String reason) {
		if (reason == null || reason.isBlank()) {
			throw new InvalidRequestException();
		}
		String stripped = reason.strip();
		if (stripped.codePointCount(0, stripped.length()) > MAX_REASON_CHARACTERS) {
			throw new InvalidRequestException();
		}
		return stripped;
	}

	/**
	 * Creates the Reversal Disbursement of a DISPUTED/FLAGGED original and restores the balance by exactly its amount
	 * (REQ-FUNC-DISB.7, .8; INV-07; Rule 7 item 2; ADR-0011 D5 to D7). Deliberately not @Transactional: file IO stays
	 * outside the database transaction. Order: find (404), state (400), reason (400), justification (400), save the
	 * encrypted file, then one transaction (lock the Ledger first, re-read, existence check, insert the row, apply the
	 * increase once). Any failure after the file was saved deletes it. The reason is validated but not stored.
	 *
	 * @throws ResourceNotFoundException when the original is missing or in another Collection Center (404)
	 * @throws DisbursementNotFlaggedException when the original is not DISPUTED/FLAGGED (400)
	 * @throws InvalidRequestException when the reason is missing, blank or over 500 characters (400)
	 * @throws InvalidJustificationException when the file is missing, empty, oversize or not PDF/JPEG/PNG (400)
	 * @throws DisbursementAlreadyReversedException when the original already has a Reversal (409)
	 */
	// TBD-07: Admin-only is an ASSUMPTION (REVERSE_DISBURSEMENT).
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.REVERSE_DISBURSEMENT)
	public ReversalResponse createReversal(CallerScope scope, String approvingStaffId, String originalId,
			String reason, ProofUpload justification) {
		Disbursement original = requireInScope(scope, originalId);
		requireFlagged(original);
		requireReason(reason);
		ValidatedProof proof = validateJustification(justification);
		String reference = storage.save(proof.type(), proof.content());
		String reversalId = UUID.randomUUID().toString();
		reverseOrDiscard(scope, approvingStaffId, original, reversalId, reference);
		return requireInScope(scope, reversalId).toReversalResponse();
	}

	private static void requireFlagged(Disbursement disbursement) {
		if (!disbursement.status().isDisputedOrFlagged()) {
			throw new DisbursementNotFlaggedException();
		}
	}

	/** Reuses the Proof of Payment validator; its failure becomes the justification text. */
	private ValidatedProof validateJustification(ProofUpload justification) {
		try {
			return validator.validate(justification);
		}
		catch (InvalidProofOfPaymentException invalid) {
			throw new InvalidJustificationException();
		}
	}

	private void reverseOrDiscard(CallerScope scope, String approvingStaffId, Disbursement original,
			String reversalId, String reference) {
		try {
			transactions.executeWithoutResult(
					status -> reverse(scope, approvingStaffId, original, reversalId, reference));
		}
		catch (Throwable failed) {
			storage.deleteQuietly(reference);
			throw failed;
		}
	}

	/** Lock first (ADR-0008 D2), then the row, the existence check, the insert, then the one Ledger increase. */
	private void reverse(CallerScope scope, String approvingStaffId, Disbursement original, String reversalId,
			String reference) {
		LockedLedger locked = ledger.lockLedger(scope, original.farmerId());
		Disbursement fresh = requireInScope(scope, original.disbursementId());
		requireFlagged(fresh);
		requireNotReversed(scope, fresh);
		// OPEN ITEM — TBD-03: currently self-approved, approvingStaffId is NOT validated against original.initiatingStaffId; do not remove this comment without an explicit knowledge_base.md update.
		int inserted = repository.insertReversal(scope, fresh.disbursementId(), reversalId, approvingStaffId,
				LocalDate.now(clock), reference);
		if (inserted != 1) {
			throw new DisbursementNotFlaggedException();
		}
		ledger.applyReversalIncrease(locked, reversalId, fresh.amount());
	}

	private void requireNotReversed(CallerScope scope, Disbursement original) {
		if (repository.findReversalOf(scope, original.disbursementId()).isPresent()) {
			throw new DisbursementAlreadyReversedException();
		}
	}

	private Disbursement requireInScope(CallerScope scope, String disbursementId) {
		return repository.findById(scope, disbursementId).orElseThrow(ResourceNotFoundException::new);
	}

	private static boolean isPositiveAndFits(BigDecimal amount) {
		return amount != null && amount.signum() > 0 && amount.precision() - amount.scale() <= MAX_INTEGER_DIGITS;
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
		requireBody(request);
		requireIdentifiers(request);
		requireChoicesAndDate(request);
		return validAmount(request.amount());
	}

	private static void requireBody(DisbursementRequest request) {
		if (request == null) {
			throw new InvalidRequestException();
		}
	}

	private static void requireIdentifiers(DisbursementRequest request) {
		if (isBlank(request.farmerId())) {
			throw new InvalidRequestException();
		}
	}

	/** The method, the date and the cadence must all be present. */
	private static void requireChoicesAndDate(DisbursementRequest request) {
		if (request.method() == null || request.date() == null || request.frequencyContext() == null) {
			throw new InvalidRequestException();
		}
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}

	/** Positive, at most 2 decimals, at most 13 integer digits; the same rules as LedgerArithmetic. */
	private static BigDecimal validAmount(BigDecimal amount) {
		if (!isPositiveAndFits(amount)) {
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
