package lk.lactoledger.ledger;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.common.ResourceNotFoundException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only place a Farmer's Ledger changes (REQ-FUNC-LEDGER.5, Invariant 3). Increase path only (ADR-0007 L1). Both
 * methods run inside the caller's transaction (L2) and follow lock-then-apply (L3): lockLedger first, then the
 * caller's own inserts, then applyIntakeIncrease. Messages are fixed and carry no id, amount or balance.
 */
@Service
public class LedgerService {

	static final String DUPLICATE_INTAKE = "A ledger entry already exists for this intake";
	static final String INTAKE_NOT_FOR_FARMER = "Intake does not exist for this farmer";
	static final String INTAKE_ID_REQUIRED = "Intake id is required";
	static final String WRITE_FAILED = "Ledger balance update did not match the locked farmer";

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
}
