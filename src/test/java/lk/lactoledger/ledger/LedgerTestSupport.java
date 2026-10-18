package lk.lactoledger.ledger;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.security.JwtAuthentication;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Test-only helpers for the Ledger integration tests: a staff security context (the service carries a role
 * annotation), Intake rows with a chosen payout, and cleanup, because these tests commit real transactions and the
 * shared container must stay empty for the schema tests. Fake values only.
 */
final class LedgerTestSupport {

	private final JdbcTemplate jdbc;
	private final List<String> centers = new ArrayList<>();
	private final List<String> farmers = new ArrayList<>();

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
		jdbc.update("INSERT INTO farmer (farmer_id, collection_center_id, mobile_number, phone_type, "
				+ "ledger_balance) VALUES (?, ?, ?, 'FEATURE_PHONE', ?)", id, centerId,
				"M" + id.substring(0, 12), new BigDecimal(balance));
		farmers.add(id);
		return id;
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

	BigDecimal balance(String farmerId) {
		return jdbc.queryForObject("SELECT ledger_balance FROM farmer WHERE farmer_id = ?", BigDecimal.class,
				farmerId);
	}

	int entryCount(String farmerId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entry WHERE farmer_id = ?", Integer.class, farmerId);
	}

	void cleanUp() {
		for (String farmer : farmers) {
			jdbc.update("DELETE FROM ledger_entry WHERE farmer_id = ?", farmer);
			jdbc.update("DELETE FROM milk_intake_record WHERE farmer_id = ?", farmer);
			jdbc.update("DELETE FROM farmer WHERE farmer_id = ?", farmer);
		}
		centers.forEach(c -> jdbc.update("DELETE FROM collection_center WHERE collection_center_id = ?", c));
		farmers.clear();
		centers.clear();
		clearSecurity();
	}
}
