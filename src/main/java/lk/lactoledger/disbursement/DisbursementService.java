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

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates a Disbursement in INITIATED status (REQ-FUNC-DISB.1, .2, .11; SRS Appendix C.3 steps 1 to 3). Fixed order,
 * nothing written until every check has passed: shape, cadence, bank eligibility (BANK only), the Invariant 4
 * pre-check, then the insert. It never locks the Ledger or applies a change to it (INV-05): the balance is untouched
 * until a later stage confirms the Disbursement. The amount rules mirror LedgerArithmetic.normaliseDecreaseAmount,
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

	public DisbursementService(CollectionCenterService centers, FarmerCCService farmers, LedgerService ledger,
			DisbursementRepository repository) {
		this.centers = centers;
		this.farmers = farmers;
		this.ledger = ledger;
		this.repository = repository;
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
