package lk.lactoledger.disbursement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.collectioncenter.DisbursementFrequency;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.disbursement.DisbursementIdempotencyRepository.StoredKey;
import lk.lactoledger.intake.IdempotencyKey;
import lk.lactoledger.intake.IdempotencyKeyConflictException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.transaction.support.TransactionOperations;

/** The idempotent create (ADR-0022) with mocked collaborators and no real transaction. Fake values only. */
class DisbursementCreationTest {

	private static final CenterScope SCOPE = new CenterScope("center-1");
	private static final IdempotencyKey KEY = new IdempotencyKey("11111111-1111-4111-8111-111111111111");
	private static final DisbursementRequest REQUEST = new DisbursementRequest("farmer-1", DisbursementMethod.CASH,
			new BigDecimal("10.00"), LocalDate.of(2026, 10, 24), DisbursementFrequency.MONTHLY);
	private static final String HASH = DisbursementFingerprint.of(REQUEST, REQUEST.amount());
	private static final DisbursementResponse CREATED = new DisbursementResponse("d-1", "farmer-1", "staff-1",
			DisbursementMethod.CASH, new BigDecimal("10.00"), LocalDate.of(2026, 10, 24),
			DisbursementFrequency.MONTHLY, DisbursementStatus.INITIATED);

	private DisbursementService service;
	private DisbursementIdempotencyRepository keys;
	private DisbursementCreation creation;

	@BeforeEach
	void setUp() {
		service = mock(DisbursementService.class);
		keys = mock(DisbursementIdempotencyRepository.class);
		creation = new DisbursementCreation(service, keys, TransactionOperations.withoutTransaction());
	}

	private static DisbursementView confirmedView() {
		return new DisbursementView("d-1", "farmer-1", "staff-1", DisbursementMethod.CASH, new BigDecimal("10.00"),
				LocalDate.of(2026, 10, 24), DisbursementFrequency.MONTHLY, DisbursementStatus.CONFIRMED, null, null,
				null, null);
	}

	// Given a new key
	// When creating
	// Then the key is claimed, the Disbursement created, the key attached, and the result is not a replay
	@Test
	void reqFuncDisb1_givenNewKey_whenCreating_thenClaimedCreatedAttached() {
		when(keys.claim(SCOPE, KEY, HASH)).thenReturn(true);
		when(service.createDisbursement(SCOPE, "staff-1", REQUEST)).thenReturn(CREATED);

		DisbursementCreation.Result result = creation.create(SCOPE, "staff-1", KEY, REQUEST);

		assertThat(result.replayed()).isFalse();
		assertThat(result.response()).isEqualTo(CREATED);
		verify(keys).attach(SCOPE, KEY, "d-1");
	}

	// Given a key already stored with the same hash
	// When creating
	// Then nothing is created and the record's current state is returned as a replay
	@Test
	void reqFuncDisb1_givenSameHash_whenCreating_thenReplayOfCurrentState() {
		when(keys.claim(SCOPE, KEY, HASH)).thenReturn(false);
		when(keys.find(SCOPE, KEY)).thenReturn(Optional.of(new StoredKey(HASH, "d-1")));
		when(service.get(SCOPE, "d-1")).thenReturn(confirmedView());

		DisbursementCreation.Result result = creation.create(SCOPE, "staff-1", KEY, REQUEST);

		assertThat(result.replayed()).isTrue();
		assertThat(result.response().status()).isEqualTo(DisbursementStatus.CONFIRMED);
		verify(service, never()).createDisbursement(any(), anyString(), any());
		verify(keys, never()).attach(any(), any(), anyString());
	}

	// Given a key stored with a different hash
	// When creating
	// Then it is a conflict
	@Test
	void reqFuncDisb1_givenDifferentHash_whenCreating_thenConflict() {
		when(keys.claim(SCOPE, KEY, HASH)).thenReturn(false);
		when(keys.find(SCOPE, KEY)).thenReturn(Optional.of(new StoredKey("other", "d-1")));

		assertThatThrownBy(() -> creation.create(SCOPE, "staff-1", KEY, REQUEST))
				.isInstanceOf(IdempotencyKeyConflictException.class);
	}

	// Given an invalid request shape
	// When creating
	// Then it is refused before any claim
	@Test
	void reqFuncDisb1_givenInvalidShape_whenCreating_thenNeverClaims() {
		DisbursementRequest invalid = new DisbursementRequest(null, DisbursementMethod.CASH, BigDecimal.ONE,
				LocalDate.of(2026, 10, 24), DisbursementFrequency.MONTHLY);

		assertThatThrownBy(() -> creation.create(SCOPE, "staff-1", KEY, invalid))
				.isInstanceOf(InvalidRequestException.class);
		verify(keys, never()).claim(any(), any(), anyString());
	}

	// Given the create fails after the claim
	// When creating
	// Then the failure propagates and the key is never attached
	@Test
	void reqFuncDisb1_givenCreateFails_whenCreating_thenPropagatesAndNeverAttaches() {
		when(keys.claim(SCOPE, KEY, HASH)).thenReturn(true);
		when(service.createDisbursement(SCOPE, "staff-1", REQUEST)).thenThrow(new IllegalArgumentException("boom"));

		assertThatThrownBy(() -> creation.create(SCOPE, "staff-1", KEY, REQUEST))
				.isInstanceOf(IllegalArgumentException.class);
		verify(keys, never()).attach(any(), any(), anyString());
	}

	// Given a key that is claimed by someone else but has no committed row
	// When creating
	// Then it is an IllegalStateException
	@Test
	void reqFuncDisb1_givenKeyWithoutRow_whenCreating_thenIllegalState() {
		when(keys.claim(SCOPE, KEY, HASH)).thenReturn(false);
		when(keys.find(SCOPE, KEY)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> creation.create(SCOPE, "staff-1", KEY, REQUEST))
				.isInstanceOf(IllegalStateException.class);
	}

	// Given one lock failure
	// When creating
	// Then the whole attempt runs once more and succeeds
	@Test
	void reqFuncDisb1_givenOneLockFailure_whenCreating_thenRetriedOnce() {
		when(keys.claim(SCOPE, KEY, HASH)).thenThrow(new CannotAcquireLockException("lock")).thenReturn(true);
		when(service.createDisbursement(SCOPE, "staff-1", REQUEST)).thenReturn(CREATED);

		DisbursementCreation.Result result = creation.create(SCOPE, "staff-1", KEY, REQUEST);

		assertThat(result.replayed()).isFalse();
		verify(keys, times(2)).claim(eq(SCOPE), eq(KEY), eq(HASH));
	}

	// Given two lock failures in a row
	// When creating
	// Then the second one propagates after exactly two attempts
	@Test
	void reqFuncDisb1_givenTwoLockFailures_whenCreating_thenSecondPropagates() {
		when(keys.claim(SCOPE, KEY, HASH)).thenThrow(new CannotAcquireLockException("lock"));

		assertThatThrownBy(() -> creation.create(SCOPE, "staff-1", KEY, REQUEST))
				.isInstanceOf(CannotAcquireLockException.class);
		verify(keys, times(2)).claim(eq(SCOPE), eq(KEY), eq(HASH));
	}
}
