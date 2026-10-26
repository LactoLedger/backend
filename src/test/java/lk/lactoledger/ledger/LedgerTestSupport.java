package lk.lactoledger.ledger;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.security.JwtAuthentication;
import lk.lactoledger.notification.SmsTestSupport;

import lk.lactoledger.db.PiiFixtures;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Test-only helpers for the Ledger integration tests: a staff security context (the service carries a role
 * annotation), Intake and Disbursement rows, and cleanup, because these tests commit real transactions and the
 * shared container must stay empty for the schema tests. Fake values only.
 */
final class LedgerTestSupport {

	private final JdbcTemplate jdbc;
	private final List<String> centers = new ArrayList<>();
	private final List<String> farmers = new ArrayList<>();
	private final List<String> staff = new ArrayList<>();

	LedgerTestSupport(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	static void actAs(Role role, String centerId, String farmerId) {
		AuthenticatedPrincipal principal = new AuthenticatedPrincipal("caller-" + UUID.randomUUID(), role, centerId,
				farmerId);
		SecurityContextHolder.getContext().setAuthentication(new JwtAuthentication(principal));
	}

	static void actAsStaff(String centerId) {
		actAs(Role.COLLECTION_CENTER_STAFF, centerId, null);
	}

	static void clearSecurity() {
		SecurityContextHolder.clearContext();
	}

	String center() {
		String id = UUID.randomUUID().toString();
		jdbc.update("INSERT INTO collection_center (collection_center_id, name, region) VALUES (?, 'Test', 'Test')",
				id);
		centers.add(id);
		return id;
	}

	String farmer(String centerId, String balance) {
		String id = UUID.randomUUID().toString();
		String mobile = "M" + id.substring(0, 12);
		jdbc.update("INSERT INTO farmer (farmer_id, collection_center_id, mobile_number, mobile_number_hash, "
				+ "phone_type, ledger_balance) VALUES (?, ?, ?, ?, 'FEATURE_PHONE', ?)", id, centerId,
				PiiFixtures.cipher(id, mobile), PiiFixtures.hash(mobile), new BigDecimal(balance));
		farmers.add(id);
		return id;
	}

	/** Registers a Farmer created elsewhere (for example by the registration service) for cleanup. */
	void track(String farmerId) {
		farmers.add(farmerId);
	}

	/** Inserts through the caller's JdbcTemplate, so it joins an open transaction on the same DataSource. */
	String intake(String farmerId, String centerId, String payout) {
		String id = UUID.randomUUID().toString();
		jdbc.update("INSERT INTO milk_intake_record (intake_id, farmer_id, collection_center_id, volume_liters, "
				+ "lr_clr, fat_percent, snf_percent, nf_value, payout_amount, intake_timestamp) "
				+ "VALUES (?, ?, ?, 10.00, 28.00, 4.00, 8.00, 1.0000, ?, ?)", id, farmerId, centerId,
				new BigDecimal(payout), LocalDateTime.now());
		return id;
	}

	String staff(String centerId) {
		String id = UUID.randomUUID().toString();
		jdbc.update("INSERT INTO collection_center_staff (staff_id, username, collection_center_id, role, "
				+ "credentials_hash) VALUES (?, ?, ?, 'STAFF', 'fake-hash')", id, "u" + id.substring(0, 12),
				centerId);
		staff.add(id);
		return id;
	}

	/** Inserts a Disbursement in the given status (not a Reversal); joins an open transaction like intake(). */
	String disbursement(String farmerId, String staffId, String status, String amount) {
		return disbursement(farmerId, staffId, status, amount, null);
	}

	/** As above; a non-null reversalOf makes it a Reversal Disbursement of that one. */
	String disbursement(String farmerId, String staffId, String status, String amount, String reversalOf) {
		String id = UUID.randomUUID().toString();
		jdbc.update("INSERT INTO disbursement (disbursement_id, farmer_id, initiating_staff_id, method, amount, "
				+ "disbursement_date, frequency_context, status, reversal_of_disbursement_id) "
				+ "VALUES (?, ?, ?, 'CASH', ?, '2026-10-18', 'WEEKLY', ?, ?)", id, farmerId, staffId,
				new BigDecimal(amount), status, reversalOf);
		return id;
	}

	void setStatus(String disbursementId, String status) {
		jdbc.update("UPDATE disbursement SET status = ? WHERE disbursement_id = ?", status, disbursementId);
	}

	BigDecimal balance(String farmerId) {
		return jdbc.queryForObject("SELECT ledger_balance FROM farmer WHERE farmer_id = ?", BigDecimal.class,
				farmerId);
	}

	/**
	 * Rows that break the SRS B.5 application-layer shape rules: an INTAKE_INCREASE needs a source intake, no source
	 * disbursement and a non-negative amount; a DISBURSEMENT_DECREASE needs a source disbursement, no source intake and a
	 * negative amount; a REVERSAL_INCREASE needs a source disbursement (the Reversal), no source intake and a positive
	 * amount; no resulting balance is negative. The schema allows such rows, which is why the module must not.
	 */
	int entryShapeViolations(String farmerId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entry WHERE farmer_id = ? AND ("
				+ "(event_type = 'INTAKE_INCREASE' AND (source_intake_id IS NULL OR source_disbursement_id IS NOT NULL "
				+ "OR amount < 0)) OR (event_type = 'DISBURSEMENT_DECREASE' AND (source_disbursement_id IS NULL "
				+ "OR source_intake_id IS NOT NULL OR amount >= 0)) OR (event_type = 'REVERSAL_INCREASE' AND "
				+ "(source_disbursement_id IS NULL OR source_intake_id IS NOT NULL OR amount <= 0)) "
				+ "OR resulting_balance < 0)", Integer.class,
				farmerId);
	}

	void assertEntryShape(String farmerId) {
		org.assertj.core.api.Assertions.assertThat(entryShapeViolations(farmerId))
				.as("ledger_entry rows with a wrong shape").isZero();
	}

	int entryCount(String farmerId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entry WHERE farmer_id = ?", Integer.class, farmerId);
	}

	void cleanUp() {
		for (String farmer : farmers) {
			jdbc.update("DELETE FROM ledger_entry WHERE farmer_id = ?", farmer);
			jdbc.update("DELETE FROM disbursement WHERE farmer_id = ? AND reversal_of_disbursement_id IS NOT NULL",
					farmer);
			jdbc.update("DELETE FROM disbursement WHERE farmer_id = ?", farmer);
			SmsTestSupport.deleteReceiptsOfFarmer(jdbc, farmer);
			jdbc.update("DELETE FROM milk_intake_record WHERE farmer_id = ?", farmer);
			jdbc.update("DELETE FROM farmer WHERE farmer_id = ?", farmer);
		}
		staff.forEach(st -> jdbc.update("DELETE FROM collection_center_staff WHERE staff_id = ?", st));
		centers.forEach(c -> jdbc.update("DELETE FROM collection_center WHERE collection_center_id = ?", c));
		farmers.clear();
		staff.clear();
		centers.clear();
		clearSecurity();
	}
}
