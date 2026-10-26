package lk.lactoledger.db;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;

/** Test-scope helper that inserts valid parent/child rows with parameterized statements and random ids. */
public final class DbFixtures {

	private final JdbcTemplate jdbc;

	public DbFixtures(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public static String id() {
		return UUID.randomUUID().toString();
	}

	public static BigDecimal dec(String value) {
		return new BigDecimal(value);
	}

	public String center() {
		String id = id();
		jdbc.update("INSERT INTO collection_center (collection_center_id, name, region) VALUES (?, ?, ?)",
				id, "Test Center", "Test Region");
		return id;
	}

	public String farmer(String centerId) {
		return farmerWithMobile(centerId, "M" + id().substring(0, 12));
	}

	public String farmerWithMobile(String centerId, String mobile) {
		String id = id();
		jdbc.update("INSERT INTO farmer (farmer_id, collection_center_id, mobile_number, mobile_number_hash, "
				+ "phone_type) VALUES (?, ?, ?, ?, 'FEATURE_PHONE')", id, centerId, PiiFixtures.cipher(id, mobile),
				PiiFixtures.hash(mobile));
		return id;
	}

	public String farmerWithBalance(String centerId, String balance) {
		String id = id();
		String mobile = "M" + id.substring(0, 12);
		jdbc.update("INSERT INTO farmer (farmer_id, collection_center_id, mobile_number, mobile_number_hash, "
				+ "phone_type, ledger_balance) VALUES (?, ?, ?, ?, 'FEATURE_PHONE', ?)", id, centerId,
				PiiFixtures.cipher(id, mobile), PiiFixtures.hash(mobile), dec(balance));
		return id;
	}

	public String staff(String centerId) {
		return staffWithUsername(centerId, "staff-" + id().substring(0, 8));
	}

	public String staffWithUsername(String centerId, String username) {
		String id = id();
		jdbc.update("INSERT INTO collection_center_staff (staff_id, username, collection_center_id, role, "
				+ "credentials_hash) VALUES (?, ?, ?, 'ADMIN', 'test-hash')", id, username, centerId);
		return id;
	}

	public String aggregatorOfficial(String username) {
		String id = id();
		jdbc.update("INSERT INTO aggregator_management_official (official_id, username, credentials_hash) "
				+ "VALUES (?, ?, 'test-hash')", id, username);
		return id;
	}

	public String intake(String farmerId, String centerId) {
		return intake(farmerId, centerId, "10.00", "4.00");
	}

	public String intake(String farmerId, String centerId, String volume, String fat) {
		String id = id();
		jdbc.update("INSERT INTO milk_intake_record (intake_id, farmer_id, collection_center_id, volume_liters, "
				+ "lr_clr, fat_percent, snf_percent, nf_value, payout_amount, intake_timestamp) "
				+ "VALUES (?, ?, ?, ?, 28.00, ?, 8.00, 1.0000, 100.00, ?)",
				id, farmerId, centerId, dec(volume), dec(fat), LocalDateTime.now());
		return id;
	}

	public String disbursement(String farmerId, String staffId, String amount, String status) {
		return disbursement(farmerId, staffId, amount, status, "BANK", null);
	}

	public String disbursement(String farmerId, String staffId, String amount, String status, String method,
			String reversalOf) {
		String id = id();
		jdbc.update("INSERT INTO disbursement (disbursement_id, farmer_id, initiating_staff_id, method, amount, "
				+ "disbursement_date, frequency_context, status, reversal_of_disbursement_id) "
				+ "VALUES (?, ?, ?, ?, ?, CURRENT_DATE, 'WEEKLY', ?, ?)",
				id, farmerId, staffId, method, dec(amount), status, reversalOf);
		return id;
	}

	public String disbursementWithDefaultStatus(String farmerId, String staffId) {
		String id = id();
		jdbc.update("INSERT INTO disbursement (disbursement_id, farmer_id, initiating_staff_id, method, amount, "
				+ "disbursement_date, frequency_context) VALUES (?, ?, ?, 'CASH', 1.00, CURRENT_DATE, 'MONTHLY')",
				id, farmerId, staffId);
		return id;
	}

	public String ledgerForIntake(String farmerId, String intakeId, String resultingBalance) {
		return ledger(farmerId, "INTAKE_INCREASE", "10.00", resultingBalance, intakeId, null);
	}

	public String ledger(String farmerId, String eventType, String amount, String resultingBalance, String intakeId,
			String disbursementId) {
		String id = id();
		jdbc.update("INSERT INTO ledger_entry (ledger_entry_id, farmer_id, event_type, amount, source_intake_id, "
				+ "source_disbursement_id, resulting_balance, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
				id, farmerId, eventType, dec(amount), intakeId, disbursementId, dec(resultingBalance),
				LocalDateTime.now());
		return id;
	}

	public String smsReceipt(String intakeId) {
		String id = id();
		jdbc.update("INSERT INTO sms_receipt (sms_receipt_id, intake_id, farmer_mobile_number, volume_liters, "
				+ "lr_clr, fat_percent, snf_percent, accumulated_ledger_balance, delivery_timestamp) "
				+ "VALUES (?, ?, ?, 10.00, 28.00, 4.00, 8.00, 100.00, ?)",
				id, intakeId, PiiFixtures.receiptCipher(jdbc, intakeId, "0710000000"), LocalDateTime.now());
		return id;
	}

	/** Receipt with a chosen mobile number, delivery time and accumulated balance, so ordering and content are known. */
	public String smsReceiptAt(String intakeId, String mobile, LocalDateTime deliveredAt, String balance) {
		String id = id();
		jdbc.update("INSERT INTO sms_receipt (sms_receipt_id, intake_id, farmer_mobile_number, volume_liters, "
				+ "lr_clr, fat_percent, snf_percent, accumulated_ledger_balance, delivery_timestamp) "
				+ "VALUES (?, ?, ?, 10.00, 28.00, 4.00, 8.00, ?, ?)", id, intakeId,
				PiiFixtures.receiptCipher(jdbc, intakeId, mobile), dec(balance), deliveredAt);
		return id;
	}

	public String inquiry(String farmerId, String centerId) {
		String id = id();
		jdbc.update("INSERT INTO inquiry (inquiry_id, farmer_id, collection_center_id, inquiry_text, "
				+ "submission_timestamp, status) VALUES (?, ?, ?, 'Test inquiry', ?, 'OPEN')",
				id, farmerId, centerId, LocalDateTime.now());
		return id;
	}

	/** Staff row with a real (already encoded) credentials hash; role is the database value STAFF or ADMIN. */
	public String staffWithLogin(String centerId, String username, String role, String hash) {
		String id = id();
		jdbc.update("INSERT INTO collection_center_staff (staff_id, username, collection_center_id, role, "
				+ "credentials_hash) VALUES (?, ?, ?, ?, ?)", id, username, centerId, role, hash);
		return id;
	}

	public String aggregatorOfficialWithHash(String username, String hash) {
		String id = id();
		jdbc.update("INSERT INTO aggregator_management_official (official_id, username, credentials_hash) "
				+ "VALUES (?, ?, ?)", id, username, hash);
		return id;
	}

	/** Farmer with a phone type (FEATURE_PHONE or SMARTPHONE) and an optional portal hash (null for none). */
	public String farmerWithPortal(String centerId, String mobile, String phoneType, String portalHash) {
		String id = id();
		jdbc.update("INSERT INTO farmer (farmer_id, collection_center_id, mobile_number, mobile_number_hash, "
				+ "phone_type, portal_credentials_hash) VALUES (?, ?, ?, ?, ?, ?)", id, centerId,
				PiiFixtures.cipher(id, mobile), PiiFixtures.hash(mobile), phoneType, portalHash);
		return id;
	}

	/** Inquiry with a chosen submission time, so ordering is deterministic. */
	public String inquiryAt(String farmerId, String centerId, LocalDateTime submitted) {
		String id = id();
		jdbc.update("INSERT INTO inquiry (inquiry_id, farmer_id, collection_center_id, inquiry_text, "
				+ "submission_timestamp, status) VALUES (?, ?, ?, 'Private test inquiry text', ?, 'OPEN')",
				id, farmerId, centerId, submitted);
		return id;
	}
}
