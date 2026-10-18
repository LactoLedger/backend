package lk.lactoledger.intake;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.farmer.FarmerCCService;
import lk.lactoledger.farmer.FarmerNotRegisteredException;
import lk.lactoledger.farmer.RegisteredFarmer;
import lk.lactoledger.ledger.LedgerEntryResult;
import lk.lactoledger.ledger.LedgerService;
import lk.lactoledger.ledger.LockedLedger;
import lk.lactoledger.pricing.IntakeValidationException;
import lk.lactoledger.pricing.LrTreatedAsClr;
import lk.lactoledger.pricing.PricingEngine;
import lk.lactoledger.pricing.PricingTier;
import lk.lactoledger.pricing.TierTable;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;

/**
 * IntakeService with mocked collaborators and a REAL PricingEngine (REQ-FUNC-PRICE.6, .7, .8, REQ-FUNC-FARMCC.2,
 * REQ-FUNC-LEDGER.2; ADR-0007 I1, I3). Fake ids, mobile number and amounts only.
 * Hand calculation (placeholder tiers, TBD-02/TBD-04): LR 30, Fat 4.0, volume 10 -> NF = 0.25 x 30 + 0.22 x 4 + 0.72
 * = 9.1000; SNF = 30 / 4 + 0.88 + 0.72 = 9.10; fat tier 4.0 x1.08, SNF tier 9.0 x1.05; payout = 10 x 90.00 x 1.08 x
 * 1.05 = 1020.60.
 * Traceability (SRS Appendix F): TC-BB-PRICE-06, TC-BB-PRICE-07, TC-BB-PRICE-08, TC-WB-PRICE-06, TC-WB-PRICE-07.
 */
class IntakeServiceTest {

	private static final CenterScope SCOPE = new CenterScope("center-1");
	private static final Instant NOW = Instant.parse("2026-10-18T23:59:59.987Z");
	/** Just before midnight UTC, so a wrong zone conversion or a missing truncation would change the value. */
	private static final Instant NOW_TRUNCATED = Instant.parse("2026-10-18T23:59:59Z");
	private static final RegisteredFarmer FARMER = new RegisteredFarmer("farmer-1", "center-1", "0700000000");

	private FarmerCCService farmers;
	private LedgerService ledger;
	private IntakeRepository repository;
	private ApplicationEventPublisher events;
	private LockedLedger locked;
	private IntakeService service;

	private static BigDecimal d(String value) {
		return new BigDecimal(value);
	}

	private static TierTable tiers(String m0, String m1, String m2, String m3, String t1, String t2, String t3) {
		return new TierTable(List.of(new PricingTier(d("0"), d(m0)), new PricingTier(d(t1), d(m1)),
				new PricingTier(d(t2), d(m2)), new PricingTier(d(t3), d(m3))));
	}

	@BeforeEach
	void setUp() {
		PricingEngine pricing = new PricingEngine(d("90.00"), tiers("0.90", "0.95", "1.00", "1.08", "3.0", "3.5", "4.0"),
				tiers("0.90", "0.97", "1.00", "1.05", "8.0", "8.5", "9.0"), new LrTreatedAsClr());
		farmers = mock(FarmerCCService.class);
		ledger = mock(LedgerService.class);
		repository = mock(IntakeRepository.class);
		events = mock(ApplicationEventPublisher.class);
		locked = mock(LockedLedger.class);
		service = new IntakeService(pricing, farmers, ledger, repository, events,
				Clock.fixed(NOW, ZoneOffset.UTC));
	}

	private static IntakeRequest request(String volume, String lr, String fat) {
		return new IntakeRequest("farmer-1", "center-1", volume == null ? null : d(volume),
				lr == null ? null : d(lr), fat == null ? null : d(fat));
	}

	private void happyStubs() {
		when(farmers.requireRegisteredFarmer(SCOPE, "farmer-1")).thenReturn(FARMER);
		when(ledger.lockLedger(SCOPE, "farmer-1")).thenReturn(locked);
		when(repository.insert(any(), any())).thenReturn("intake-1");
		when(ledger.applyIntakeIncrease(any(), any(), any()))
				.thenReturn(new LedgerEntryResult("entry-1", d("1520.60")));
	}

	private void verifyNothingHappened() {
		verifyNoInteractions(ledger, repository, events);
	}

	// Given a registered Farmer and the TC-BB-PRICE worked example (volume 10, LR 30, Fat 4.0)
	// When the Intake is recorded
	// Then price -> gate -> lock -> insert -> apply -> publish run in that order with exact arguments, and the payout
	//      passed to the Ledger equals the payout stored
	@Test
	void reqFuncPrice8_givenRegisteredFarmer_whenRecording_thenOrderedStepsWithExactArguments() {
		happyStubs();

		service.record(SCOPE, request("10", "30", "4.0"));

		NewIntake expected = new NewIntake("farmer-1", d("10.00"), d("30.00"), d("4.00"), d("9.10"), d("9.1000"),
				d("1020.60"), NOW_TRUNCATED);
		InOrder order = inOrder(farmers, ledger, repository, events);
		order.verify(farmers).requireRegisteredFarmer(SCOPE, "farmer-1");
		order.verify(ledger).lockLedger(SCOPE, "farmer-1");
		order.verify(repository).insert(SCOPE, expected);
		order.verify(ledger).applyIntakeIncrease(locked, "intake-1", d("1020.60"));
		order.verify(events).publishEvent(any(MilkIntakeRecordedEvent.class));
		verifyNoMoreInteractions(farmers, ledger, repository, events);
	}

	// Given a recorded Intake
	// When the response is mapped
	// Then it holds exactly the B.4 attributes at their column scales and the server timestamp, nothing else
	@Test
	void reqFuncPrice6_givenRecordedIntake_whenMappingResponse_thenFieldsAndScalesExact() {
		happyStubs();

		IntakeResponse response = service.record(SCOPE, request("10", "30", "4.0"));

		assertThat(response.intakeId()).isEqualTo("intake-1");
		assertThat(response.farmerId()).isEqualTo("farmer-1");
		assertThat(response.collectionCenterId()).isEqualTo("center-1");
		assertThat(response.volumeLiters()).isEqualTo(d("10.00"));
		assertThat(response.lr()).isEqualTo(d("30.00"));
		assertThat(response.fatPercent()).isEqualTo(d("4.00"));
		assertThat(response.snf()).isEqualTo(d("9.10"));
		assertThat(response.nf()).isEqualTo(d("9.1000"));
		assertThat(response.payoutAmount()).isEqualTo(d("1020.60"));
		assertThat(response.intakeTimestamp()).isEqualTo(NOW_TRUNCATED);
		assertThat(IntakeResponse.class.getRecordComponents()).extracting("name").containsExactly("intakeId",
				"farmerId", "collectionCenterId", "volumeLiters", "lr", "fatPercent", "snf", "nf", "payoutAmount",
				"intakeTimestamp");
	}

	// Given a recorded Intake
	// When the event is published
	// Then exactly one event carries what the SMS Receipt needs, with the balance from the Ledger, and prints no values
	@Test
	void reqFuncSms1_givenRecordedIntake_whenPublishing_thenExactlyOneEventWithReceiptContent() {
		happyStubs();

		IntakeResponse response = service.record(SCOPE, request("10", "30", "4.0"));

		ArgumentCaptor<MilkIntakeRecordedEvent> captor = ArgumentCaptor.forClass(MilkIntakeRecordedEvent.class);
		verify(events).publishEvent(captor.capture());
		assertThat(captor.getAllValues()).hasSize(1);
		MilkIntakeRecordedEvent event = captor.getValue();
		assertThat(event.intakeId()).isEqualTo("intake-1");
		assertThat(event.farmerId()).isEqualTo("farmer-1");
		assertThat(event.mobileNumber()).isEqualTo("0700000000");
		assertThat(event.volumeLiters()).isEqualTo(d("10.00"));
		assertThat(event.lr()).isEqualTo(d("30.00"));
		assertThat(event.fatPercent()).isEqualTo(d("4.00"));
		assertThat(event.snf()).isEqualTo(d("9.10"));
		assertThat(event.accumulatedBalance()).isEqualTo(d("1520.60"));
		assertThat(event.intakeTimestamp()).isEqualTo(NOW_TRUNCATED);
		assertThat(event.intakeTimestamp()).isEqualTo(response.intakeTimestamp());
		assertThat(event.toString()).isEqualTo("MilkIntakeRecordedEvent");
	}

	// Given a body whose center is not the caller's, or a caller who is not a center caller
	// When the Intake is recorded
	// Then AccessDenied before anything else is touched
	@Test
	void reqFuncAuth6_givenCenterMismatch_whenRecording_thenAccessDeniedAndNothingElseTouched() {
		CallerScope[] scopes = { new CenterScope("other-center"), new FarmerScope("farmer-1"), new AggregateScope() };
		for (CallerScope scope : scopes) {
			assertThatThrownBy(() -> service.record(scope, request("10", "30", "4.0")))
					.isInstanceOf(AccessDeniedException.class);
		}
		IntakeRequest noCenter = new IntakeRequest("farmer-1", null, d("10"), d("30"), d("4"));
		assertThatThrownBy(() -> service.record(SCOPE, noCenter)).isInstanceOf(AccessDeniedException.class);
		verifyNoInteractions(farmers);
		verifyNothingHappened();
	}

	// Given a blank or missing farmerId
	// When the Intake is recorded
	// Then InvalidRequestException and nothing else is touched
	@Test
	void reqFuncPrice7_givenBlankFarmerId_whenRecording_thenInvalidRequestAndNothingTouched() {
		for (String farmerId : new String[] { null, "", "   " }) {
			IntakeRequest blank = new IntakeRequest(farmerId, "center-1", d("10"), d("30"), d("4"));
			assertThatThrownBy(() -> service.record(SCOPE, blank)).isInstanceOf(InvalidRequestException.class);
		}
		verifyNoInteractions(farmers);
		verifyNothingHappened();
	}

	// Given invalid measurements (missing, zero, negative, over-scale, out of range)
	// When the Intake is recorded
	// Then IntakeValidationException, and no gate, Ledger call, insert or event (REQ-FUNC-PRICE.7)
	@Test
	void reqFuncPrice7_givenInvalidMeasurement_whenRecording_thenRejectedBeforeGateLedgerInsertAndEvent() {
		IntakeRequest[] invalid = { request(null, "30", "4"), request("0", "30", "4"), request("-1", "30", "4"),
				request("10.005", "30", "4"), request("100000000", "30", "4"), request("10", null, "4"),
				request("10", "-1", "4"), request("10", "30.001", "4"), request("10", "30", null),
				request("10", "30", "-0.01"), request("10", "30", "100.01"), request("10", "30", "4.005") };
		for (IntakeRequest bad : invalid) {
			assertThatThrownBy(() -> service.record(SCOPE, bad)).isInstanceOf(IntakeValidationException.class)
					.hasMessage("Invalid or missing intake measurement");
		}
		verifyNoInteractions(farmers);
		verifyNothingHappened();
	}

	// Given a Farmer that fails the consent gate (missing, other center or no consent)
	// When the Intake is recorded
	// Then the exception passes through and no Ledger call, insert or event happens (REQ-FUNC-FARMCC.2)
	@Test
	void reqFuncFarmcc2_givenGateFails_whenRecording_thenNoLedgerInsertOrEvent() {
		when(farmers.requireRegisteredFarmer(SCOPE, "farmer-1")).thenThrow(new FarmerNotRegisteredException());

		assertThatThrownBy(() -> service.record(SCOPE, request("10", "30", "4.0")))
				.isInstanceOf(FarmerNotRegisteredException.class);
		verifyNothingHappened();
	}

	// Given the Ledger lock fails, or the insert fails, or the apply fails
	// When the Intake is recorded
	// Then nothing after the failing step happens, and no event is published
	@Test
	void reqFuncPrice8_givenLedgerOrInsertFails_whenRecording_thenLaterStepsAndEventSkipped() {
		when(farmers.requireRegisteredFarmer(SCOPE, "farmer-1")).thenReturn(FARMER);
		when(ledger.lockLedger(SCOPE, "farmer-1")).thenThrow(new ResourceNotFoundException());
		assertThatThrownBy(() -> service.record(SCOPE, request("10", "30", "4.0")))
				.isInstanceOf(ResourceNotFoundException.class);
		verifyNoInteractions(repository, events);

		org.mockito.Mockito.reset(ledger);
		when(ledger.lockLedger(SCOPE, "farmer-1")).thenReturn(locked);
		when(repository.insert(any(), any())).thenThrow(new ResourceNotFoundException());
		assertThatThrownBy(() -> service.record(SCOPE, request("10", "30", "4.0")))
				.isInstanceOf(ResourceNotFoundException.class);
		verify(ledger, org.mockito.Mockito.never()).applyIntakeIncrease(any(), any(), any());
		verifyNoInteractions(events);

		org.mockito.Mockito.reset(repository);
		when(repository.insert(any(), any())).thenReturn("intake-1");
		when(ledger.applyIntakeIncrease(any(), any(), any())).thenThrow(new IllegalStateException("x"));
		assertThatThrownBy(() -> service.record(SCOPE, request("10", "30", "4.0")))
				.isInstanceOf(IllegalStateException.class);
		verifyNoInteractions(events);
	}
}
