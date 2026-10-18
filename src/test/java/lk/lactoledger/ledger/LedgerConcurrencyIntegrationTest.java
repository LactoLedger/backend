package lk.lactoledger.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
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
 * Lock-then-apply under concurrency (ADR-0007 L3, L4; REQ-FUNC-LEDGER.2, .7; REQ-NF-RELY). Many Intakes for the SAME
 * Farmer, each in its own transaction, in the order Prompt 4 will use: lock, insert the Intake row, apply. Not
 * @Transactional; the class deletes what it created. Small thread counts and timeouts keep it fast. Fake values only.
 * Traceability (SRS Appendix F): TC-BB-LEDGER-02, TC-BB-LEDGER-06.
 */
class LedgerConcurrencyIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final int THREADS = 12;
	private static final int TIMEOUT_SECONDS = 60;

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
