package lk.lactoledger.notification;

import java.time.Duration;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.BooleanSupplier;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Test-only helpers shared by the tests that record Intakes: once the SMS listener is real, every Intake leaves an
 * sms_receipt row that blocks deleting the Intake, and an async insert can race the cleanup.
 */
public final class SmsTestSupport {

	private static final Duration TIMEOUT = Duration.ofSeconds(30);

	private SmsTestSupport() {
	}

	/** Waits (bounded) until the notification executor has finished every task it accepted. */
	public static void awaitExecutorIdle(ThreadPoolTaskExecutor executor) {
		ThreadPoolExecutor pool = executor.getThreadPoolExecutor();
		awaitTrue("notification executor to go idle",
				() -> pool.getQueue().isEmpty() && pool.getTaskCount() == pool.getCompletedTaskCount());
	}

	/** Deletes the SMS Receipts of a Farmer's Intakes, so the Intakes can be deleted. */
	public static void deleteReceiptsOfFarmer(JdbcTemplate jdbc, String farmerId) {
		jdbc.update("DELETE FROM sms_receipt WHERE intake_id IN (SELECT intake_id FROM milk_intake_record "
				+ "WHERE farmer_id = ?)", farmerId);
	}

	public static int receiptCount(JdbcTemplate jdbc, String farmerId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM sms_receipt WHERE intake_id IN (SELECT intake_id "
				+ "FROM milk_intake_record WHERE farmer_id = ?)", Integer.class, farmerId);
	}

	/** Waits (bounded) until the Farmer has exactly the expected number of receipts. */
	public static void awaitReceipts(JdbcTemplate jdbc, String farmerId, int expected) {
		awaitTrue(expected + " sms_receipt rows", () -> receiptCount(jdbc, farmerId) == expected);
	}

	public static void awaitTrue(String what, BooleanSupplier condition) {
		long deadline = System.nanoTime() + TIMEOUT.toNanos();
		while (!condition.getAsBoolean()) {
			if (System.nanoTime() > deadline) {
				throw new AssertionError("Timed out waiting for " + what);
			}
			Thread.onSpinWait();
			pause();
		}
	}

	private static void pause() {
		try {
			Thread.sleep(10);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new AssertionError("Interrupted", e);
		}
	}
}
