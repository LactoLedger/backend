package lk.lactoledger.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.common.ResourceNotFoundException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.access.AccessDeniedException;

/**
 * LedgerService with a mocked repository: no database, no Spring (REQ-FUNC-LEDGER.2, .5; ADR-0007 L2 to L5).
 * Fake ids and amounts only.
 * Traceability (SRS Appendix F): TC-BB-LEDGER-02, TC-WB-LEDGER-01.
 */
class LedgerServiceTest {

	private static final Instant NOW = Instant.parse("2026-10-18T04:30:15.987Z");
	private static final LocalDateTime NOW_TRUNCATED = LocalDateTime.of(2026, 10, 18, 4, 30, 15);
	private static final CenterScope SCOPE = new CenterScope("center-1");
	private static final String FARMER = "farmer-1";
	private static final String INTAKE = "intake-1";

	private LedgerRepository repository;
	private LedgerService service;

	@BeforeEach
	void setUp() {
		repository = mock(LedgerRepository.class);
		service = new LedgerService(repository, Clock.fixed(NOW, ZoneOffset.UTC));
	}

	private LockedLedger locked(String balance) {
		when(repository.lockBalance(SCOPE, FARMER)).thenReturn(Optional.of(new BigDecimal(balance)));
		return service.lockLedger(SCOPE, FARMER);
	}

	private void whenWritesSucceed() {
		when(repository.updateBalance(any(), any(), any())).thenReturn(1);
		when(repository.insertIntakeIncrease(any(), any(), any(), any(), any(), any(), any())).thenReturn(1);
	}

	private void verifyNoWrites() {
		verify(repository, org.mockito.Mockito.never()).updateBalance(any(), any(), any());
		verify(repository, org.mockito.Mockito.never()).insertIntakeIncrease(any(), any(), any(), any(), any(),
				any(), any());
	}

	// Given a Farmer in the caller's center
	// When the Ledger is locked
	// Then a LockedLedger is returned that holds the balance read under the lock, and prints nothing sensitive
	@Test
	void reqFuncLedger5_givenFarmerInScope_whenLocking_thenLockedLedgerWithBalance() {
		LockedLedger ledger = locked("500.00");

		assertThat(ledger.balance()).isEqualTo(new BigDecimal("500.00"));
		assertThat(ledger.farmerId()).isEqualTo(FARMER);
		assertThat(ledger.scope()).isSameAs(SCOPE);
		assertThat(ledger.toString()).isEqualTo("LockedLedger");
	}

	// Given a Farmer that is missing or outside the caller's center (the repository finds nothing)
	// When the Ledger is locked
	// Then ResourceNotFoundException, the same for both (ADR-0005 G5)
	@Test
	void reqFuncLedger5_givenNoSuchFarmerInScope_whenLocking_thenResourceNotFound() {
		when(repository.lockBalance(SCOPE, FARMER)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.lockLedger(SCOPE, FARMER)).isInstanceOf(ResourceNotFoundException.class);
	}

	// Given a Farmer scope or an Aggregate scope
	// When the Ledger is locked or applied
	// Then the repository's refusal is passed on and nothing is written
	@Test
	void reqFuncLedger5_givenNonCenterScope_whenUsingLedger_thenAccessDeniedAndNoWrite() {
		CallerScope[] refused = { new FarmerScope(FARMER), new AggregateScope() };
		for (CallerScope scope : refused) {
			when(repository.lockBalance(scope, FARMER)).thenThrow(new AccessDeniedException("no"));
			assertThatThrownBy(() -> service.lockLedger(scope, FARMER)).isInstanceOf(AccessDeniedException.class);

			LockedLedger forged = new LockedLedger(scope, FARMER, new BigDecimal("1.00"));
			when(repository.existsEntryForIntake(scope, FARMER, INTAKE)).thenThrow(new AccessDeniedException("no"));
			assertThatThrownBy(() -> service.applyIntakeIncrease(forged, INTAKE, new BigDecimal("1.00")))
					.isInstanceOf(AccessDeniedException.class);
		}
		verifyNoWrites();
	}

	// Given a locked Ledger with balance 500.00
	// When an increase of 125.50 is applied for an Intake
	// Then the balance 625.50 is written once, one INTAKE_INCREASE entry is appended with the exact arguments, and
	//      the result holds that entry id and balance
	@Test
	void reqFuncLedger2_givenLockedLedger_whenApplyingIncrease_thenBalanceAndEntryWrittenExactly() {
		whenWritesSucceed();
		LockedLedger ledger = locked("500.00");

		LedgerEntryResult result = service.applyIntakeIncrease(ledger, INTAKE, new BigDecimal("125.5"));

		BigDecimal expected = new BigDecimal("625.50");
		assertThat(result.resultingBalance()).isEqualTo(expected);
		ArgumentCaptor<String> entryId = ArgumentCaptor.forClass(String.class);
		verify(repository).lockBalance(SCOPE, FARMER);
		verify(repository).existsEntryForIntake(SCOPE, FARMER, INTAKE);
		verify(repository).updateBalance(SCOPE, FARMER, expected);
		verify(repository).insertIntakeIncrease(org.mockito.ArgumentMatchers.eq(SCOPE), entryId.capture(),
				org.mockito.ArgumentMatchers.eq(FARMER), org.mockito.ArgumentMatchers.eq(INTAKE),
				org.mockito.ArgumentMatchers.eq(new BigDecimal("125.50")),
				org.mockito.ArgumentMatchers.eq(expected), org.mockito.ArgumentMatchers.eq(NOW_TRUNCATED));
		assertThat(result.ledgerEntryId()).isEqualTo(entryId.getValue());
		assertThat(java.util.UUID.fromString(entryId.getValue())).isNotNull();
		assertThat(result.toString()).isEqualTo("LedgerEntryResult");
		verifyNoMoreInteractions(repository);
	}

	// Given a locked Ledger and a zero payout
	// When the increase is applied
	// Then the balance is unchanged but the entry is still appended
	@Test
	void reqFuncLedger2_givenZeroAmount_whenApplying_thenEntryAppendedWithSameBalance() {
		whenWritesSucceed();
		LockedLedger ledger = locked("10.00");

		LedgerEntryResult result = service.applyIntakeIncrease(ledger, INTAKE, BigDecimal.ZERO);

		assertThat(result.resultingBalance()).isEqualTo(new BigDecimal("10.00"));
		verify(repository).insertIntakeIncrease(org.mockito.ArgumentMatchers.eq(SCOPE), any(),
				org.mockito.ArgumentMatchers.eq(FARMER), org.mockito.ArgumentMatchers.eq(INTAKE),
				org.mockito.ArgumentMatchers.eq(new BigDecimal("0.00")),
				org.mockito.ArgumentMatchers.eq(new BigDecimal("10.00")), any());
	}

	// Given a locked Ledger
	// When the amount is null, negative, over-scale or too large, or the intake id is missing
	// Then it is rejected and no write is made (REQ-FUNC-LEDGER.2)
	@Test
	void reqFuncLedger2_givenInvalidInput_whenApplying_thenRejectedBeforeAnyWrite() {
		LockedLedger ledger = locked("10.00");
		BigDecimal[] amounts = { null, new BigDecimal("-0.01"), new BigDecimal("1.001"),
				new BigDecimal("10000000000000.00") };
		for (BigDecimal amount : amounts) {
			assertThatThrownBy(() -> service.applyIntakeIncrease(ledger, INTAKE, amount))
					.isInstanceOf(IllegalArgumentException.class).hasMessage(LedgerArithmetic.INVALID_AMOUNT);
		}
		for (String intake : new String[] { null, "", "  " }) {
			assertThatThrownBy(() -> service.applyIntakeIncrease(ledger, intake, BigDecimal.ONE))
					.isInstanceOf(IllegalArgumentException.class).hasMessage(LedgerService.INTAKE_ID_REQUIRED);
		}
		verifyNoWrites();
		verify(repository, org.mockito.Mockito.never()).existsEntryForIntake(any(), any(), any());
	}

	// Given a locked Ledger at the column maximum
	// When any positive amount is applied
	// Then it fails as an illegal state and nothing is written
	@Test
	void reqFuncLedger2_givenResultThatDoesNotFit_whenApplying_thenIllegalStateAndNoWrite() {
		LockedLedger ledger = locked("9999999999999.99");

		assertThatThrownBy(() -> service.applyIntakeIncrease(ledger, INTAKE, new BigDecimal("0.01")))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerArithmetic.BALANCE_OVERFLOW);
		verifyNoWrites();
	}

	// Given an Intake that already has an INTAKE_INCREASE entry
	// When a second increase is applied for it
	// Then it fails with the fixed message and nothing is written; the ledger can still be used
	@Test
	void reqFuncLedger2_givenIntakeAlreadyApplied_whenApplyingAgain_thenRejectedAndNothingWritten() {
		when(repository.existsEntryForIntake(SCOPE, FARMER, INTAKE)).thenReturn(true);
		LockedLedger ledger = locked("10.00");

		assertThatThrownBy(() -> service.applyIntakeIncrease(ledger, INTAKE, BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerService.DUPLICATE_INTAKE);
		verifyNoWrites();

		when(repository.existsEntryForIntake(SCOPE, FARMER, "intake-2")).thenReturn(false);
		whenWritesSucceed();
		assertThat(service.applyIntakeIncrease(ledger, "intake-2", BigDecimal.ONE).resultingBalance())
				.isEqualTo(new BigDecimal("11.00"));
	}

	// Given a LockedLedger that was already applied
	// When it is applied again for another intake
	// Then it is refused (its balance is stale), with no second write
	@Test
	void reqFuncLedger2_givenLedgerAlreadyApplied_whenApplyingAgain_thenRefusedAsStale() {
		whenWritesSucceed();
		LockedLedger ledger = locked("10.00");
		service.applyIntakeIncrease(ledger, INTAKE, BigDecimal.ONE);

		assertThatThrownBy(() -> service.applyIntakeIncrease(ledger, "intake-2", BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class);
		verify(repository).updateBalance(any(), any(), any());
		verify(repository).insertIntakeIncrease(any(), any(), any(), any(), any(), any(), any());
	}

	// Given the repository matches no Farmer row on update, or no Intake of that Farmer on insert
	// When the increase is applied
	// Then it fails as an illegal state (the caller's transaction rolls back)
	@Test
	void reqFuncLedger2_givenWriteMatchesNothing_whenApplying_thenIllegalState() {
		when(repository.updateBalance(any(), any(), any())).thenReturn(0);
		assertThatThrownBy(() -> service.applyIntakeIncrease(locked("10.00"), INTAKE, BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerService.WRITE_FAILED);
		verify(repository, org.mockito.Mockito.never()).insertIntakeIncrease(any(), any(), any(), any(), any(),
				any(), any());

		when(repository.updateBalance(any(), any(), any())).thenReturn(1);
		when(repository.insertIntakeIncrease(any(), any(), any(), any(), any(), any(), any())).thenReturn(0);
		assertThatThrownBy(() -> service.applyIntakeIncrease(locked("10.00"), INTAKE, BigDecimal.ONE))
				.isInstanceOf(IllegalStateException.class).hasMessage(LedgerService.INTAKE_NOT_FOR_FARMER);
	}

	// Given a Farmer in scope
	// When only the lock step runs
	// Then the repository is asked exactly once, to lock, and nothing is written
	@Test
	void reqFuncLedger5_givenOnlyLock_whenLocking_thenOnlyOneRepositoryCall() {
		locked("1.00");

		verify(repository).lockBalance(SCOPE, FARMER);
		verifyNoMoreInteractions(repository);
	}
}
