package lk.lactoledger.intake;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.farmer.FarmerCCService;
import lk.lactoledger.farmer.RegisteredFarmer;
import lk.lactoledger.ledger.LedgerEntryResult;
import lk.lactoledger.ledger.LedgerService;
import lk.lactoledger.ledger.LockedLedger;
import lk.lactoledger.pricing.PricedIntake;
import lk.lactoledger.pricing.PricingEngine;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records one Milk Intake end to end (REQ-FUNC-PRICE.1 to .8, REQ-FUNC-FARMCC.2, REQ-FUNC-LEDGER.2). One transaction,
 * fixed order (ADR-0007 I1): own-center check, ids, price, consent gate, lock the Ledger, insert, apply the increase,
 * publish the event. Steps 1 to 4 write nothing. There is no pricing or balance arithmetic here: PricingEngine and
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
	private final ApplicationEventPublisher events;
	private final Clock clock;

	public IntakeService(PricingEngine pricing, FarmerCCService farmers, LedgerService ledger,
			IntakeRepository repository, ApplicationEventPublisher events, Clock clock) {
		this.pricing = pricing;
		this.farmers = farmers;
		this.ledger = ledger;
		this.repository = repository;
		this.events = events;
		this.clock = clock;
	}

	/**
	 * @throws AccessDeniedException when the body's collectionCenterId is not the caller's center (403)
	 * @throws InvalidRequestException when farmerId is blank (400 "Invalid request")
	 * @throws lk.lactoledger.pricing.IntakeValidationException for an invalid measurement (400)
	 * @throws lk.lactoledger.farmer.FarmerNotRegisteredException when the Farmer is missing, in another center or
	 *         without consent (404)
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional
	public IntakeResponse record(CallerScope scope, IntakeRequest request) {
		requireOwnCenter(scope, request.collectionCenterId());
		requireFarmerId(request.farmerId());
		PricedIntake priced = pricing.price(request.volumeLiters(), request.lr(), request.fatPercent());
		RegisteredFarmer farmer = farmers.requireRegisteredFarmer(scope, request.farmerId());
		LockedLedger locked = ledger.lockLedger(scope, farmer.farmerId());
		NewIntake intake = toNewIntake(request, farmer, priced);
		String intakeId = repository.insert(scope, intake);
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
		LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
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
