package lk.lactoledger.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.disbursement.DisbursementNotFlaggableException;
import lk.lactoledger.disbursement.DisbursementRepository;
import lk.lactoledger.disbursement.DisbursementService;
import lk.lactoledger.disbursement.DisbursementTestSupport;
import lk.lactoledger.disbursement.FlagRequest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Lock order of the Disbursement flag on a real MySQL 8.4 (ADR-0015 D28). Every other path locks the Farmer row first
 * (Intake, confirmation, Reversal, Disbursement creation, Data Subject request); the flag used to update the Disbursement
 * row first and then take a SHARED lock on the Farmer row through the UPDATE's join, the opposite order. Fixed: the flag
 * locks the Farmer row first. The test holds the Farmer row lock in one transaction and runs the real flag in another
 * thread, reading InnoDB's lock tables through a second (root) connection, which is why it sits in this package. Not
 * @Transactional; the test deletes what it created. Fake values only.
 * Traceability (SRS Appendix F): REQ-FUNC-DISB.6, REQ-NF-RELY-5.5, ADR-0015 D28.
 */
class FlagLockOrderIntegrationTest extends AbstractMySqlIntegrationTest {

	private static final int WAIT_SECONDS = 30;

	@Autowired
	private DisbursementService service;
	@Autowired
	private DisbursementRepository repository;
	@Autowired
	private PlatformTransactionManager transactionManager;

	private DisbursementTestSupport support;
	private String center;
	private String adminId;
	private String farmer;
	private String disbursement;

	@BeforeEach
	void setUp() {
		support = new DisbursementTestSupport(jdbcTemplate);
		center = support.center();
		adminId = support.admin(center, "test-hash");
		farmer = support.farmerBackedByLedger(center, "100.00", false);
		disbursement = new DbFixtures(jdbcTemplate).disbursement(farmer, adminId, "40.00", "CONFIRMED", "CASH", null);
	}

	@AfterEach
	void cleanUp() {
		support.cleanUp();
	}

	private Connection root() throws SQLException {
		return DriverManager.getConnection(MYSQL.getJdbcUrl(), "root", MYSQL.getPassword());
	}

	/** The transaction ids that currently wait for a lock. */
	private String waitingTransaction(Connection root) throws SQLException {
		try (Statement st = root.createStatement();
				ResultSet rs = st.executeQuery("SELECT trx_id FROM information_schema.innodb_trx WHERE trx_state = 'LOCK WAIT'")) {
			return rs.next() ? rs.getString(1) : null;
		}
	}

	private int recordLocksOnDisbursement(Connection root, String transactionId) throws SQLException {
		try (Statement st = root.createStatement();
				ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM performance_schema.data_locks WHERE "
						+ "ENGINE_TRANSACTION_ID = " + transactionId + " AND OBJECT_NAME = 'disbursement' "
						+ "AND LOCK_TYPE = 'RECORD'")) {
			rs.next();
			return rs.getInt(1);
		}
	}

	// Given one transaction that holds the Farmer row lock (as an Intake, a confirmation or a Reversal does first)
	// When an Admin flags a CONFIRMED Disbursement of that Farmer in another thread
	// Then the flag waits for the Farmer row WITHOUT holding any lock on the Disbursement row (Farmer first), and when the
	//      holder updates the same Disbursement row itself and commits, nothing deadlocks: the holder finishes, and the
	//      flag then finds the Disbursement already DISPUTED and answers "not flaggable"
	@Test
	void reqFuncDisb6_givenFarmerRowLockedElsewhere_whenFlagging_thenFarmerLockedBeforeDisbursementAndNoDeadlock()
			throws Exception {
		CountDownLatch holderHasFarmerLock = new CountDownLatch(1);
		CountDownLatch flagIsWaiting = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try (Connection root = root()) {
			Future<Integer> holder = pool.submit(() -> new TransactionTemplate(transactionManager).execute(status -> {
				jdbcTemplate.queryForObject("SELECT farmer_id FROM farmer WHERE farmer_id = ? FOR UPDATE", String.class,
						farmer);
				holderHasFarmerLock.countDown();
				await(flagIsWaiting);
				// The same Disbursement row the flag wants, updated while holding the Farmer lock (the confirmation and
				// the Reversal also update it under the Farmer lock).
				return repository.markDisputed(new CenterScope(center), disbursement, "holder");
			}));
			assertThat(holderHasFarmerLock.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue();
			Future<Throwable> flag = pool.submit(() -> {
				DisbursementTestSupport.actAsAdmin(adminId, center);
				try {
					service.flagDisbursement(new CenterScope(center), disbursement, new FlagRequest("flag"));
					return null;
				}
				catch (Throwable thrown) {
					return thrown;
				}
				finally {
					DisbursementTestSupport.clearSecurity();
				}
			});

			String waiting = null;
			for (int i = 0; i < WAIT_SECONDS * 10 && waiting == null; i++) {
				waiting = waitingTransaction(root);
				if (waiting == null) {
					Thread.sleep(100);
				}
			}
			assertThat(waiting).as("the flag must be waiting for the Farmer row").isNotNull();
			assertThat(recordLocksOnDisbursement(root, waiting))
					.as("a flag that waits for the Farmer row holds no Disbursement row lock yet").isZero();
			flagIsWaiting.countDown();

			assertThat(holder.get(WAIT_SECONDS, TimeUnit.SECONDS)).isEqualTo(1);
			Throwable outcome = flag.get(WAIT_SECONDS, TimeUnit.SECONDS);
			assertThat(outcome).isInstanceOf(DisbursementNotFlaggableException.class);
			assertThat(support.status(disbursement)).isEqualTo("DISPUTED");
		}
		catch (ExecutionException failure) {
			throw new AssertionError("a deadlock or lock failure means the lock order is wrong", failure);
		}
		finally {
			pool.shutdownNow();
		}
	}

	private static void await(CountDownLatch latch) {
		try {
			if (!latch.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
				throw new IllegalStateException("timed out");
			}
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
	}
}
