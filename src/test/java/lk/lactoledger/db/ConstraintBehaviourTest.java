package lk.lactoledger.db;

import static lk.lactoledger.db.DbFixtures.dec;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

/**
 * Proves, on a real MySQL 8.4 container, that the migrated schema rejects what SRS Appendix B says it must reject
 * and accepts the boundary values it must accept. Every negative case has a positive control so it can only fail
 * because of the constraint under test. The class is @Transactional: each test rolls back and leaves the shared
 * container clean (a failed statement does not abort a MySQL transaction).
 *
 * MySQL vendor error codes (observed against MySQL 8.4 by running these tests):
 * 1062 duplicate entry, 1451 cannot delete/update a parent row (FK), 1452 cannot add/update a child row (FK),
 * 1265 data truncated (invalid ENUM value, strict mode), 3819 CHECK constraint violated.
 */
@Transactional
class ConstraintBehaviourTest extends AbstractMySqlIntegrationTest {

	private static final int DUPLICATE_ENTRY = 1062;
	private static final int FK_PARENT_ROW_EXISTS = 1451;
	private static final int FK_PARENT_ROW_MISSING = 1452;
	private static final int ENUM_DATA_TRUNCATED = 1265;
	private static final int CHECK_VIOLATED = 3819;
	private static final int COLUMN_CANNOT_BE_NULL = 1048;
	private static final int NO_DEFAULT_FOR_COLUMN = 1364;

	private DbFixtures db;
	private String center;
	private String farmer;

	@BeforeEach
	void createParents() {
		assertAllTablesEmpty();
		db = new DbFixtures(jdbcTemplate);
		center = db.center();
		farmer = db.farmer(center);
	}

	// ---- helpers ------------------------------------------------------------------------------------------

	static int sqlErrorCode(Throwable thrown) {
		for (Throwable t = thrown; t != null; t = t.getCause()) {
			if (t instanceof SQLException sql) {
				return sql.getErrorCode();
			}
		}
		return -1;
	}

	static void assertRejected(Runnable statement, int mysqlErrorCode) {
		Throwable thrown = catchThrowable(statement::run);
		assertThat(thrown).as("statement should have been rejected").isNotNull();
		assertThat(sqlErrorCode(thrown)).as("MySQL vendor error code").isEqualTo(mysqlErrorCode);
	}

	/** Residue guard: earlier tests (rolled back) must have left every Appendix B table empty. Table names are constants. */
	private void assertAllTablesEmpty() {
		for (String table : SchemaMatchesAppendixBTest.TABLES) {
			assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class))
					.as("residual rows in %s", table).isZero();
		}
	}

	private String intakeOfFarmer() {
		return db.intake(farmer, center);
	}

	private String staff() {
		return db.staff(center);
	}

	// ---- B.3 / B.10 login identifiers (REQ-FUNC-AUTH.1, REQ-FUNC-AUTH.4) ------------------------------------

	// Given a Collection Center Staff/Admin account with a username
	// When a second account is inserted with the same username (even at another Collection Center)
	// Then it is rejected as a duplicate (idx_staff_username), while a different username is accepted
	@Test
	void reqFuncAuth1_givenStaffUsername_whenSameUsernameInserted_thenRejectedAsDuplicate() {
		db.staffWithUsername(center, "dup-user");
		assertRejected(() -> db.staffWithUsername(db.center(), "dup-user"), DUPLICATE_ENTRY);
		assertThat(db.staffWithUsername(center, "other-user")).isNotNull();
	}

	// Given an Aggregator Management identity with a username
	// When a second identity is inserted with the same username
	// Then it is rejected as a duplicate (idx_aggregator_official_username), while a different username is accepted
	@Test
	void reqFuncAuth4_givenAggregatorUsername_whenSameUsernameInserted_thenRejectedAsDuplicate() {
		db.aggregatorOfficial("dup-official");
		assertRejected(() -> db.aggregatorOfficial("dup-official"), DUPLICATE_ENTRY);
		assertThat(db.aggregatorOfficial("other-official")).isNotNull();
	}

	// Given the staff and aggregator identity tables
	// When username is NULL or omitted
	// Then both are rejected (NOT NULL without default, strict mode)
	@Test
	void reqFuncAuth1_givenIdentityTables_whenUsernameNullOrOmitted_thenRejected() {
		assertRejected(() -> jdbcTemplate.update("INSERT INTO collection_center_staff (staff_id, username, "
				+ "collection_center_id, role, credentials_hash) VALUES (?, NULL, ?, 'STAFF', 'h')",
				DbFixtures.id(), center), COLUMN_CANNOT_BE_NULL);
		assertRejected(() -> jdbcTemplate.update("INSERT INTO collection_center_staff (staff_id, "
				+ "collection_center_id, role, credentials_hash) VALUES (?, ?, 'STAFF', 'h')",
				DbFixtures.id(), center), NO_DEFAULT_FOR_COLUMN);
		assertRejected(() -> jdbcTemplate.update("INSERT INTO aggregator_management_official (official_id, "
				+ "username, credentials_hash) VALUES (?, NULL, 'h')", DbFixtures.id()), COLUMN_CANNOT_BE_NULL);
		assertRejected(() -> jdbcTemplate.update("INSERT INTO aggregator_management_official (official_id, "
				+ "credentials_hash) VALUES (?, 'h')", DbFixtures.id()), NO_DEFAULT_FOR_COLUMN);
	}

	// ---- B.7 / SRS Invariant 3 ----------------------------------------------------------------------------

	// Given a Milk Intake Record with one SMS Receipt
	// When a second SMS Receipt is inserted for the same intake_id
	// Then it is rejected with a duplicate-entry error (SRS Invariant 3, B.7), while the first was accepted
	@Test
	void reqNfScal62_givenSmsReceiptForIntake_whenSecondReceiptInserted_thenRejectedAsDuplicate() {
		String intake = intakeOfFarmer();
		db.smsReceipt(intake);
		assertRejected(() -> db.smsReceipt(intake), DUPLICATE_ENTRY);
		assertThat(db.smsReceipt(intakeOfFarmer())).isNotNull();
	}

	// ---- B.5 / SRS Invariant 4 ----------------------------------------------------------------------------

	// Given a Ledger_Entry for an intake
	// When resulting_balance is 0.00 versus -0.01
	// Then 0.00 is accepted and -0.01 is rejected by the CHECK (SRS Invariant 4, B.5)
	@Test
	void reqNfScal62_givenLedgerEntry_whenResultingBalanceBoundary_thenZeroAcceptedNegativeRejected() {
		String intake = intakeOfFarmer();
		assertThat(db.ledgerForIntake(farmer, intake, "0.00")).isNotNull();
		assertRejected(() -> db.ledgerForIntake(farmer, intake, "-0.01"), CHECK_VIOLATED);
	}

	// ---- B.1 ----------------------------------------------------------------------------------------------

	// Given a Farmer inserted without optional columns
	// When reading its defaults
	// Then ledger_balance is 0.00 and consent_signature_captured is false (B.1)
	@Test
	void reqNfScal62_givenFarmerWithoutOptionalColumns_whenReadingDefaults_thenBalanceZeroConsentFalse() {
		Map<String, Object> row = jdbcTemplate.queryForMap(
				"SELECT ledger_balance, consent_signature_captured FROM farmer WHERE farmer_id = ?", farmer);
		assertThat(row.get("ledger_balance")).isEqualTo(dec("0.00"));
		assertThat(row.get("consent_signature_captured")).isIn(false, 0);
	}

	// Given a Farmer
	// When ledger_balance is 0.00 versus -0.01
	// Then 0.00 is accepted and -0.01 is rejected by the CHECK (B.1)
	@Test
	void reqNfScal62_givenFarmer_whenLedgerBalanceBoundary_thenZeroAcceptedNegativeRejected() {
		assertThat(db.farmerWithBalance(center, "0.00")).isNotNull();
		assertRejected(() -> db.farmerWithBalance(center, "-0.01"), CHECK_VIOLATED);
	}

	// Given a Farmer with a mobile_number
	// When another Farmer is inserted with the same mobile_number
	// Then it is rejected as a duplicate (B.1), while a different number is accepted
	@Test
	void reqNfScal62_givenFarmerMobileNumber_whenDuplicateInserted_thenRejected() {
		db.farmerWithMobile(center, "0771111111");
		assertRejected(() -> db.farmerWithMobile(center, "0771111111"), DUPLICATE_ENTRY);
		assertThat(db.farmerWithMobile(center, "0772222222")).isNotNull();
	}

	// Given the consent rule of B.1 (REQ-FUNC-FARMCC.2): the flag is TRUE exactly when the timestamp exists
	// When a Farmer is inserted with flag TRUE and no timestamp, and with flag FALSE and a timestamp
	// Then both are rejected by chk_farmer_consent_consistency, while flag FALSE without and flag TRUE with a
	//      timestamp are accepted
	@Test
	void reqFuncFarmcc2_givenConsentFlagAndTimestamp_whenInconsistent_thenRejectedByCheck() {
		String insert = "INSERT INTO farmer (farmer_id, collection_center_id, mobile_number, mobile_number_hash, "
				+ "phone_type, consent_signature_captured, consent_timestamp) "
				+ "VALUES (?, ?, ?, ?, 'FEATURE_PHONE', ?, ?)";
		java.time.LocalDateTime at = java.time.LocalDateTime.of(2026, 10, 7, 4, 30, 15);
		assertRejected(() -> insertConsent(insert, "M-flag-only", true, null), CHECK_VIOLATED);
		assertRejected(() -> insertConsent(insert, "M-time-only", false, at), CHECK_VIOLATED);
		assertThat(insertConsent(insert, "M-neither", false, null)).isEqualTo(1);
		assertThat(insertConsent(insert, "M-both", true, at)).isEqualTo(1);
		assertRejected(() -> jdbcTemplate.update("UPDATE farmer SET consent_signature_captured = TRUE WHERE "
				+ "farmer_id = ?", farmer), CHECK_VIOLATED);
	}

	private int insertConsent(String insert, String mobile, boolean flag, java.time.LocalDateTime at) {
		String id = DbFixtures.id();
		return jdbcTemplate.update(insert, id, center, PiiFixtures.cipher(id, mobile), PiiFixtures.hash(mobile), flag,
				at);
	}

	// Given a Farmer registered at a Collection Center (B.1, ADR-0006 D1)
	// When a Farmer is inserted with an unknown or missing collection_center_id
	// Then the unknown id is rejected by the FK and the missing id by NOT NULL, and the owning center cannot be deleted
	@Test
	void reqFuncFarmcc1_givenFarmerCenterLink_whenUnknownOrMissingCenter_thenRejected() {
		assertRejected(() -> db.farmer(DbFixtures.id()), FK_PARENT_ROW_MISSING);
		assertRejected(() -> jdbcTemplate.update(
				"INSERT INTO farmer (farmer_id, collection_center_id, mobile_number, mobile_number_hash, phone_type) "
						+ "VALUES (?, NULL, 'M-null-center', ?, 'FEATURE_PHONE')", DbFixtures.id(),
				PiiFixtures.hash("M-null-center")),
				COLUMN_CANNOT_BE_NULL);
		assertRejected(() -> jdbcTemplate.update("DELETE FROM collection_center WHERE collection_center_id = ?",
				center), FK_PARENT_ROW_EXISTS);
	}

	// ---- B.4 ----------------------------------------------------------------------------------------------

	// Given a Milk Intake Record
	// When volume_liters is 0.01, 0 and -0.01
	// Then 0.01 is accepted and 0 and -0.01 are rejected by the CHECK (B.4)
	@Test
	void reqNfScal62_givenIntake_whenVolumeBoundary_thenPositiveAcceptedZeroAndNegativeRejected() {
		assertThat(db.intake(farmer, center, "0.01", "4.00")).isNotNull();
		for (String volume : List.of("0", "-0.01")) {
			assertRejected(() -> db.intake(farmer, center, volume, "4.00"), CHECK_VIOLATED);
		}
	}

	// Given a Milk Intake Record
	// When fat_percent is 0, 100, -0.01 and 100.01
	// Then 0 and 100 are accepted and -0.01 and 100.01 are rejected by the CHECK (B.4)
	@Test
	void reqNfScal62_givenIntake_whenFatPercentBoundary_thenZeroAndHundredAcceptedOutsideRejected() {
		for (String fat : List.of("0", "100")) {
			assertThat(db.intake(farmer, center, "10.00", fat)).isNotNull();
		}
		for (String fat : List.of("-0.01", "100.01")) {
			assertRejected(() -> db.intake(farmer, center, "10.00", fat), CHECK_VIOLATED);
		}
	}

	// ---- B.6 ----------------------------------------------------------------------------------------------

	// Given a Disbursement
	// When amount is 0.01, 0 and -1.00
	// Then 0.01 is accepted and 0 and -1.00 are rejected by the CHECK (B.6)
	@Test
	void reqNfScal62_givenDisbursement_whenAmountBoundary_thenPositiveAcceptedZeroAndNegativeRejected() {
		String staff = staff();
		assertThat(db.disbursement(farmer, staff, "0.01", "INITIATED")).isNotNull();
		for (String amount : List.of("0", "-1.00")) {
			assertRejected(() -> db.disbursement(farmer, staff, amount, "INITIATED"), CHECK_VIOLATED);
		}
	}

	// Given a Disbursement inserted without a status
	// When reading status
	// Then it defaults to INITIATED (B.6, Rule 5)
	@Test
	void reqNfScal62_givenDisbursementWithoutStatus_whenReadingStatus_thenDefaultsToInitiated() {
		String id = db.disbursementWithDefaultStatus(farmer, staff());
		assertThat(jdbcTemplate.queryForObject("SELECT status FROM disbursement WHERE disbursement_id = ?",
				String.class, id)).isEqualTo("INITIATED");
	}

	// Given the five lifecycle statuses of B.6 (Rule 5, Rule 7)
	// When a Disbursement is inserted with each, and then with an invalid status
	// Then all five are accepted and the invalid one is rejected as an invalid ENUM value
	@Test
	void reqNfScal62_givenDisbursementStatus_whenInsertedWithEachValue_thenFiveAcceptedInvalidRejected() {
		String staff = staff();
		for (String status : List.of("INITIATED", "PROOF_UPLOADED", "CONFIRMED", "DISPUTED", "FLAGGED")) {
			assertThat(db.disbursement(farmer, staff, "1.00", status)).isNotNull();
		}
		assertRejected(() -> db.disbursement(farmer, staff, "1.00", "PAID"), ENUM_DATA_TRUNCATED);
	}

	// Given a Disbursement
	// When method is BANK, CASH and an invalid value
	// Then BANK and CASH are accepted and the invalid value is rejected as an invalid ENUM value (B.6, Rule 5)
	@Test
	void reqNfScal62_givenDisbursementMethod_whenInsertedWithEachValue_thenBankCashAcceptedInvalidRejected() {
		String staff = staff();
		for (String method : List.of("BANK", "CASH")) {
			assertThat(db.disbursement(farmer, staff, "1.00", "INITIATED", method, null)).isNotNull();
		}
		assertRejected(() -> db.disbursement(farmer, staff, "1.00", "INITIATED", "CHEQUE", null),
				ENUM_DATA_TRUNCATED);
	}

	// Given a CONFIRMED Disbursement
	// When a Reversal Disbursement points at it versus at a non-existent id
	// Then the existing one is accepted and the non-existent one is rejected by the self-referencing FK (B.6)
	@Test
	void reqNfScal62_givenReversalDisbursement_whenReferencingOriginal_thenExistingAcceptedMissingRejected() {
		String staff = staff();
		String original = db.disbursement(farmer, staff, "5.00", "CONFIRMED");
		assertThat(db.disbursement(farmer, staff, "5.00", "INITIATED", "BANK", original)).isNotNull();
		assertRejected(() -> db.disbursement(farmer, staff, "5.00", "INITIATED", "BANK", DbFixtures.id()),
				FK_PARENT_ROW_MISSING);
	}

	// Given a CONFIRMED Disbursement that already has one Reversal (B.6, V14)
	// When a second Reversal points at the same original
	// Then it is rejected by the unique idx_disbursement_reversal, while many non-Reversal rows (NULL) are accepted
	@Test
	void reqFuncDisb10_givenReversalOfOriginal_whenSecondReversalOfSameOriginal_thenRejectedAndNullsStillAllowed() {
		String staff = staff();
		String original = db.disbursement(farmer, staff, "5.00", "CONFIRMED");
		assertThat(db.disbursement(farmer, staff, "5.00", "INITIATED", "BANK", original)).isNotNull();
		assertRejected(() -> db.disbursement(farmer, staff, "5.00", "INITIATED", "BANK", original), DUPLICATE_ENTRY);
		for (int i = 0; i < 3; i++) {
			assertThat(db.disbursement(farmer, staff, "1.00", "INITIATED")).isNotNull();
		}
	}

	// Given a Ledger_Entry insert
	// When the event type is the new REVERSAL_INCREASE (V15), the two old ones, and an unknown value
	// Then the three known values are accepted and the unknown one is rejected by the ENUM (B.5)
	@Test
	void reqFuncLedger2_givenLedgerEntryEventTypes_whenInserted_thenReversalIncreaseAcceptedUnknownRejected() {
		String intake = intakeOfFarmer();
		String disbursement = db.disbursement(farmer, staff(), "1.00", "CONFIRMED");

		assertThat(db.ledger(farmer, "INTAKE_INCREASE", "10.00", "10.00", intake, null)).isNotNull();
		assertThat(db.ledger(farmer, "DISBURSEMENT_DECREASE", "-1.00", "9.00", null, disbursement)).isNotNull();
		assertThat(db.ledger(farmer, "REVERSAL_INCREASE", "1.00", "10.00", null, disbursement)).isNotNull();
		assertRejected(() -> db.ledger(farmer, "REVERSAL_DECREASE", "1.00", "10.00", null, disbursement),
				ENUM_DATA_TRUNCATED);
	}

	// ---- foreign keys (no referential actions) ------------------------------------------------------------

	// Given a Milk Intake Record insert
	// When the farmer_id exists versus is unknown
	// Then the known one is accepted and the unknown one is rejected by the FK
	@Test
	void reqNfScal62_givenIntake_whenFarmerUnknown_thenRejectedByForeignKey() {
		assertThat(db.intake(farmer, center)).isNotNull();
		assertRejected(() -> db.intake(DbFixtures.id(), center), FK_PARENT_ROW_MISSING);
	}

	// Given a Ledger_Entry insert
	// When source_intake_id exists versus is unknown
	// Then the known one is accepted and the unknown one is rejected by the FK (B.5)
	@Test
	void reqNfScal62_givenLedgerEntry_whenSourceIntakeUnknown_thenRejectedByForeignKey() {
		assertThat(db.ledgerForIntake(farmer, intakeOfFarmer(), "10.00")).isNotNull();
		assertRejected(() -> db.ledgerForIntake(farmer, DbFixtures.id(), "10.00"), FK_PARENT_ROW_MISSING);
	}

	// Given a Ledger_Entry insert for a Disbursement decrease
	// When source_disbursement_id exists versus is unknown
	// Then the known one is accepted and the unknown one is rejected by the FK (B.5)
	@Test
	void reqNfScal62_givenLedgerEntry_whenSourceDisbursementUnknown_thenRejectedByForeignKey() {
		String disbursement = db.disbursement(farmer, staff(), "1.00", "CONFIRMED");
		assertThat(db.ledger(farmer, "DISBURSEMENT_DECREASE", "-1.00", "0.00", null, disbursement)).isNotNull();
		assertRejected(() -> db.ledger(farmer, "DISBURSEMENT_DECREASE", "-1.00", "0.00", null, DbFixtures.id()),
				FK_PARENT_ROW_MISSING);
	}

	// Given a Farmer with Milk Intake Records and a Farmer without
	// When each is deleted
	// Then the Farmer without children is deleted and the one with intakes is rejected (no ON DELETE actions)
	@Test
	void reqNfScal62_givenFarmerWithIntakes_whenDeleted_thenRejectedByForeignKey() {
		intakeOfFarmer();
		assertRejected(() -> jdbcTemplate.update("DELETE FROM farmer WHERE farmer_id = ?", farmer),
				FK_PARENT_ROW_EXISTS);
		assertThat(jdbcTemplate.update("DELETE FROM farmer WHERE farmer_id = ?", db.farmer(center))).isEqualTo(1);
	}

	// Given a Collection Center with staff and one without
	// When each is deleted
	// Then the center without children is deleted and the one with staff is rejected (no ON DELETE actions)
	@Test
	void reqNfScal62_givenCenterWithStaff_whenDeleted_thenRejectedByForeignKey() {
		staff();
		assertRejected(() -> jdbcTemplate.update("DELETE FROM collection_center WHERE collection_center_id = ?",
				center), FK_PARENT_ROW_EXISTS);
		assertThat(jdbcTemplate.update("DELETE FROM collection_center WHERE collection_center_id = ?",
				db.center())).isEqualTo(1);
	}

	// ---- characterization: what SQL deliberately does NOT enforce -----------------------------------------

	// CHARACTERIZATION TEST. A Ledger_Entry with both source ids NULL is ACCEPTED by SQL; "exactly one source"
	// is enforced only by the Ledger-mutation module (B.5, REQ-FUNC-LEDGER.5). If a future CHECK or trigger
	// enforces it in SQL, this test intentionally breaks and must be replaced by a rejection test.
	@Test
	void reqNfScal62_characterization_givenLedgerEntryWithNoSource_whenInserted_thenSqlAccepts() {
		assertThat(db.ledger(farmer, "INTAKE_INCREASE", "10.00", "10.00", null, null)).isNotNull();
	}

	// CHARACTERIZATION TEST. A CONFIRMED Disbursement's amount CAN be updated by SQL; immutability is enforced
	// only by the Disbursement-lifecycle service (SRS Invariant 8, B.6). If a future CHECK or trigger blocks it,
	// this test intentionally breaks and must be replaced by a rejection test.
	@Test
	void reqNfScal62_characterization_givenConfirmedDisbursement_whenAmountUpdated_thenSqlAccepts() {
		String id = db.disbursement(farmer, staff(), "5.00", "CONFIRMED");
		assertThat(jdbcTemplate.update("UPDATE disbursement SET amount = ? WHERE disbursement_id = ?", dec("6.00"),
				id)).isEqualTo(1);
	}

	// ---- indexes, mode, engine ----------------------------------------------------------------------------

	// Given inquiries for several Collection Centers (more than one row, so MySQL does not treat the table as constant)
	// When EXPLAIN runs a query filtered on collection_center_id
	// Then idx_inquiry_collection_center is a possible key (SRS Invariant 6, B.9, REQ-FUNC-PORTAL.6)
	@Test
	void reqNfScal62_givenInquiries_whenExplainFilteredByCenter_thenCenterIndexIsPossibleKey() {
		db.inquiry(farmer, center);
		db.inquiry(farmer, center);
		db.inquiry(farmer, db.center());
		Map<String, Object> plan = jdbcTemplate.queryForMap(
				"EXPLAIN SELECT inquiry_id FROM inquiry WHERE collection_center_id = 'fixed-literal-center-id'");
		assertThat(String.valueOf(plan.get("possible_keys"))).contains("idx_inquiry_collection_center");
	}

	// Given the connected MySQL server
	// When reading @@sql_mode
	// Then STRICT_TRANS_TABLES is on, which the ENUM, CHECK and range protections above rely on.
	// Verify the sql_mode on DigitalOcean Managed MySQL at provisioning; this test only proves the 8.4 container.
	@Test
	void reqNfScal62_givenMysqlServer_whenReadingSqlMode_thenStrictTransTablesEnabled() {
		assertThat(jdbcTemplate.queryForObject("SELECT @@sql_mode", String.class)).contains("STRICT_TRANS_TABLES");
	}

	// Given the migrated database
	// When reading engine and collation of each Appendix B table
	// Then all ten are InnoDB with utf8mb4_unicode_ci
	@Test
	void reqNfScal62_givenMigratedDatabase_whenReadingTableOptions_thenAllInnoDbUtf8mb4UnicodeCi() {
		SchemaInspector inspector = new SchemaInspector(jdbcTemplate);
		for (String table : SchemaMatchesAppendixBTest.TABLES) {
			assertThat(inspector.tableOptions(table)).as(table)
					.containsExactly(new SchemaInspector.TableOptions("InnoDB", "utf8mb4_unicode_ci"));
		}
	}
}
