package lk.lactoledger.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Proves the migrated schema matches SRS Appendix B (B.1-B.10) exactly. Every expectation below is typed by hand
 * from Appendix B, using MySQL 8.4's normalised spelling (BOOLEAN -> tinyint(1), etc.); none is generated from the
 * migration SQL.
 */
class SchemaMatchesAppendixBTest extends AbstractMySqlIntegrationTest {

	static final List<String> TABLES = List.of("aggregator_management_official", "collection_center", "collection_center_staff", "data_subject_request", "disbursement", "disbursement_idempotency_key",
			"farmer", "farmer_portal_session", "inquiry", "intake_idempotency_key", "ledger_entry", "milk_intake_record", "sms_receipt");

	private static final String ON_UPDATE = "on update CURRENT_TIMESTAMP";

	record Col(String name, String type, boolean nullable, String defaultValue, boolean onUpdate) {
	}

	record Idx(String name, List<String> columns, boolean unique) {
	}

	record Spec(String table, List<Col> columns, List<Idx> indexes, Map<String, String> checks,
			Map<String, List<String>> enums, List<String> implicitFkIndexes) {
	}

	@Autowired
	private Flyway flyway;

	// ---- spec helpers -------------------------------------------------------------------------------------

	private static Col notNull(String name, String type) {
		return new Col(name, type, false, null, false);
	}

	private static Col nullable(String name, String type) {
		return new Col(name, type, true, null, false);
	}

	private static Col notNullDefault(String name, String type, String def) {
		return new Col(name, type, false, def, false);
	}

	private static Col createdAt() {
		return new Col("created_at", "datetime", true, "CURRENT_TIMESTAMP", false);
	}

	private static Col updatedAt() {
		return new Col("updated_at", "datetime", true, "CURRENT_TIMESTAMP", true);
	}

	private static Idx pk(String column) {
		return new Idx("PRIMARY", List.of(column), true);
	}

	private static Idx idx(String name, String... columns) {
		return new Idx(name, List.of(columns), false);
	}

	private static Idx unique(String name, String... columns) {
		return new Idx(name, List.of(columns), true);
	}

	private static Spec spec(String table, List<Col> columns, List<Idx> indexes, Map<String, String> checks,
			Map<String, List<String>> enums, List<String> implicit) {
		return new Spec(table, columns, indexes, checks, enums, implicit);
	}

	// ---- Appendix B specs ---------------------------------------------------------------------------------

	private static Spec farmerSpec() {
		return spec("farmer",
				List.of(notNull("farmer_id", "varchar(36)"), notNull("collection_center_id", "varchar(36)"),
						notNull("mobile_number", "varchar(255)"), notNull("mobile_number_hash", "char(64)"),
						notNull("phone_type", "enum('FEATURE_PHONE','SMARTPHONE')"),
						notNullDefault("consent_signature_captured", "tinyint(1)", "0"),
						nullable("consent_timestamp", "datetime"),
						notNullDefault("ledger_balance", "decimal(15,2)", "0.00"),
						nullable("bank_name", "varchar(640)"), nullable("bank_account_number", "varchar(255)"),
						nullable("bank_account_holder_name", "varchar(640)"),
						nullable("contact_details", "varchar(1536)"),
						nullable("portal_credentials_hash", "varchar(255)"), nullable("erased_at", "datetime"),
						createdAt(), updatedAt()),
				List.of(pk("farmer_id"), idx("idx_farmer_collection_center", "collection_center_id"),
						unique("idx_farmer_mobile_number_hash", "mobile_number_hash")),
				Map.of("chk_farmer_ledger_balance", "ledger_balance>=0", "chk_farmer_consent_consistency",
						"consent_signature_captured=0andconsent_timestampisnullor"
								+ "consent_signature_captured=1andconsent_timestampisnotnull"),
				Map.of("phone_type", List.of("FEATURE_PHONE", "SMARTPHONE")), List.of());
	}

	private static Spec collectionCenterSpec() {
		return spec("collection_center",
				List.of(notNull("collection_center_id", "varchar(36)"), notNull("name", "varchar(150)"),
						notNull("region", "varchar(100)"),
						notNullDefault("disbursement_frequency", "enum('WEEKLY','MONTHLY')", "MONTHLY"),
						createdAt(), updatedAt()),
				List.of(pk("collection_center_id")), Map.of(),
				Map.of("disbursement_frequency", List.of("WEEKLY", "MONTHLY")), List.of());
	}

	private static Spec staffSpec() {
		return spec("collection_center_staff",
				List.of(notNull("staff_id", "varchar(36)"), notNull("username", "varchar(50)"),
						notNull("collection_center_id", "varchar(36)"),
						notNull("role", "enum('STAFF','ADMIN')"), notNull("credentials_hash", "varchar(255)"),
						createdAt(), updatedAt()),
				List.of(pk("staff_id"), unique("idx_staff_username", "username"),
						idx("idx_staff_collection_center", "collection_center_id")),
				Map.of(),
				Map.of("role", List.of("STAFF", "ADMIN")), List.of());
	}

	private static Spec aggregatorOfficialSpec() {
		return spec("aggregator_management_official",
				List.of(notNull("official_id", "varchar(36)"), notNull("username", "varchar(50)"),
						notNull("credentials_hash", "varchar(255)"), createdAt(), updatedAt()),
				List.of(pk("official_id"), unique("idx_aggregator_official_username", "username")), Map.of(),
				Map.of(), List.of());
	}

	private static Spec intakeSpec() {
		return spec("milk_intake_record",
				List.of(notNull("intake_id", "varchar(36)"), notNull("farmer_id", "varchar(36)"),
						notNull("collection_center_id", "varchar(36)"), notNull("volume_liters", "decimal(10,2)"),
						notNull("lr_clr", "decimal(6,2)"), notNull("fat_percent", "decimal(5,2)"),
						notNull("snf_percent", "decimal(5,2)"), notNull("nf_value", "decimal(8,4)"),
						notNull("payout_amount", "decimal(15,2)"), notNull("intake_timestamp", "datetime")),
				List.of(pk("intake_id"), idx("idx_intake_farmer", "farmer_id"),
						idx("idx_intake_center_timestamp", "collection_center_id", "intake_timestamp")),
				Map.of("chk_milk_intake_record_volume_liters", "volume_liters>0",
						"chk_milk_intake_record_fat_percent", "fat_percent>=0andfat_percent<=100"),
				Map.of(), List.of());
	}

	private static Spec ledgerSpec() {
		return spec("ledger_entry",
				List.of(notNull("ledger_entry_id", "varchar(36)"), notNull("farmer_id", "varchar(36)"),
						notNull("event_type", "enum('INTAKE_INCREASE','DISBURSEMENT_DECREASE','REVERSAL_INCREASE')"),
						notNull("amount", "decimal(15,2)"), nullable("source_intake_id", "varchar(36)"),
						nullable("source_disbursement_id", "varchar(36)"),
						notNull("resulting_balance", "decimal(15,2)"), notNull("created_at", "datetime")),
				List.of(pk("ledger_entry_id"), idx("idx_ledger_farmer_created", "farmer_id", "created_at")),
				Map.of("chk_ledger_entry_resulting_balance", "resulting_balance>=0"),
				Map.of("event_type", List.of("INTAKE_INCREASE", "DISBURSEMENT_DECREASE", "REVERSAL_INCREASE")),
				List.of("fk_ledger_entry_source_intake_id", "fk_ledger_entry_source_disbursement_id"));
	}

	private static Spec disbursementSpec() {
		return spec("disbursement",
				List.of(notNull("disbursement_id", "varchar(36)"), notNull("farmer_id", "varchar(36)"),
						notNull("initiating_staff_id", "varchar(36)"), notNull("method", "enum('BANK','CASH')"),
						notNull("amount", "decimal(15,2)"), notNull("disbursement_date", "date"),
						notNull("frequency_context", "enum('WEEKLY','MONTHLY')"),
						notNullDefault("status",
								"enum('INITIATED','PROOF_UPLOADED','CONFIRMED','DISPUTED','FLAGGED')", "INITIATED"),
						nullable("proof_of_payment_file_ref", "varchar(255)"),
						nullable("dispute_reason", "varchar(500)"),
						nullable("reversal_of_disbursement_id", "varchar(36)"),
						nullable("reversal_justification_file_ref", "varchar(255)"), createdAt(), updatedAt()),
				List.of(pk("disbursement_id"), idx("idx_disbursement_farmer", "farmer_id"),
						idx("idx_disbursement_status", "status"),
						unique("idx_disbursement_reversal", "reversal_of_disbursement_id")),
				Map.of("chk_disbursement_amount", "amount>0"),
				Map.of("method", List.of("BANK", "CASH"), "frequency_context", List.of("WEEKLY", "MONTHLY"),
						"status", List.of("INITIATED", "PROOF_UPLOADED", "CONFIRMED", "DISPUTED", "FLAGGED")),
				List.of("fk_disbursement_initiating_staff_id"));
	}

	private static Spec smsReceiptSpec() {
		return spec("sms_receipt",
				List.of(notNull("sms_receipt_id", "varchar(36)"), notNull("intake_id", "varchar(36)"),
						notNull("farmer_mobile_number", "varchar(255)"), notNull("volume_liters", "decimal(10,2)"),
						notNull("lr_clr", "decimal(6,2)"), notNull("fat_percent", "decimal(5,2)"),
						notNull("snf_percent", "decimal(5,2)"), notNull("accumulated_ledger_balance", "decimal(15,2)"),
						notNull("delivery_timestamp", "datetime")),
				List.of(pk("sms_receipt_id"), unique("idx_sms_receipt_intake", "intake_id")), Map.of(), Map.of(),
				List.of());
	}

	private static Spec sessionSpec() {
		return spec("farmer_portal_session",
				List.of(notNull("session_id", "varchar(36)"), notNull("farmer_id", "varchar(36)"),
						notNull("session_token", "varchar(500)"), createdAt(), notNull("expires_at", "datetime")),
				List.of(pk("session_id"), idx("idx_portal_session_farmer", "farmer_id")), Map.of(), Map.of(),
				List.of());
	}

	private static Spec dataSubjectRequestSpec() {
		return spec("data_subject_request",
				List.of(notNull("request_id", "varchar(36)"), notNull("farmer_id", "varchar(36)"),
						notNull("request_type", "enum('ACCESS','ERASURE')"),
						notNull("status", "enum('OPEN','FULFILLED')"), notNull("received_at", "datetime"),
						notNull("due_at", "datetime"), nullable("resolved_at", "datetime"),
						notNull("logged_by_staff_id", "varchar(36)"), nullable("resolved_by_staff_id", "varchar(36)"),
						createdAt()),
				List.of(pk("request_id"), idx("idx_dsr_status_due", "status", "due_at"),
						idx("idx_dsr_farmer", "farmer_id")),
				Map.of(), Map.of("request_type", List.of("ACCESS", "ERASURE"), "status", List.of("OPEN", "FULFILLED")),
				List.of("fk_dsr_logged_by_staff_id", "fk_dsr_resolved_by_staff_id"));
	}

	private static Spec intakeIdempotencyKeySpec() {
		return spec("intake_idempotency_key",
				List.of(notNull("collection_center_id", "varchar(36)"), notNull("idempotency_key", "char(36)"),
						notNull("request_hash", "char(64)"), nullable("intake_id", "varchar(36)"),
						notNullDefault("created_at", "datetime", "CURRENT_TIMESTAMP")),
				List.of(new Idx("PRIMARY", List.of("collection_center_id", "idempotency_key"), true),
						unique("uq_idempotency_intake", "intake_id")),
				Map.of(), Map.of(), List.of());
	}

	private static Spec disbursementIdempotencyKeySpec() {
		return spec("disbursement_idempotency_key",
				List.of(notNull("collection_center_id", "varchar(36)"), notNull("idempotency_key", "char(36)"),
						notNull("request_hash", "char(64)"), nullable("disbursement_id", "varchar(36)"),
						notNullDefault("created_at", "datetime", "CURRENT_TIMESTAMP")),
				List.of(new Idx("PRIMARY", List.of("collection_center_id", "idempotency_key"), true),
						unique("uq_disbursement_idempotency", "disbursement_id")),
				Map.of(), Map.of(), List.of());
	}

	private static Spec inquirySpec() {
		return spec("inquiry",
				List.of(notNull("inquiry_id", "varchar(36)"), notNull("farmer_id", "varchar(36)"),
						notNull("collection_center_id", "varchar(36)"), notNull("inquiry_text", "text"),
						notNull("submission_timestamp", "datetime"), notNull("status", "varchar(50)"),
						nullable("reply_text", "text"), nullable("reply_timestamp", "datetime")),
				List.of(pk("inquiry_id"), idx("idx_inquiry_collection_center", "collection_center_id"),
						idx("idx_inquiry_farmer", "farmer_id")),
				Map.of(), Map.of(), List.of());
	}

	/** Every foreign key in Appendix B, keyed "table.column" -> "referenced_table.referenced_column". */
	private static Map<String, String> expectedForeignKeys() {
		Map<String, String> fks = new TreeMap<>();
		fks.put("collection_center_staff.collection_center_id", "collection_center.collection_center_id");
		fks.put("farmer.collection_center_id", "collection_center.collection_center_id");
		fks.put("milk_intake_record.farmer_id", "farmer.farmer_id");
		fks.put("milk_intake_record.collection_center_id", "collection_center.collection_center_id");
		fks.put("ledger_entry.farmer_id", "farmer.farmer_id");
		fks.put("ledger_entry.source_intake_id", "milk_intake_record.intake_id");
		fks.put("ledger_entry.source_disbursement_id", "disbursement.disbursement_id");
		fks.put("disbursement.farmer_id", "farmer.farmer_id");
		fks.put("disbursement.initiating_staff_id", "collection_center_staff.staff_id");
		fks.put("disbursement.reversal_of_disbursement_id", "disbursement.disbursement_id");
		fks.put("sms_receipt.intake_id", "milk_intake_record.intake_id");
		fks.put("farmer_portal_session.farmer_id", "farmer.farmer_id");
		fks.put("data_subject_request.farmer_id", "farmer.farmer_id");
		fks.put("data_subject_request.logged_by_staff_id", "collection_center_staff.staff_id");
		fks.put("data_subject_request.resolved_by_staff_id", "collection_center_staff.staff_id");
		fks.put("inquiry.farmer_id", "farmer.farmer_id");
		fks.put("inquiry.collection_center_id", "collection_center.collection_center_id");
		fks.put("intake_idempotency_key.collection_center_id", "collection_center.collection_center_id");
		fks.put("intake_idempotency_key.intake_id", "milk_intake_record.intake_id");
		fks.put("disbursement_idempotency_key.collection_center_id", "collection_center.collection_center_id");
		fks.put("disbursement_idempotency_key.disbursement_id", "disbursement.disbursement_id");
		return fks;
	}

	// ---- assertions ---------------------------------------------------------------------------------------

	/** Lower-case; drop backticks, parentheses and whitespace so MySQL's rewritten CHECK text is comparable. */
	static String normaliseCheck(String clause) {
		return clause.toLowerCase().replaceAll("[`()\\s]", "");
	}

	/** Reused by MySqlFlywaySmokeTest: Flyway reports exactly versions 1-22, in order, all successful. */
	static void assertAllMigrationsApplied(Flyway flyway) {
		MigrationInfo[] applied = flyway.info().all();
		assertThat(applied).extracting(m -> m.getVersion().getVersion())
				.containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21", "22", "23");
		assertThat(applied).extracting(MigrationInfo::getState).containsOnly(MigrationState.SUCCESS);
	}

	private void assertColumns(SchemaInspector inspector, Spec spec) {
		List<SchemaInspector.Column> actual = inspector.columns(spec.table());
		List<SchemaInspector.Column> expected = spec.columns().stream()
				.map(c -> new SchemaInspector.Column(c.name(), c.type(), c.nullable(), c.defaultValue())).toList();
		assertThat(actual).as("%s columns (order, type, nullability, default)", spec.table()).isEqualTo(expected);
	}

	private void assertOnUpdate(SchemaInspector inspector, Spec spec) {
		for (Col col : spec.columns()) {
			assertThat(inspector.columnExtra(spec.table(), col.name()).contains(ON_UPDATE))
					.as("%s.%s ON UPDATE CURRENT_TIMESTAMP", spec.table(), col.name()).isEqualTo(col.onUpdate());
		}
	}

	private void assertChecks(SchemaInspector inspector, Spec spec) {
		Map<String, String> actual = new TreeMap<>();
		inspector.checkConstraints(spec.table()).forEach(c -> actual.put(c.name(), normaliseCheck(c.clause())));
		assertThat(actual).as("%s CHECK constraints (exact set)", spec.table())
				.isEqualTo(new TreeMap<>(spec.checks()));
	}

	private void assertEnums(SchemaInspector inspector, Spec spec) {
		spec.enums().forEach((column, values) -> assertThat(inspector.enumValues(spec.table(), column))
				.as("%s.%s ENUM values", spec.table(), column).isEqualTo(values));
	}

	/** Implicit FK indexes: non-unique, single-column, named exactly like a foreign-key constraint on the table. */
	private List<SchemaInspector.Index> implicitFkIndexes(SchemaInspector inspector, String table) {
		List<String> fkNames = inspector.foreignKeys(table).stream().map(SchemaInspector.ForeignKey::name).toList();
		return inspector.indexes(table).stream()
				.filter(i -> !i.unique() && i.columns().size() == 1 && fkNames.contains(i.name())).toList();
	}

	private void assertIndexes(SchemaInspector inspector, Spec spec) {
		List<SchemaInspector.Index> implicit = implicitFkIndexes(inspector, spec.table());
		assertThat(implicit).as("%s implicit FK indexes", spec.table()).extracting(SchemaInspector.Index::name)
				.containsExactlyInAnyOrderElementsOf(spec.implicitFkIndexes());
		List<SchemaInspector.Index> explicit = new ArrayList<>(inspector.indexes(spec.table()));
		explicit.removeAll(implicit);
		List<SchemaInspector.Index> expected = spec.indexes().stream()
				.map(i -> new SchemaInspector.Index(i.name(), i.columns(), i.unique())).toList();
		assertThat(explicit).as("%s explicit indexes", spec.table()).containsExactlyInAnyOrderElementsOf(expected);
	}

	private void assertMatchesAppendixB(Spec spec) {
		SchemaInspector inspector = new SchemaInspector(jdbcTemplate);
		assertColumns(inspector, spec);
		assertOnUpdate(inspector, spec);
		assertChecks(inspector, spec);
		assertEnums(inspector, spec);
		assertIndexes(inspector, spec);
	}

	// ---- tests --------------------------------------------------------------------------------------------

	// Given a clean database migrated by Flyway
	// When listing tables (excluding flyway_schema_history)
	// Then exactly the thirteen Appendix B tables exist
	@Test
	void reqNfScal62_givenMigratedDatabase_whenListingTables_thenExactlyTheThirteenAppendixBTables() {
		assertThat(new SchemaInspector(jdbcTemplate).tableNames()).containsExactlyElementsOf(TABLES);
	}

	// Given a clean database migrated by Flyway
	// When reading Flyway's migration history
	// Then versions 1 to 23 were applied in order, all successfully
	@Test
	void reqNfScal62_givenMigratedDatabase_whenReadingFlywayInfo_thenVersionsOneToTwentyThreeSucceeded() {
		assertAllMigrationsApplied(flyway);
	}

	// Given a migrated database
	// When collecting every foreign key across all tables
	// Then they equal Appendix B's FK list, including the Disbursement self-reference
	@Test
	void reqNfScal62_givenMigratedDatabase_whenInspectingForeignKeys_thenMatchesAppendixB() {
		SchemaInspector inspector = new SchemaInspector(jdbcTemplate);
		Map<String, String> actual = new TreeMap<>();
		for (String table : TABLES) {
			inspector.foreignKeys(table).forEach(fk -> actual.put(table + "." + fk.column(),
					fk.referencedTable() + "." + fk.referencedColumn()));
		}
		assertThat(actual).isEqualTo(expectedForeignKeys());
	}

	// Given a migrated database
	// When inspecting farmer
	// Then it matches Appendix B.1 exactly
	@Test
	void reqNfScal62_givenMigratedDatabase_whenInspectingFarmer_thenMatchesAppendixB1() {
		assertMatchesAppendixB(farmerSpec());
	}

	// Given a migrated database
	// When inspecting collection_center
	// Then it matches Appendix B.2 exactly
	@Test
	void reqNfScal62_givenMigratedDatabase_whenInspectingCollectionCenter_thenMatchesAppendixB2() {
		assertMatchesAppendixB(collectionCenterSpec());
	}

	// Given a migrated database
	// When inspecting collection_center_staff
	// Then it matches Appendix B.3 exactly, with username after staff_id and the unique idx_staff_username
	@Test
	void reqNfScal62_givenMigratedDatabase_whenInspectingCollectionCenterStaff_thenMatchesAppendixB3() {
		assertMatchesAppendixB(staffSpec());
	}

	// Given a migrated database
	// When inspecting aggregator_management_official
	// Then it matches Appendix B.10 exactly, with the unique idx_aggregator_official_username index
	@Test
	void reqFuncAuth4_givenMigratedDatabase_whenInspectingAggregatorOfficial_thenMatchesAppendixB10() {
		assertMatchesAppendixB(aggregatorOfficialSpec());
	}

	// Given a migrated database
	// When inspecting milk_intake_record
	// Then it matches Appendix B.4 exactly, with only the composite (collection_center_id, intake_timestamp) index
	@Test
	void reqNfScal62_givenMigratedDatabase_whenInspectingMilkIntakeRecord_thenMatchesAppendixB4() {
		assertMatchesAppendixB(intakeSpec());
	}

	// Given a migrated database
	// When inspecting ledger_entry
	// Then it matches Appendix B.5 exactly, with no sign-vs-event_type or exactly-one-source CHECK
	@Test
	void reqNfScal62_givenMigratedDatabase_whenInspectingLedgerEntry_thenMatchesAppendixB5() {
		assertMatchesAppendixB(ledgerSpec());
	}

	// Given a migrated database
	// When inspecting disbursement
	// Then it matches Appendix B.6 exactly
	@Test
	void reqNfScal62_givenMigratedDatabase_whenInspectingDisbursement_thenMatchesAppendixB6() {
		assertMatchesAppendixB(disbursementSpec());
	}

	// Given a migrated database
	// When inspecting sms_receipt
	// Then it matches Appendix B.7 exactly, with the unique intake_id index (SRS Invariant 3)
	@Test
	void reqNfScal62_givenMigratedDatabase_whenInspectingSmsReceipt_thenMatchesAppendixB7() {
		assertMatchesAppendixB(smsReceiptSpec());
	}

	// Given a migrated database
	// When inspecting farmer_portal_session
	// Then it matches Appendix B.8 exactly
	@Test
	void reqNfScal62_givenMigratedDatabase_whenInspectingFarmerPortalSession_thenMatchesAppendixB8() {
		assertMatchesAppendixB(sessionSpec());
	}

	// Given a migrated database
	// When inspecting data_subject_request
	// Then it matches Appendix B.11 exactly (ADR-0015 D5): no collection_center_id column, the two indexes
	@Test
	void reqFuncPdpa3_givenMigratedDatabase_whenInspectingDataSubjectRequest_thenMatchesAppendixB11() {
		assertMatchesAppendixB(dataSubjectRequestSpec());
	}

	// Given a migrated database
	// When inspecting intake_idempotency_key
	// Then it matches Appendix B.12 exactly (ADR-0019 D2): composite primary key, nullable intake_id with a unique index
	@Test
	void reqNfRely52_givenMigratedDatabase_whenInspectingIntakeIdempotencyKey_thenMatchesAppendixB12() {
		assertMatchesAppendixB(intakeIdempotencyKeySpec());
	}

	// Given a migrated database
	// When inspecting disbursement_idempotency_key
	// Then it matches Appendix B.13 exactly (ADR-0022): composite primary key, nullable disbursement_id with a unique index
	@Test
	void reqNfRely52_givenMigratedDatabase_whenInspectingDisbursementIdempotencyKey_thenMatchesAppendixB13() {
		assertMatchesAppendixB(disbursementIdempotencyKeySpec());
	}

	// Given a migrated database
	// When inspecting inquiry
	// Then it matches Appendix B.9 exactly, with status still VARCHAR(50) (TBD-17)
	@Test
	void reqNfScal62_givenMigratedDatabase_whenInspectingInquiry_thenMatchesAppendixB9() {
		assertMatchesAppendixB(inquirySpec());
	}
}
