package lk.lactoledger.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.db.AbstractMySqlIntegrationTest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Lock-then-apply under concurrency (ADR-0007 L3, L4; ADR-0008 D1; REQ-FUNC-LEDGER.2 to .4, .7; REQ-NF-RELY). Many
 * Intakes and decreases for the SAME Farmer, each in its own transaction, in the order the callers use: lock first,
 * then the caller's own rows, then apply. Not @Transactional; the class deletes what it created. Thread counts are
 * PLACEHOLDERS (TBD-15) and timeouts are short, to stay fast and deterministic. Fake values only.
 * Traceability (SRS Appendix F): TC-BB-LEDGER-02, TC-BB-LEDGER-03, TC-BB-LEDGER-04, TC-BB-LEDGER-06,
 * TC-WB-LEDGER-02, TC-WB-LEDGER-03.
 */
class LedgerConcurrencyIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final int THREADS = 12;
	private static final int TIMEOUT_SECONDS = 60;
	/** PLACEHOLDERS (TBD-15: no morning-rush load target is defined); small on purpose, not a model of real load. */
	private static final int MIXED_EVENTS = 20;
	private static final int AUDIT_WRITERS = 6;
	private static final int AUDIT_WRITES_PER_THREAD = 4;
	/** A second Farmer's decrease must finish well inside this while the first Farmer is locked. */
	private static final int BLOCKED_AFTER_SECONDS = 10;

	@Autowired
	private LedgerService service;
	@Autowired
	private PlatformTransactionManager transactionManager;

	private LedgerTestSupport support;
	private TransactionTemplate tx;
	private String center;

	@BeforeEach
	void setUp() {
		support = new LedgerTestSupport(jdbcTemplate);
		tx = new TransactionTemplate(transactionManager);
		center = support.center();
	}

	@AfterEach
	void cleanUp() {
		support.cleanUp();
	}

	// Given one Farmer with balance 100.00 and 12 threads, each with its own transaction and a distinct payout
	// When all run lock -> insert Intake -> apply at the same moment
	// Then there is no deadlock or lock-wait error, the final balance is the initial balance plus every payout,
	//      there are exactly 12 entries, and the resulting balances form one unbroken chain from the initial balance
	@Test
	void reqFuncLedger2_givenManyParallelIntakesForOneFarmer_whenLockThenApply_thenNoDeadlockAndConsistentChain()
			throws Exception {
		String farmer = support.farmer(center, "100.00");
		CyclicBarrier start = new CyclicBarrier(THREADS);
		ExecutorService pool = Executors.newFixedThreadPool(THREADS);
		BigDecimal expected = new BigDecimal("100.00");
		try {
			List<Future<LedgerEntryResult>> futures = new ArrayList<>();
			for (int i = 1; i <= THREADS; i++) {
				String amount = i + ".25";
				expected = expected.add(new BigDecimal(amount));
				futures.add(pool.submit(() -> {
					LedgerTestSupport.actAsStaff(center);
					try {
						start.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
						return tx.execute(status -> {
							LockedLedger ledger = service.lockLedger(new CenterScope(center), farmer);
							String intake = support.intake(farmer, center, amount);
							return service.applyIntakeIncrease(ledger, intake, new BigDecimal(amount));
						});
					}
					finally {
						LedgerTestSupport.clearSecurity();
					}
				}));
			}
			for (Future<LedgerEntryResult> future : futures) {
				assertThat(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isNotNull();
			}
		}
		finally {
			pool.shutdownNow();
		}

		assertThat(support.balance(farmer)).isEqualByComparingTo(expected);
		assertThat(support.entryCount(farmer)).isEqualTo(THREADS);
		assertUnbrokenChain(farmer, new BigDecimal("100.00"), expected);
	}

	/** Each entry starts from a balance that is the initial one or another entry's result, and no start is used twice. */
	private void assertUnbrokenChain(String farmer, BigDecimal initial, BigDecimal finalBalance) {
		List<Map<String, Object>> entries = jdbcTemplate
				.queryForList("SELECT amount, resulting_balance FROM ledger_entry WHERE farmer_id = ?", farmer);
		Set<BigDecimal> results = new HashSet<>();
		Set<BigDecimal> starts = new HashSet<>();
		for (Map<String, Object> entry : entries) {
			BigDecimal result = (BigDecimal) entry.get("resulting_balance");
			assertThat(results.add(result)).as("distinct resulting balance").isTrue();
			assertThat(starts.add(result.subtract((BigDecimal) entry.get("amount")))).as("no forked chain").isTrue();
		}
		Set<BigDecimal> possibleStarts = new HashSet<>(results);
		possibleStarts.add(initial);
		assertThat(possibleStarts).containsAll(starts);
		assertThat(results).contains(finalBalance);
		assertThat(starts).contains(initial);
	}

	// Given a transaction that locked the Ledger first and is still open
	// When a second thread starts later and tries to lock the same Farmer
	// Then it blocks until the first commits, and then reads the balance the first one wrote
	@Test
	void reqFuncLedger2_givenFirstTransactionHoldsLock_whenSecondStartsLater_thenSecondWaitsForCommit()
			throws Exception {
		String farmer = support.farmer(center, "100.00");
		String intake = support.intake(farmer, center, "10.00");
		CountDownLatch firstHoldsLock = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<Long> first = pool.submit(() -> {
				LedgerTestSupport.actAsStaff(center);
				try {
					return tx.execute(status -> {
						LockedLedger ledger = service.lockLedger(new CenterScope(center), farmer);
						firstHoldsLock.countDown();
						sleep(700);
						service.applyIntakeIncrease(ledger, intake, new BigDecimal("10.00"));
						return System.nanoTime();
					});
				}
				finally {
					LedgerTestSupport.clearSecurity();
				}
			});
			assertThat(firstHoldsLock.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
			long secondStarted = System.nanoTime();
			Future<BigDecimal> second = pool.submit(() -> {
				LedgerTestSupport.actAsStaff(center);
				try {
					return tx.execute(status -> {
						// Both the wait and the balance seen prove the lock was held until the first committed.
						return service.lockLedger(new CenterScope(center), farmer).balance();
					});
				}
				finally {
					LedgerTestSupport.clearSecurity();
				}
			});

			BigDecimal seenBySecond = second.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
			long secondDone = System.nanoTime();
			long firstApplied = first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);

			assertThat(seenBySecond).isEqualByComparingTo("110.00");
			assertThat(secondDone).isGreaterThanOrEqualTo(firstApplied);
			assertThat(TimeUnit.NANOSECONDS.toMillis(secondDone - secondStarted)).isGreaterThanOrEqualTo(200);
		}
		finally {
			pool.shutdownNow();
		}
	}

	// ---- decrease path (REQ-FUNC-LEDGER.3, .4; INV-04, INV-05) -------------------------------------------

	/** The order a Disbursement confirmation will use: lock, set the row CONFIRMED, apply the decrease. */
	private LedgerEntryResult confirmAndDecrease(String farmer, String disbursement, String amount) {
		return tx.execute(status -> {
			LockedLedger ledger = service.lockLedger(new CenterScope(center), farmer);
			support.setStatus(disbursement, "CONFIRMED");
			return service.applyDisbursementDecrease(ledger, disbursement, new BigDecimal(amount));
		});
	}

	private LedgerEntryResult intakeInTx(String farmer, String amount) {
		return tx.execute(status -> {
			LockedLedger ledger = service.lockLedger(new CenterScope(center), farmer);
			String intake = support.intake(farmer, center, amount);
			return service.applyIntakeIncrease(ledger, intake, new BigDecimal(amount));
		});
	}

	/** Runs the work as Staff of the test center on a pool thread, once the barrier (if any) opens. */
	private <T> Future<T> submitAsStaff(ExecutorService pool, CyclicBarrier barrier, Callable<T> work) {
		return pool.submit(() -> {
			LedgerTestSupport.actAsStaff(center);
			try {
				if (barrier != null) {
					barrier.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
				}
				return work.call();
			}
			finally {
				LedgerTestSupport.clearSecurity();
			}
		});
	}

	private static Throwable failureOf(Future<?> future) throws InterruptedException {
		try {
			future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
			return null;
		}
		catch (ExecutionException failed) {
			return failed.getCause();
		}
		catch (java.util.concurrent.TimeoutException timeout) {
			throw new AssertionError("timed out: a deadlock or an unreleased lock", timeout);
		}
	}

	// Given a Farmer with balance 500 and two CONFIRMED-in-flight Disbursements of 400 each
	// When both are confirmed at the same moment (lock, mark CONFIRMED, apply the decrease)
	// Then exactly one succeeds and the other gets InsufficientLedgerBalanceException; the balance is 100 and never
	//      negative, and there is exactly one DISBURSEMENT_DECREASE entry
	@Test
	void reqFuncLedger4_givenTwoDecreasesOf400OnBalance500_whenRacing_thenExactlyOneSucceeds() throws Exception {
		String farmer = support.farmer(center, "500.00");
		String staff = support.staff(center);
		String first = support.disbursement(farmer, staff, "PROOF_UPLOADED", "400.00");
		String second = support.disbursement(farmer, staff, "PROOF_UPLOADED", "400.00");
		CyclicBarrier start = new CyclicBarrier(2);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<LedgerEntryResult> a = submitAsStaff(pool, start, () -> confirmAndDecrease(farmer, first, "400.00"));
			Future<LedgerEntryResult> b = submitAsStaff(pool, start, () -> confirmAndDecrease(farmer, second, "400.00"));
			List<Throwable> failures = new ArrayList<>();
			for (Future<LedgerEntryResult> future : List.of(a, b)) {
				Throwable failure = failureOf(future);
				if (failure != null) {
					failures.add(failure);
				}
			}
			assertThat(failures).hasSize(1);
			assertThat(failures.get(0)).isInstanceOf(InsufficientLedgerBalanceException.class);
		}
		finally {
			pool.shutdownNow();
		}

		assertThat(support.balance(farmer)).isEqualByComparingTo("100.00");
		assertThat(support.entryCount(farmer)).isEqualTo(1);
		Map<String, Object> survivor = jdbcTemplate.queryForMap(
				"SELECT event_type, amount, resulting_balance FROM ledger_entry WHERE farmer_id = ?", farmer);
		assertThat(survivor.get("event_type")).isEqualTo("DISBURSEMENT_DECREASE");
		assertThat((BigDecimal) survivor.get("amount")).isEqualByComparingTo("-400.00");
		assertThat((BigDecimal) survivor.get("resulting_balance")).isEqualByComparingTo("100.00");
		support.assertEntryShape(farmer);
	}

	// Given a Farmer with balance 100, an Intake of 50 and a Disbursement of 30
	// When they run at the same moment
	// Then both complete without deadlock, the balance is 100 + 50 - 30 = 120, and there are two entries
	@Test
	void reqFuncLedger3_givenIntakeAndDecreaseRacing_whenBothRun_thenBothCompleteWithExactBalance() throws Exception {
		String farmer = support.farmer(center, "100.00");
		String disbursement = support.disbursement(farmer, support.staff(center), "PROOF_UPLOADED", "30.00");
		CyclicBarrier start = new CyclicBarrier(2);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<LedgerEntryResult> intake = submitAsStaff(pool, start, () -> intakeInTx(farmer, "50.00"));
			Future<LedgerEntryResult> decrease = submitAsStaff(pool, start,
					() -> confirmAndDecrease(farmer, disbursement, "30.00"));
			assertThat(failureOf(intake)).isNull();
			assertThat(failureOf(decrease)).isNull();
		}
		finally {
			pool.shutdownNow();
		}

		assertThat(support.balance(farmer)).isEqualByComparingTo("120.00");
		assertThat(support.entryCount(farmer)).isEqualTo(2);
		support.assertEntryShape(farmer);
	}

	// Given one Farmer and a PLACEHOLDER number of mixed Intakes and decreases (TBD-15: no load target is defined)
	// When they all run in parallel and finish
	// Then every one succeeded, and the audit reports consistent: replayed sum equals the stored balance
	//      (REQ-FUNC-LEDGER.7)
	@Test
	void reqFuncLedger7_givenManyMixedEvents_whenAllFinish_thenAuditIsConsistent() throws Exception {
		// The opening 1000.00 is a real Intake, so the history replays from zero to the stored balance.
		String farmer = support.farmer(center, "0.00");
		LedgerTestSupport.actAsStaff(center);
		intakeInTx(farmer, "1000.00");
		String staff = support.staff(center);
		List<String> disbursements = new ArrayList<>();
		for (int i = 0; i < MIXED_EVENTS / 2; i++) {
			disbursements.add(support.disbursement(farmer, staff, "PROOF_UPLOADED", "5.00"));
		}
		CyclicBarrier start = new CyclicBarrier(MIXED_EVENTS);
		ExecutorService pool = Executors.newFixedThreadPool(MIXED_EVENTS);
		List<Future<LedgerEntryResult>> futures = new ArrayList<>();
		try {
			for (int i = 0; i < MIXED_EVENTS / 2; i++) {
				String payout = (10 + i) + ".50";
				String disbursement = disbursements.get(i);
				futures.add(submitAsStaff(pool, start, () -> intakeInTx(farmer, payout)));
				futures.add(submitAsStaff(pool, start, () -> confirmAndDecrease(farmer, disbursement, "5.00")));
			}
			for (Future<LedgerEntryResult> future : futures) {
				assertThat(failureOf(future)).isNull();
			}
		}
		finally {
			pool.shutdownNow();
		}

		BigDecimal expected = new BigDecimal("1000.00");
		for (int i = 0; i < MIXED_EVENTS / 2; i++) {
			expected = expected.add(new BigDecimal((10 + i) + ".50")).subtract(new BigDecimal("5.00"));
		}
		LedgerTestSupport.actAsStaff(center);
		LedgerAudit audit = service.replayBalance(new CenterScope(center), farmer);
		assertThat(audit.consistent()).isTrue();
		assertThat(audit.replayedBalance()).isEqualByComparingTo(audit.storedBalance()).isEqualByComparingTo(expected);
		assertThat(support.entryCount(farmer)).isEqualTo(MIXED_EVENTS + 1);
		support.assertEntryShape(farmer);
	}

	// Given Intakes committing concurrently for one Farmer
	// When the audit is called repeatedly while they run
	// Then it never reports consistent = false (the stored balance and the sum come from one snapshot), and at least
	//      one audit ran before the writers finished; polling stops when the writers are done
	@Test
	void reqFuncLedger7_givenIntakesCommitting_whenAuditPolling_thenNeverInconsistent() throws Exception {
		String farmer = support.farmer(center, "0.00");
		CyclicBarrier start = new CyclicBarrier(AUDIT_WRITERS);
		ExecutorService pool = Executors.newFixedThreadPool(AUDIT_WRITERS);
		int polls = 0;
		try {
			List<Future<LedgerEntryResult>> writers = new ArrayList<>();
			for (int i = 1; i <= AUDIT_WRITERS; i++) {
				String payout = i + ".25";
				writers.add(submitAsStaff(pool, start, () -> {
					LedgerEntryResult last = null;
					for (int n = 0; n < AUDIT_WRITES_PER_THREAD; n++) {
						last = intakeInTx(farmer, payout);
					}
					return last;
				}));
			}
			LedgerTestSupport.actAsStaff(center);
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
			while (!writers.stream().allMatch(Future::isDone) && System.nanoTime() < deadline) {
				assertThat(service.replayBalance(new CenterScope(center), farmer).consistent())
						.as("audit during concurrent commits").isTrue();
				polls++;
			}
			for (Future<LedgerEntryResult> writer : writers) {
				assertThat(failureOf(writer)).isNull();
			}
		}
		finally {
			pool.shutdownNow();
		}

		assertThat(polls).isPositive();
		assertThat(service.replayBalance(new CenterScope(center), farmer).consistent()).isTrue();
		assertThat(support.entryCount(farmer)).isEqualTo(AUDIT_WRITERS * AUDIT_WRITES_PER_THREAD);
	}

	// Given Farmer A's Ledger locked by an open transaction
	// When a decrease runs for Farmer B
	// Then it completes within a few seconds while A is still locked (no lock on a second Farmer's row)
	@Test
	void reqFuncLedger3_givenFarmerALocked_whenDecreasingFarmerB_thenNotBlocked() throws Exception {
		String farmerA = support.farmer(center, "100.00");
		String farmerB = support.farmer(center, "100.00");
		String disbursement = support.disbursement(farmerB, support.staff(center), "PROOF_UPLOADED", "40.00");
		CountDownLatch aLocked = new CountDownLatch(1);
		CountDownLatch releaseA = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<Boolean> holder = submitAsStaff(pool, null, () -> tx.execute(status -> {
				service.lockLedger(new CenterScope(center), farmerA);
				aLocked.countDown();
				try {
					return releaseA.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
				}
				catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
					return false;
				}
			}));
			assertThat(aLocked.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
			try {
				Future<LedgerEntryResult> b = submitAsStaff(pool, null,
						() -> confirmAndDecrease(farmerB, disbursement, "40.00"));
				assertThat(b.get(BLOCKED_AFTER_SECONDS, TimeUnit.SECONDS).resultingBalance())
						.isEqualByComparingTo("60.00");
			}
			finally {
				releaseA.countDown();
			}
			assertThat(holder.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
		}
		finally {
			releaseA.countDown();
			pool.shutdownNow();
		}

		assertThat(support.balance(farmerA)).isEqualByComparingTo("100.00");
		assertThat(support.balance(farmerB)).isEqualByComparingTo("60.00");
	}

	private static void sleep(long millis) {
		try {
			Thread.sleep(millis);
		}
		catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("interrupted");
		}
	}
}
