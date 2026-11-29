package lk.lactoledger.intake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.farmer.FarmerCCService;
import lk.lactoledger.farmer.FarmerNotRegisteredException;
import lk.lactoledger.farmer.RegisteredFarmer;
import lk.lactoledger.ledger.LedgerEntryResult;
import lk.lactoledger.ledger.LedgerService;
import lk.lactoledger.ledger.LockedLedger;
import lk.lactoledger.pricing.IntakeValidationException;
import lk.lactoledger.pricing.LrTreatedAsClr;
import lk.lactoledger.pricing.PricedIntake;
import lk.lactoledger.pricing.PricingEngine;
import lk.lactoledger.pricing.PricingTier;
import lk.lactoledger.pricing.TierTable;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

/**
 * IntakeService over the whole valid input domain, with a REAL PricingEngine and mocked collaborators (INV-01, INV-03
 * producer side; knowledge_base.md 6c). Valid: the stored NF, SNF and payout equal what PricingEngine.price returns, at
 * the column scales; the Ledger increase equals the payout; exactly one MilkIntakeRecordedEvent. Invalid measurement, or a
 * failure from the farmer gate, the Ledger lock, the insert or the Ledger apply: zero events.
 * Values are built from hundredths with BigDecimal.valueOf(long, scale): no floating point.
 */
class IntakePropertyTest {

	private static final IdempotencyKey KEY = new IdempotencyKey("11111111-1111-4111-8111-111111111111");

	private static final CenterScope SCOPE = new CenterScope("center-1");
	private static final Instant NOW = Instant.parse("2026-10-18T23:59:59.987Z");
	private static final RegisteredFarmer FARMER = new RegisteredFarmer("farmer-1", "center-1", "0700000000");
	private static final BigDecimal MAX_VOLUME = new BigDecimal("99999999.99");

	private final PricingEngine pricing = new PricingEngine(d("90.00"),
			tiers("0.90", "0.95", "1.00", "1.08", "3.0", "3.5", "4.0"),
			tiers("0.90", "0.97", "1.00", "1.05", "8.0", "8.5", "9.0"), new LrTreatedAsClr());

	private static BigDecimal d(String value) {
		return new BigDecimal(value);
	}

	private static BigDecimal hundredths(long n) {
		return BigDecimal.valueOf(n, 2);
	}

	private static Arbitrary<BigDecimal> hundredths(long min, long max) {
		return Arbitraries.longs().between(min, max).map(IntakePropertyTest::hundredths);
	}

	private static TierTable tiers(String m0, String m1, String m2, String m3, String t1, String t2, String t3) {
		return new TierTable(List.of(new PricingTier(d("0"), d(m0)), new PricingTier(d(t1), d(m1)),
				new PricingTier(d(t2), d(m2)), new PricingTier(d(t3), d(m3))));
	}

	@Provide
	Arbitrary<BigDecimal> volumes() {
		return Arbitraries.oneOf(hundredths(1, 9_999_999_999L), hundredths(1, 5_000),
				Arbitraries.of(hundredths(1), MAX_VOLUME));
	}

	/** 0 to 3000.00, including the LRs that put SNF just below, on and just above 8.0, 8.5 and 9.0 (with Fat% 0). */
	@Provide
	Arbitrary<BigDecimal> lrs() {
		return Arbitraries.oneOf(hundredths(0, 300_000), hundredths(2_500, 4_000),
				Arbitraries.of(hundredths(0), hundredths(300_000), hundredths(2_911), hundredths(2_912),
						hundredths(2_913), hundredths(3_111), hundredths(3_112), hundredths(3_113), hundredths(3_311),
						hundredths(3_312), hundredths(3_313)));
	}

	/** 0 to 100, including both ends and the Fat% tier thresholds 3.0, 3.5 and 4.0 with their neighbours. */
	@Provide
	Arbitrary<BigDecimal> fats() {
		return Arbitraries.oneOf(hundredths(0, 10_000),
				Arbitraries.of(hundredths(0), hundredths(10_000), hundredths(299), hundredths(300), hundredths(301),
						hundredths(349), hundredths(350), hundredths(351), hundredths(399), hundredths(400),
						hundredths(401)));
	}

	private static IntakeRequest request(BigDecimal volume, BigDecimal lr, BigDecimal fat) {
		return new IntakeRequest("farmer-1", "center-1", volume, lr, fat);
	}

	private static final class Rig {

		final FarmerCCService farmers = mock(FarmerCCService.class);
		final LedgerService ledger = mock(LedgerService.class);
		final IntakeRepository repository = mock(IntakeRepository.class);
		final IdempotencyKeyRepository keys = mock(IdempotencyKeyRepository.class);
		final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
		final LockedLedger locked = mock(LockedLedger.class);
		final IntakeService service;

		Rig(PricingEngine pricing) {
			service = new IntakeService(pricing, farmers, ledger, repository, keys, events,
					Clock.fixed(NOW, ZoneOffset.UTC), mock(org.springframework.transaction.PlatformTransactionManager.class));
		}

		void happy() {
			when(farmers.requireRegisteredFarmer(SCOPE, "farmer-1")).thenReturn(FARMER);
			when(ledger.lockLedger(SCOPE, "farmer-1")).thenReturn(locked);
			when(repository.insert(any(), any())).thenReturn("intake-1");
			when(ledger.applyIntakeIncrease(any(), any(), any()))
					.thenAnswer(call -> new LedgerEntryResult("entry-1", call.<BigDecimal>getArgument(2)));
		}
	}

	// Given any valid Intake
	// When it is recorded
	// Then the stored NF, SNF and payout equal PricingEngine.price at the column scales, the Ledger increase equals the
	//      payout, and exactly one event is published, carrying the same SNF
	@Property(tries = 300)
	void reqFuncPrice8_invariant1_givenAnyValidIntake_whenRecorded_thenStoredValuesEqualEngineAndOneEvent(
			@ForAll("volumes") BigDecimal volume, @ForAll("lrs") BigDecimal lr, @ForAll("fats") BigDecimal fat) {
		Rig rig = new Rig(pricing);
		rig.happy();

		IntakeResponse response = rig.service.record(SCOPE, KEY, request(volume, lr, fat)).response();

		PricedIntake expected = pricing.price(volume, lr, fat);
		ArgumentCaptor<NewIntake> stored = ArgumentCaptor.forClass(NewIntake.class);
		verify(rig.repository).insert(any(), stored.capture());
		assertThat(stored.getValue().nf()).isEqualTo(expected.nf());
		assertThat(stored.getValue().nf().scale()).isEqualTo(4);
		assertThat(stored.getValue().snf()).isEqualTo(expected.snf());
		assertThat(stored.getValue().snf().scale()).isEqualTo(2);
		assertThat(stored.getValue().payoutAmount()).isEqualTo(expected.payout());
		assertThat(stored.getValue().payoutAmount().scale()).isEqualTo(2);
		assertThat(response.payoutAmount()).isEqualTo(expected.payout());
		verify(rig.ledger).applyIntakeIncrease(rig.locked, "intake-1", expected.payout());
		ArgumentCaptor<Object> published = ArgumentCaptor.forClass(Object.class);
		verify(rig.events, times(1)).publishEvent(published.capture());
		assertThat(published.getValue()).isInstanceOf(MilkIntakeRecordedEvent.class);
		MilkIntakeRecordedEvent event = (MilkIntakeRecordedEvent) published.getValue();
		assertThat(event.intakeId()).isEqualTo("intake-1");
		assertThat(event.snf()).isEqualTo(expected.snf());
	}

	// Given an Intake with one invalid measurement, in any position
	// When it is recorded
	// Then it is rejected before any collaborator is touched: no gate, no lock, no insert, no Ledger change, no event
	@Property(tries = 200)
	void reqFuncPrice7_givenInvalidMeasurement_whenRecorded_thenNoCollaboratorAndNoEvent(
			@ForAll("invalidRequests") IntakeRequest bad) {
		Rig rig = new Rig(pricing);
		rig.happy();

		assertThatThrownBy(() -> rig.service.record(SCOPE, KEY, bad)).isInstanceOf(IntakeValidationException.class);

		verifyNoInteractions(rig.farmers, rig.ledger, rig.repository, rig.keys, rig.events);
	}

	@Provide
	Arbitrary<IntakeRequest> invalidRequests() {
		Arbitrary<BigDecimal> negatives = Arbitraries.longs().between(1, 1_000_000L).map(n -> hundredths(-n));
		Arbitrary<BigDecimal> overScale = Arbitraries.longs().between(0, 100_000L)
				.map(n -> BigDecimal.valueOf(n * 10 + 1, 3));
		Arbitrary<BigDecimal> badVolumes = Arbitraries.oneOf(Arbitraries.just((BigDecimal) null),
				Arbitraries.just(BigDecimal.ZERO), negatives, overScale, hundredths(10_000_000_000L, 20_000_000_000L));
		Arbitrary<BigDecimal> badLrs = Arbitraries.oneOf(Arbitraries.just((BigDecimal) null), negatives, overScale,
				hundredths(1_000_000, 2_000_000));
		Arbitrary<BigDecimal> badFats = Arbitraries.oneOf(Arbitraries.just((BigDecimal) null), negatives, overScale,
				hundredths(10_001, 100_000));
		return Arbitraries.oneOf(
				Combinators.combine(badVolumes, lrs(), fats()).as(IntakePropertyTest::request),
				Combinators.combine(volumes(), badLrs, fats()).as(IntakePropertyTest::request),
				Combinators.combine(volumes(), lrs(), badFats).as(IntakePropertyTest::request));
	}

	enum Failure { FARMER_GATE, LEDGER_LOCK, INSERT, LEDGER_APPLY }

	// Given a valid Intake and a failure at one step (farmer gate, Ledger lock, insert, Ledger apply)
	// When it is recorded
	// Then the failure propagates and no event is published
	@Property(tries = 200)
	void reqFuncPrice8_invariant3_givenFailureAtAnyStep_whenRecorded_thenNoEventPublished(
			@ForAll("volumes") BigDecimal volume, @ForAll("lrs") BigDecimal lr, @ForAll("fats") BigDecimal fat,
			@ForAll Failure failure) {
		Rig rig = new Rig(pricing);
		rig.happy();
		switch (failure) {
			case FARMER_GATE -> when(rig.farmers.requireRegisteredFarmer(SCOPE, "farmer-1"))
					.thenThrow(new FarmerNotRegisteredException());
			case LEDGER_LOCK -> when(rig.ledger.lockLedger(SCOPE, "farmer-1"))
					.thenThrow(new ResourceNotFoundException());
			case INSERT -> when(rig.repository.insert(any(), any())).thenThrow(new IllegalStateException("insert"));
			case LEDGER_APPLY -> when(rig.ledger.applyIntakeIncrease(any(), any(), any()))
					.thenThrow(new IllegalStateException("apply"));
		}

		assertThatThrownBy(() -> rig.service.record(SCOPE, KEY, request(volume, lr, fat)))
				.isInstanceOf(RuntimeException.class);

		verify(rig.events, never()).publishEvent(any(Object.class));
	}
}
