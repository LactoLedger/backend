package lk.lactoledger.intake;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.farmer.FarmerCCService;
import lk.lactoledger.farmer.RegisteredFarmer;
import lk.lactoledger.intake.IdempotencyKeyRepository.StoredIntake;
import lk.lactoledger.ledger.LedgerEntryResult;
import lk.lactoledger.ledger.LedgerService;
import lk.lactoledger.ledger.LockedLedger;
import lk.lactoledger.pricing.PricedIntake;
import lk.lactoledger.pricing.PricingEngine;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Records one Milk Intake end to end (REQ-FUNC-PRICE.1 to .8, REQ-FUNC-FARMCC.2, REQ-FUNC-LEDGER.2, REQ-NF-RELY-5.2).
 * <p>
 * The public entry point is NOT transactional (ADR-0019 D3): it runs the whole attempt in a {@link TransactionTemplate},
 * so a duplicate key can end that transaction BEFORE the original is read in a new one (MySQL REPEATABLE READ would
 * otherwise show an old snapshot). A programmatic template is used because a {@code @Transactional} method called from
 * another method of this bean would bypass the Spring proxy. Method security stays on the public entry point.
 * <p>
 * One attempt is one transaction in a fixed order (ADR-0007 I1, ADR-0019 D4): price (measurement validation), claim
 * the Idempotency-Key, consent gate, lock the Ledger, insert, attach the key, apply the increase, publish the event.
 * Everything before the claim writes nothing. There is no pricing or balance arithmetic here: PricingEngine and
 * LedgerService own it. No value is logged (I8).
 */
@Service
public class IntakeService {

	private static final int MEASUREMENT_SCALE = 2;
	private static final int NF_SCALE = 4;

	private final PricingEngine pricing;
	private final FarmerCCService farmers;
	private final LedgerService ledger;
	private final IntakeRepository repository;
	private final IdempotencyKeyRepository keys;
	private final ApplicationEventPublisher events;
	private final Clock clock;
	private final TransactionTemplate attempts;
	private final TransactionTemplate replays;

	public IntakeService(PricingEngine pricing, FarmerCCService farmers, LedgerService ledger,
			IntakeRepository repository, IdempotencyKeyRepository keys, ApplicationEventPublisher events, Clock clock,
			PlatformTransactionManager transactionManager) {
		this.pricing = pricing;
		this.farmers = farmers;
		this.ledger = ledger;
		this.repository = repository;
		this.keys = keys;
		this.events = events;
		this.clock = clock;
		this.attempts = new TransactionTemplate(transactionManager);
		this.replays = new TransactionTemplate(transactionManager);
		this.replays.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
		this.replays.setReadOnly(true);
	}

	/**
	 * @return the new record, or the original one when this center already used the key with the same request
	 * @throws AccessDeniedException when the body's collectionCenterId is not the caller's center (403)
	 * @throws InvalidRequestException when farmerId is blank (400 "Invalid request")
	 * @throws lk.lactoledger.pricing.IntakeValidationException for an invalid measurement (400)
	 * @throws lk.lactoledger.farmer.FarmerNotRegisteredException when the Farmer is missing, in another center or
	 *         without consent (404)
	 * @throws IdempotencyKeyConflictException when the key was used with a different request (409)
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	public IntakeResult record(CallerScope scope, IdempotencyKey key, IntakeRequest request) {
		requireOwnCenter(scope, request.collectionCenterId());
		requireFarmerId(request.farmerId());
		return attemptWithOneRetry(scope, key, request);
	}

	/**
	 * A lock failure (a deadlock victim or a lock wait timeout) rolled the whole attempt back, so there may be no
	 * committed original to read. The ENTIRE attempt runs once more: it claims the key, or meets the winner's
	 * duplicate and replays it (ADR-0019 D5). A second failure is not hidden.
	 */
	private IntakeResult attemptWithOneRetry(CallerScope scope, IdempotencyKey key, IntakeRequest request) {
		try {
			return attempt(scope, key, request);
		}
		catch (PessimisticLockingFailureException e) {
			return attempt(scope, key, request);
		}
	}

	/** The transaction has ended (committed, or rolled back by the duplicate signal) before a replay is read. */
	private IntakeResult attempt(CallerScope scope, IdempotencyKey key, IntakeRequest request) {
		try {
			return new IntakeResult(attempts.execute(status -> create(scope, key, request)), false);
		}
		catch (IdempotencyKeyAlreadyClaimedException claimed) {
			return replay(scope, key, claimed.requestHash());
		}
	}

	private IntakeResult replay(CallerScope scope, IdempotencyKey key, String requestHash) {
		StoredIntake stored = replays.execute(status -> keys.find(scope, key))
				.orElseThrow(() -> new IllegalStateException("Idempotency key has no committed Intake"));
		if (!stored.requestHash().equals(requestHash)) {
			throw new IdempotencyKeyConflictException();
		}
		return new IntakeResult(stored.response(), true);
	}

	private IntakeResponse create(CallerScope scope, IdempotencyKey key, IntakeRequest request) {
		PricedIntake priced = pricing.price(request.volumeLiters(), request.lr(), request.fatPercent());
		keys.claim(scope, key, IntakeFingerprint.of(request));
		RegisteredFarmer farmer = farmers.requireRegisteredFarmer(scope, request.farmerId());
		LockedLedger locked = ledger.lockLedger(scope, farmer.farmerId());
		NewIntake intake = toNewIntake(request, farmer, priced);
		String intakeId = repository.insert(scope, intake);
		keys.attach(scope, key, intakeId);
		LedgerEntryResult entry = ledger.applyIntakeIncrease(locked, intakeId, intake.payoutAmount());
		events.publishEvent(toEvent(intakeId, farmer, intake, entry));
		return toResponse(intakeId, farmer, intake);
	}

	/**
	 * The body's center must be the caller's own, checked before any database read. A null or blank id can never equal
	 * a real center id, so it is refused here as well (403), which makes a separate blank check for it unreachable.
	 */
	private static void requireOwnCenter(CallerScope scope, String collectionCenterId) {
		if (!(scope instanceof CenterScope center) || !center.collectionCenterId().equals(collectionCenterId)) {
			throw new AccessDeniedException("Intake is for another Collection Center");
		}
	}

	private static void requireFarmerId(String farmerId) {
		if (farmerId == null || farmerId.isBlank()) {
			throw new InvalidRequestException();
		}
	}

	/** Every value at its column scale; validation has already guaranteed that rescaling is exact. */
	private NewIntake toNewIntake(IntakeRequest request, RegisteredFarmer farmer, PricedIntake priced) {
		Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
		return new NewIntake(farmer.farmerId(), scaled(request.volumeLiters()), scaled(request.lr()),
				scaled(request.fatPercent()), scaled(priced.snf()), priced.nf().setScale(NF_SCALE),
				scaled(priced.payout()), now);
	}

	private static BigDecimal scaled(BigDecimal value) {
		return value.setScale(MEASUREMENT_SCALE);
	}

	private static MilkIntakeRecordedEvent toEvent(String intakeId, RegisteredFarmer farmer, NewIntake intake,
			LedgerEntryResult entry) {
		return new MilkIntakeRecordedEvent(intakeId, farmer.farmerId(), farmer.mobileNumber(), intake.volumeLiters(),
				intake.lr(), intake.fatPercent(), intake.snf(), entry.resultingBalance(), intake.intakeTimestamp());
	}

	private static IntakeResponse toResponse(String intakeId, RegisteredFarmer farmer, NewIntake intake) {
		return new IntakeResponse(intakeId, farmer.farmerId(), farmer.collectionCenterId(), intake.volumeLiters(),
				intake.lr(), intake.fatPercent(), intake.snf(), intake.nf(), intake.payoutAmount(),
				intake.intakeTimestamp());
	}
}
