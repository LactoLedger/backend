package lk.lactoledger.intake;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.security.JwtAuthentication;
import lk.lactoledger.db.PiiFixtures;
import lk.lactoledger.notification.SmsTestSupport;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Test-only helpers for the Intake integration tests: committed rows, a staff security context and cleanup, because
 * these tests commit real transactions and the shared container must stay empty for the schema tests. Fake values only.
 */
public final class IntakeTestSupport {

	private final JdbcTemplate jdbc;
	private final List<String> centers = new ArrayList<>();
	private final List<String> farmers = new ArrayList<>();
	private final ThreadPoolTaskExecutor notificationExecutor;

	public IntakeTestSupport(JdbcTemplate jdbc) {
		this(jdbc, null);
	}

	/** With the notification executor, cleanup first waits for pending SMS Receipt tasks. */
	public IntakeTestSupport(JdbcTemplate jdbc, ThreadPoolTaskExecutor notificationExecutor) {
		this.jdbc = jdbc;
		this.notificationExecutor = notificationExecutor;
	}

	static JwtAuthentication staffOf(String centerId) {
		return new JwtAuthentication(new AuthenticatedPrincipal("staff-" + UUID.randomUUID(),
				Role.COLLECTION_CENTER_STAFF, centerId, null));
	}

	static void actAsStaff(String centerId) {
		SecurityContextHolder.getContext().setAuthentication(staffOf(centerId));
	}

	static void clearSecurity() {
		SecurityContextHolder.clearContext();
	}

	public String center() {
		String id = UUID.randomUUID().toString();
		jdbc.update("INSERT INTO collection_center (collection_center_id, name, region) VALUES (?, 'Test', 'Test')",
				id);
		centers.add(id);
		return id;
	}

	/** A Farmer whose consent is captured (the gate passes). */
	public String registeredFarmer(String centerId, String balance) {
		return farmer(centerId, balance, true);
	}

	String farmerWithoutConsent(String centerId) {
		return farmer(centerId, "0.00", false);
	}

	private String farmer(String centerId, String balance, boolean consent) {
		String id = UUID.randomUUID().toString();
		String mobile = "M" + id.substring(0, 12);
		jdbc.update("INSERT INTO farmer (farmer_id, collection_center_id, mobile_number, mobile_number_hash, "
				+ "phone_type, consent_signature_captured, consent_timestamp, ledger_balance) "
				+ "VALUES (?, ?, ?, ?, 'FEATURE_PHONE', ?, ?, ?)", id, centerId, PiiFixtures.cipher(id, mobile),
				PiiFixtures.hash(mobile), consent, consent ? LocalDateTime.now() : null, new BigDecimal(balance));
		farmers.add(id);
		return id;
	}

	public String mobileOf(String farmerId) {
		return PiiFixtures.mobileOf(jdbc, farmerId);
	}

	BigDecimal balance(String farmerId) {
		return jdbc.queryForObject("SELECT ledger_balance FROM farmer WHERE farmer_id = ?", BigDecimal.class,
				farmerId);
	}

	int intakeCount(String farmerId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM milk_intake_record WHERE farmer_id = ?", Integer.class,
				farmerId);
	}

	int entryCount(String farmerId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entry WHERE farmer_id = ?", Integer.class, farmerId);
	}

	public void cleanUp() {
		if (notificationExecutor != null) {
			SmsTestSupport.awaitExecutorIdle(notificationExecutor);
		}
		for (String farmer : farmers) {
			jdbc.update("DELETE FROM ledger_entry WHERE farmer_id = ?", farmer);
			SmsTestSupport.deleteReceiptsOfFarmer(jdbc, farmer);
			jdbc.update("DELETE FROM inquiry WHERE farmer_id = ?", farmer);
			jdbc.update("DELETE FROM intake_idempotency_key WHERE collection_center_id IN (SELECT collection_center_id FROM farmer WHERE farmer_id = ?)", farmer);
			jdbc.update("DELETE FROM milk_intake_record WHERE farmer_id = ?", farmer);
			jdbc.update("DELETE FROM farmer WHERE farmer_id = ?", farmer);
		}
		centers.forEach(c -> {
			jdbc.update("DELETE FROM intake_idempotency_key WHERE collection_center_id = ?", c);
			jdbc.update("DELETE FROM collection_center WHERE collection_center_id = ?", c);
		});
		farmers.clear();
		centers.clear();
		clearSecurity();
	}
}
