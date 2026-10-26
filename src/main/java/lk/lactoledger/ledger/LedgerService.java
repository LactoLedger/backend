package lk.lactoledger.ledger;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.common.ResourceNotFoundException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only place a Farmer's Ledger changes (REQ-FUNC-LEDGER.5, Invariant 3): the Intake increase (ADR-0007 L1) and the
 * Disbursement decrease. The lock and apply methods run inside the caller's transaction (L2) and follow
 * lock-then-apply (L3): lockLedger first, then the caller's own inserts, then applyIntakeIncrease or
 * applyDisbursementDecrease. Messages are fixed and carry no id, amount or balance.
 */
@Service
public class LedgerService {

	static final String DUPLICATE_INTAKE = "A ledger entry already exists for this intake";
	static final String INTAKE_NOT_FOR_FARMER = "Intake does not exist for this farmer";
	static final String INTAKE_ID_REQUIRED = "Intake id is required";
	static final String DUPLICATE_DISBURSEMENT = "A ledger entry already exists for this disbursement";
	static final String DISBURSEMENT_NOT_CONFIRMED_FOR_FARMER = "Disbursement is not a confirmed disbursement of this farmer for this amount";
	static final String DISBURSEMENT_ID_REQUIRED = "Disbursement id is required";
	static final String REVERSAL_NOT_VALID_FOR_FARMER = "Disbursement is not a confirmed reversal of a flagged disbursement of this farmer for this amount";
	/** Fixed text: ADR-0007 I8 allows no id, amount or balance in a log line. */
	static final String AUDIT_DIVERGENCE = "Ledger audit found a stored balance that differs from the replayed history";
	static final String WRITE_FAILED = "Ledger balance update did not match the locked farmer";

	private static final Logger log = LoggerFactory.getLogger(LedgerService.class);

	private final LedgerRepository repository;
	private final Clock clock;

	public LedgerService(LedgerRepository repository, Clock clock) {
		this.repository = repository;
		this.clock = clock;
	}

	/**
	 * Locks the Farmer's Ledger until the caller's transaction ends and reads its balance. Call it BEFORE inserting
	 * the Intake row (L3).
	 *
	 * @throws ResourceNotFoundException when the Farmer is missing or belongs to another Collection Center
	 * @throws org.springframework.security.access.AccessDeniedException when the scope is not a center scope
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional(propagation = Propagation.MANDATORY)
	public LockedLedger lockLedger(CallerScope scope, String farmerId) {
		BigDecimal balance = repository.lockBalance(scope, farmerId).orElseThrow(ResourceNotFoundException::new);
		return new LockedLedger(scope, farmerId, balance);
	}

	/**
	 * Applies the one INTAKE_INCREASE of an Intake (REQ-FUNC-LEDGER.2): updates farmer.ledger_balance and appends
	 * the ledger_entry. Every check runs before the first write; the Intake row must already be inserted.
	 *
	 * @throws IllegalArgumentException when the intake id or the amount is invalid (L5)
	 * @throws IllegalStateException when the entry for this intake exists (L4), the ledger was already applied, the
	 *         intake is not the Farmer's, or the balance would not fit
	 */
	@RequiresCollectionCenterRole
	@Transactional(propagation = Propagation.MANDATORY)
	public LedgerEntryResult applyIntakeIncrease(LockedLedger ledger, String intakeId, BigDecimal amount) {
		LedgerEventType.requireSupported(LedgerEventType.INTAKE_INCREASE);
		if (intakeId == null || intakeId.isBlank()) {
			throw new IllegalArgumentException(INTAKE_ID_REQUIRED);
		}
		BigDecimal validAmount = LedgerArithmetic.normaliseAmount(amount);
		BigDecimal newBalance = LedgerArithmetic.increase(ledger.balance(), validAmount);
		if (repository.existsEntryForIntake(ledger.scope(), ledger.farmerId(), intakeId)) {
			throw new IllegalStateException(DUPLICATE_INTAKE);
		}
		ledger.consume();
		String entryId = UUID.randomUUID().toString();
		writeIncrease(ledger, entryId, intakeId, validAmount, newBalance);
		return new LedgerEntryResult(entryId, newBalance);
	}

	private void writeIncrease(LockedLedger ledger, String entryId, String intakeId, BigDecimal amount,
			BigDecimal newBalance) {
		if (repository.updateBalance(ledger.scope(), ledger.farmerId(), newBalance) != 1) {
			throw new IllegalStateException(WRITE_FAILED);
		}
		LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
		if (repository.insertIntakeIncrease(ledger.scope(), entryId, ledger.farmerId(), intakeId, amount,
				newBalance, now) != 1) {
			throw new IllegalStateException(INTAKE_NOT_FOR_FARMER);
		}
	}

	/**
	 * Applies the one DISBURSEMENT_DECREASE of a CONFIRMED Disbursement (REQ-FUNC-LEDGER.3, .4; INV-05). Contract: the
	 * Disbursement row must already be saved as CONFIRMED in the same transaction (SRS Appendix C.3, step 3 then 4).
	 * The non-negative check here, under the lock, is the authoritative one. A Reversal Disbursement is refused here;
	 * its increase is {@link #applyReversalIncrease} (ADR-0011).
	 *
	 * @param amount the Disbursement's positive amount; the entry stores it negated
	 * @throws IllegalArgumentException when the disbursement id or the amount is invalid
	 * @throws InsufficientLedgerBalanceException when the amount is greater than the locked balance
	 * @throws IllegalStateException when an entry for this Disbursement exists, the ledger was already applied, or the
	 *         Disbursement is not this Farmer's CONFIRMED, non-Reversal Disbursement of this amount
	 */
	@RequiresCollectionCenterRole
	@Transactional(propagation = Propagation.MANDATORY)
	public LedgerEntryResult applyDisbursementDecrease(LockedLedger ledger, String disbursementId,
			BigDecimal amount) {
		LedgerEventType.requireSupported(LedgerEventType.DISBURSEMENT_DECREASE);
		if (disbursementId == null || disbursementId.isBlank()) {
			throw new IllegalArgumentException(DISBURSEMENT_ID_REQUIRED);
		}
		BigDecimal validAmount = LedgerArithmetic.normaliseDecreaseAmount(amount);
		BigDecimal newBalance = LedgerArithmetic.decrease(ledger.balance(), validAmount);
		if (repository.existsEntryForDisbursement(ledger.scope(), ledger.farmerId(), disbursementId)) {
			throw new IllegalStateException(DUPLICATE_DISBURSEMENT);
		}
		ledger.consume();
		String entryId = UUID.randomUUID().toString();
		writeDecrease(ledger, entryId, disbursementId, validAmount, newBalance);
		return new LedgerEntryResult(entryId, newBalance);
	}

	/**
	 * Applies the one REVERSAL_INCREASE of a Reversal Disbursement (REQ-FUNC-DISB.7, INV-07; Invariant 2; ADR-0011 D1, D2):
	 * the balance rises by exactly the original Disbursement's amount. Contract as for the decrease: lock first, and the
	 * Reversal row (CONFIRMED, linked to a DISPUTED/FLAGGED original that has its decrease entry) must already be saved in
	 * the same transaction. An increase never needs a balance, so a Farmer at 0.00 can be reversed.
	 *
	 * @param amount the Reversal's positive amount (the original's); the entry stores it positive
	 * @throws IllegalArgumentException when the Reversal id or the amount is invalid
	 * @throws IllegalStateException when an entry for this Reversal exists, the ledger was already applied, the result
	 *         does not fit, or the Reversal is not this Farmer's valid Reversal of this amount
	 */
	@RequiresCollectionCenterRole
	@Transactional(propagation = Propagation.MANDATORY)
	public LedgerEntryResult applyReversalIncrease(LockedLedger ledger, String reversalDisbursementId,
			BigDecimal amount) {
		LedgerEventType.requireSupported(LedgerEventType.REVERSAL_INCREASE);
		if (reversalDisbursementId == null || reversalDisbursementId.isBlank()) {
			throw new IllegalArgumentException(DISBURSEMENT_ID_REQUIRED);
		}
		BigDecimal validAmount = LedgerArithmetic.normaliseDecreaseAmount(amount);
		BigDecimal newBalance = LedgerArithmetic.increase(ledger.balance(), validAmount);
		if (repository.existsEntryForDisbursement(ledger.scope(), ledger.farmerId(), reversalDisbursementId)) {
			throw new IllegalStateException(DUPLICATE_DISBURSEMENT);
		}
		ledger.consume();
		String entryId = UUID.randomUUID().toString();
		writeReversal(ledger, entryId, reversalDisbursementId, validAmount, newBalance);
		return new LedgerEntryResult(entryId, newBalance);
	}

	private void writeReversal(LockedLedger ledger, String entryId, String reversalId, BigDecimal amount,
			BigDecimal newBalance) {
		if (repository.updateBalance(ledger.scope(), ledger.farmerId(), newBalance) != 1) {
			throw new IllegalStateException(WRITE_FAILED);
		}
		LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
		if (repository.insertReversalIncrease(ledger.scope(), entryId, ledger.farmerId(), reversalId, amount,
				newBalance, now) != 1) {
			throw new IllegalStateException(REVERSAL_NOT_VALID_FOR_FARMER);
		}
	}

	private void writeDecrease(LockedLedger ledger, String entryId, String disbursementId, BigDecimal amount,
			BigDecimal newBalance) {
		if (repository.updateBalance(ledger.scope(), ledger.farmerId(), newBalance) != 1) {
			throw new IllegalStateException(WRITE_FAILED);
		}
		LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
		if (repository.insertDisbursementDecrease(ledger.scope(), entryId, ledger.farmerId(), disbursementId,
				amount, newBalance, now) != 1) {
			throw new IllegalStateException(DISBURSEMENT_NOT_CONFIRMED_FOR_FARMER);
		}
	}

	/**
	 * Read-only pre-check for Disbursement creation (REQ-FUNC-LEDGER.4): whether {@code amount} is more than the
	 * Farmer's current balance. Not authoritative: it takes no lock and ignores other open Disbursements; the check
	 * in {@link #applyDisbursementDecrease} under the lock decides.
	 *
	 * @throws ResourceNotFoundException when the Farmer is missing or belongs to another Collection Center
	 * @throws IllegalArgumentException when the amount is not a valid Disbursement amount
	 */
	// SUPPORTS: a plain read that works inside a caller's transaction and outside one (MANDATORY would force one).
	@RequiresCollectionCenterRole
	@Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
	public boolean wouldGoNegative(CallerScope scope, String farmerId, BigDecimal amount) {
		BigDecimal validAmount = LedgerArithmetic.normaliseDecreaseAmount(amount);
		BigDecimal balance = repository.readBalance(scope, farmerId).orElseThrow(ResourceNotFoundException::new);
		return LedgerArithmetic.wouldGoNegative(balance, validAmount);
	}

	/**
	 * The Farmer's current Ledger balance (REQ-FUNC-LEDGER.1), read without a lock at scale 2.
	 *
	 * @throws ResourceNotFoundException when the Farmer is missing or belongs to another Collection Center
	 * @throws IllegalStateException when the stored balance is not a valid Ledger balance
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional(readOnly = true)
	public LedgerBalanceView getBalance(CallerScope scope, String farmerId) {
		BigDecimal balance = repository.readBalance(scope, farmerId).orElseThrow(ResourceNotFoundException::new);
		return new LedgerBalanceView(farmerId, LedgerArithmetic.normaliseBalance(balance));
	}

	/**
	 * Every Ledger entry of the Farmer, oldest first, for the ACCESS export of a Data Subject request (ADR-0015 D13).
	 * Read-only: it writes nothing, takes no lock and does no arithmetic.
	 *
	 * @throws ResourceNotFoundException when the Farmer is missing or belongs to another Collection Center
	 */
	// TBD-07: Staff and Admin identical here; the export adds the Admin-only assumption on its own method.
	@RequiresCollectionCenterRole
	@Transactional(readOnly = true)
	public List<LedgerEntryRow> listEntries(CallerScope scope, String farmerId) {
		repository.readBalance(scope, farmerId).orElseThrow(ResourceNotFoundException::new);
		return repository.findEntriesOfFarmer(scope, farmerId);
	}

	/**
	 * Replays the Farmer's Ledger history from zero (the sum of every entry amount, REQ-FUNC-LEDGER.7) and compares it
	 * with the stored balance. Read-only and lock-free. A mismatch is a result (consistent = false), not an error; it
	 * is logged once as a fixed warning.
	 *
	 * @throws ResourceNotFoundException when the Farmer is missing or belongs to another Collection Center
	 */
	// TBD-07: Staff and Admin identical here; the audit endpoint adds the Admin-only assumption on its own method.
	@RequiresCollectionCenterRole
	@Transactional(readOnly = true)
	public LedgerAudit replayBalance(CallerScope scope, String farmerId) {
		LedgerBalances balances = repository.readBalances(scope, farmerId).orElseThrow(ResourceNotFoundException::new);
		boolean consistent = LedgerArithmetic.balancesMatch(balances.replayed(), balances.stored());
		if (!consistent) {
			log.warn(AUDIT_DIVERGENCE);
		}
		return new LedgerAudit(LedgerArithmetic.atScaleTwo(balances.replayed()),
				LedgerArithmetic.atScaleTwo(balances.stored()), consistent);
	}
}
