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
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;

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
	private static final IdempotencyKey KEY = new IdempotencyKey("11111111-1111-4111-8111-111111111111");
	private static final Instant NOW = Instant.parse("2026-10-18T23:59:59.987Z");
	/** Just before midnight UTC, so a wrong zone conversion or a missing truncation would change the value. */
	private static final Instant NOW_TRUNCATED = Instant.parse("2026-10-18T23:59:59Z");
	private static final RegisteredFarmer FARMER = new RegisteredFarmer("farmer-1", "center-1", "0700000000");

	private FarmerCCService farmers;
	private LedgerService ledger;
	private IntakeRepository repository;
	private IdempotencyKeyRepository keys;
	private PlatformTransactionManager transactions;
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
		keys = mock(IdempotencyKeyRepository.class);
		transactions = mock(PlatformTransactionManager.class);
		events = mock(ApplicationEventPublisher.class);
		locked = mock(LockedLedger.class);
		service = new IntakeService(pricing, farmers, ledger, repository, keys, events,
				Clock.fixed(NOW, ZoneOffset.UTC), transactions);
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
		verifyNoInteractions(ledger, repository, keys, events);
	}

	// Given a registered Farmer and the TC-BB-PRICE worked example (volume 10, LR 30, Fat 4.0)
	// When the Intake is recorded
	// Then price -> gate -> lock -> insert -> apply -> publish run in that order with exact arguments, and the payout
	//      passed to the Ledger equals the payout stored
	@Test
	void reqFuncPrice8_givenRegisteredFarmer_whenRecording_thenOrderedStepsWithExactArguments() {
		happyStubs();

		service.record(SCOPE, KEY, request("10", "30", "4.0"));

		NewIntake expected = new NewIntake("farmer-1", d("10.00"), d("30.00"), d("4.00"), d("9.10"), d("9.1000"),
				d("1020.60"), NOW_TRUNCATED);
		InOrder order = inOrder(keys, farmers, ledger, repository, events);
		order.verify(keys).claim(SCOPE, KEY, IntakeFingerprint.of(request("10", "30", "4.0")));
		order.verify(farmers).requireRegisteredFarmer(SCOPE, "farmer-1");
		order.verify(ledger).lockLedger(SCOPE, "farmer-1");
		order.verify(repository).insert(SCOPE, expected);
		order.verify(keys).attach(SCOPE, KEY, "intake-1");
		order.verify(ledger).applyIntakeIncrease(locked, "intake-1", d("1020.60"));
		order.verify(events).publishEvent(any(MilkIntakeRecordedEvent.class));
		verifyNoMoreInteractions(keys, farmers, ledger, repository, events);
	}

	// Given a recorded Intake
	// When the response is mapped
	// Then it holds exactly the B.4 attributes at their column scales and the server timestamp, nothing else
	@Test
	void reqFuncPrice6_givenRecordedIntake_whenMappingResponse_thenFieldsAndScalesExact() {
		happyStubs();

		IntakeResponse response = service.record(SCOPE, KEY, request("10", "30", "4.0")).response();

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

		IntakeResponse response = service.record(SCOPE, KEY, request("10", "30", "4.0")).response();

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
			assertThatThrownBy(() -> service.record(scope, KEY, request("10", "30", "4.0")))
					.isInstanceOf(AccessDeniedException.class);
		}
		IntakeRequest noCenter = new IntakeRequest("farmer-1", null, d("10"), d("30"), d("4"));
		assertThatThrownBy(() -> service.record(SCOPE, KEY, noCenter)).isInstanceOf(AccessDeniedException.class);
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
			assertThatThrownBy(() -> service.record(SCOPE, KEY, blank)).isInstanceOf(InvalidRequestException.class);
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
			assertThatThrownBy(() -> service.record(SCOPE, KEY, bad)).isInstanceOf(IntakeValidationException.class)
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

		assertThatThrownBy(() -> service.record(SCOPE, KEY, request("10", "30", "4.0")))
				.isInstanceOf(FarmerNotRegisteredException.class);
		// The key was claimed before the gate (ADR-0019 D4) and is never attached: its transaction rolls back.
		verify(keys).claim(SCOPE, KEY, hashOf("10", "30", "4.0"));
		verifyNoMoreInteractions(keys);
		verifyNoInteractions(ledger, repository, events);
	}

	// Given the Ledger lock fails, or the insert fails, or the apply fails
	// When the Intake is recorded
	// Then nothing after the failing step happens, and no event is published
	@Test
	void reqFuncPrice8_givenLedgerOrInsertFails_whenRecording_thenLaterStepsAndEventSkipped() {
		when(farmers.requireRegisteredFarmer(SCOPE, "farmer-1")).thenReturn(FARMER);
		when(ledger.lockLedger(SCOPE, "farmer-1")).thenThrow(new ResourceNotFoundException());
		assertThatThrownBy(() -> service.record(SCOPE, KEY, request("10", "30", "4.0")))
				.isInstanceOf(ResourceNotFoundException.class);
		verifyNoInteractions(repository, events);

		org.mockito.Mockito.reset(ledger);
		when(ledger.lockLedger(SCOPE, "farmer-1")).thenReturn(locked);
		when(repository.insert(any(), any())).thenThrow(new ResourceNotFoundException());
		assertThatThrownBy(() -> service.record(SCOPE, KEY, request("10", "30", "4.0")))
				.isInstanceOf(ResourceNotFoundException.class);
		verify(ledger, org.mockito.Mockito.never()).applyIntakeIncrease(any(), any(), any());
		verifyNoInteractions(events);

		org.mockito.Mockito.reset(repository);
		when(repository.insert(any(), any())).thenReturn("intake-1");
		when(ledger.applyIntakeIncrease(any(), any(), any())).thenThrow(new IllegalStateException("x"));
		assertThatThrownBy(() -> service.record(SCOPE, KEY, request("10", "30", "4.0")))
				.isInstanceOf(IllegalStateException.class);
		verifyNoInteractions(events);
	}

	// ---- REQ-NF-RELY-5.2: idempotency ----------------------------------------------------------------------

	private String hashOf(String volume, String lr, String fat) {
		return IntakeFingerprint.of(request(volume, lr, fat));
	}

	private IntakeResponse original() {
		return new IntakeResponse("intake-0", "farmer-1", "center-1", d("10.00"), d("30.00"), d("4.00"), d("9.10"),
				d("9.1000"), d("1020.60"), NOW_TRUNCATED);
	}

	private void keyAlreadyClaimedBy(String hash) {
		org.mockito.Mockito.doThrow(new IdempotencyKeyAlreadyClaimedException(hashOf("10", "30", "4.0"), null))
				.when(keys).claim(any(), any(), any());
		when(keys.find(SCOPE, KEY)).thenReturn(java.util.Optional.of(
				new IdempotencyKeyRepository.StoredIntake(hash, original())));
	}

	// Given the key is already stored with the same request values (10 and 10.00 are the same value)
	// When the Intake is recorded again
	// Then the original is returned as a replay, and no gate, lock, insert, event or key write happens; the claim
	//      transaction was rolled back (ended) and the original was read in a NEW read-only transaction
	@Test
	void reqNfRely52_givenSameKeyAndSameBody_whenRecording_thenOriginalReplayedAndNothingWritten() {
		keyAlreadyClaimedBy(hashOf("10.00", "30.0", "4"));

		IntakeResult result = service.record(SCOPE, KEY, request("10", "30", "4.0"));

		assertThat(result.replayed()).isTrue();
		assertThat(result.response()).isEqualTo(original());
		verifyNoInteractions(farmers, ledger, repository, events);
		verify(keys, org.mockito.Mockito.never()).attach(any(), any(), any());
		ArgumentCaptor<TransactionDefinition> definitions = ArgumentCaptor.forClass(TransactionDefinition.class);
		InOrder order = inOrder(transactions);
		order.verify(transactions).getTransaction(definitions.capture());
		order.verify(transactions).rollback(any());
		order.verify(transactions).getTransaction(definitions.capture());
		order.verify(transactions).commit(any());
		assertThat(definitions.getAllValues()).extracting(TransactionDefinition::getPropagationBehavior)
				.containsExactly(TransactionDefinition.PROPAGATION_REQUIRED,
						TransactionDefinition.PROPAGATION_REQUIRES_NEW);
		assertThat(definitions.getAllValues().get(1).isReadOnly()).isTrue();
	}

	// Given the key is already stored with a different request
	// When the Intake is recorded
	// Then IdempotencyKeyConflictException (409) and nothing is written
	@Test
	void reqNfRely52_givenSameKeyAndDifferentBody_whenRecording_thenConflictAndNothingWritten() {
		keyAlreadyClaimedBy(hashOf("11", "30", "4.0"));

		assertThatThrownBy(() -> service.record(SCOPE, KEY, request("10", "30", "4.0")))
				.isInstanceOf(IdempotencyKeyConflictException.class)
				.hasMessage("Idempotency-Key was already used with a different request");
		verifyNoInteractions(farmers, ledger, repository, events);
	}

	// Given a duplicate key whose original cannot be found (it should never happen)
	// When the Intake is recorded
	// Then IllegalStateException (500), never a silent success or a second Intake
	@Test
	void reqNfRely52_givenDuplicateKeyWithoutOriginal_whenRecording_thenIllegalState() {
		keyAlreadyClaimedBy("x");
		when(keys.find(SCOPE, KEY)).thenReturn(java.util.Optional.empty());

		assertThatThrownBy(() -> service.record(SCOPE, KEY, request("10", "30", "4.0")))
				.isInstanceOf(IllegalStateException.class);
		verifyNoInteractions(farmers, ledger, repository, events);
	}

	// Given the first attempt loses a deadlock (a PessimisticLockingFailureException)
	// When the Intake is recorded
	// Then the WHOLE attempt runs once more (claim included) and its result is returned, as a new record, not a replay
	@Test
	void reqNfRely52_givenLockFailureOnce_whenRecording_thenWholeAttemptRetriedOnce() {
		happyStubs();
		when(farmers.requireRegisteredFarmer(SCOPE, "farmer-1")).thenThrow(new CannotAcquireLockException("x"))
				.thenReturn(FARMER);

		IntakeResult result = service.record(SCOPE, KEY, request("10", "30", "4.0"));

		assertThat(result.replayed()).isFalse();
		verify(keys, org.mockito.Mockito.times(2)).claim(SCOPE, KEY, hashOf("10", "30", "4.0"));
		verify(repository).insert(any(), any());
		verify(events).publishEvent(any(MilkIntakeRecordedEvent.class));
		verify(transactions).rollback(any());
		verify(transactions).commit(any());
	}

	// Given every attempt loses the lock
	// When the Intake is recorded
	// Then there is exactly one retry (two attempts) and the failure is not hidden
	@Test
	void reqNfRely52_givenLockFailureTwice_whenRecording_thenOneRetryThenFailureReported() {
		when(farmers.requireRegisteredFarmer(SCOPE, "farmer-1")).thenThrow(new CannotAcquireLockException("x"));

		assertThatThrownBy(() -> service.record(SCOPE, KEY, request("10", "30", "4.0")))
				.isInstanceOf(PessimisticLockingFailureException.class);
		verify(keys, org.mockito.Mockito.times(2)).claim(any(), any(), any());
		verifyNoInteractions(ledger, repository, events);
	}

	// Given a failure after the key was claimed (the Ledger step fails)
	// When the Intake is recorded
	// Then the single attempt transaction is rolled back and never committed, and no event is published
	@Test
	void reqNfRely52_givenFailureAfterClaim_whenRecording_thenTransactionRolledBackNotCommitted() {
		when(farmers.requireRegisteredFarmer(SCOPE, "farmer-1")).thenReturn(FARMER);
		when(ledger.lockLedger(SCOPE, "farmer-1")).thenThrow(new IllegalStateException("x"));

		assertThatThrownBy(() -> service.record(SCOPE, KEY, request("10", "30", "4.0")))
				.isInstanceOf(IllegalStateException.class);

		verify(keys).claim(any(), any(), any());
		verify(transactions).rollback(any());
		verify(transactions, org.mockito.Mockito.never()).commit(any());
		verifyNoInteractions(events);
	}
}
