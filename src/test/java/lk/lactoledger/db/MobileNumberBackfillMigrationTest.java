package lk.lactoledger.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import lk.lactoledger.migration.V17__encrypt_farmer_mobile_numbers;
import lk.lactoledger.migration.V21__encrypt_farmer_contact_and_bank_text;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * The data step of ADR-0015 D9 on a real MySQL: a database migrated to V15 gets legacy plaintext rows, then the rest of
 * the migrations (V16, the Java V17, V18) run through Flyway itself. Each test uses a database of its own inside the
 * shared container, so it does not touch the schema the Spring tests use. Plain JUnit, no Spring context; the keys
 * are fake ({@link PiiFixtures}).
 * Traceability (SRS Appendix F): TC-WB-PDPA-01 (mobile number), REQ-FUNC-PDPA.4.
 */
class MobileNumberBackfillMigrationTest {

	private static final String LOCAL = "0712345678";
	private static final String INTERNATIONAL = "+94712345678";
	private static final String OTHER = "0779876543";

	private JdbcTemplate jdbc;
	private DataSource dataSource;
	private DbFixtures db;

	@BeforeEach
	void createDatabaseMigratedToV15() {
		String name = "migtest_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
		var container = SharedMySqlContainer.INSTANCE;
		String root = container.getJdbcUrl().replaceFirst("/[^/?]*(\\?|$)", "/$1");
		try (Connection c = new DriverManagerDataSource(root, "root", container.getPassword()).getConnection()) {
			c.createStatement().execute("CREATE DATABASE " + name);
		}
		catch (java.sql.SQLException e) {
			throw new IllegalStateException(e);
		}
		dataSource = new DriverManagerDataSource(root + name, "root", container.getPassword());
		flyway("15", false).migrate();
		jdbc = new JdbcTemplate(dataSource);
		db = new DbFixtures(jdbc);
	}

	private Flyway flyway(String target, boolean withJavaMigration) {
		var config = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration");
		if (target != null) {
			config.target(target);
		}
		if (withJavaMigration) {
			config.javaMigrations(migration(), new V21__encrypt_farmer_contact_and_bank_text(PiiFixtures.protector()));
		}
		return config.load();
	}

	private static V17__encrypt_farmer_mobile_numbers migration() {
		return new V17__encrypt_farmer_mobile_numbers(PiiFixtures.protector(), PiiFixtures.index());
	}

	/** A Farmer as V15 stored it: plaintext number, no hash column yet. */
	private String legacyFarmer(String centerId, String mobile) {
		String id = DbFixtures.id();
		jdbc.update("INSERT INTO farmer (farmer_id, collection_center_id, mobile_number, phone_type) "
				+ "VALUES (?, ?, ?, 'FEATURE_PHONE')", id, centerId, mobile);
		return id;
	}

	private String legacyReceipt(String farmerId, String centerId, String mobile) {
		String intakeId = db.intake(farmerId, centerId);
		jdbc.update("INSERT INTO sms_receipt (sms_receipt_id, intake_id, farmer_mobile_number, volume_liters, "
				+ "lr_clr, fat_percent, snf_percent, accumulated_ledger_balance, delivery_timestamp) "
				+ "VALUES (?, ?, ?, 10.00, 28.00, 4.00, 8.00, 100.00, NOW())", DbFixtures.id(), intakeId, mobile);
		return intakeId;
	}

	private Map<String, Object> farmerRow(String farmerId) {
		return jdbc.queryForMap("SELECT mobile_number, mobile_number_hash FROM farmer WHERE farmer_id = ?", farmerId);
	}

	// Given a V15 database with plaintext Farmers, an Intake and an SMS Receipt
	// When Flyway applies V16, the Java V17 and V18
	// Then every number is ciphertext bound to its Farmer, the hash is set and equals the application's hash, the
	//      receipt number is ciphertext of the Farmer's number, the new unique index exists and the old one is gone
	@Test
	void reqFuncPdpa4_givenLegacyPlaintextRows_whenMigratedToLatest_thenEncryptedHashedAndIndexed() {
		String center = db.center();
		String first = legacyFarmer(center, LOCAL);
		String second = legacyFarmer(center, OTHER);
		String intakeId = legacyReceipt(first, center, LOCAL);

		flyway(null, true).migrate();

		for (var entry : Map.of(first, LOCAL, second, OTHER).entrySet()) {
			Map<String, Object> row = farmerRow(entry.getKey());
			assertThat((String) row.get("mobile_number")).startsWith("v1:").doesNotContain(entry.getValue());
			assertThat(PiiFixtures.reveal(entry.getKey(), (String) row.get("mobile_number")))
					.isEqualTo(entry.getValue());
			assertThat((String) row.get("mobile_number_hash")).matches("[0-9a-f]{64}")
					.isEqualTo(PiiFixtures.hash(entry.getValue()));
		}
		String receipt = jdbc.queryForObject("SELECT farmer_mobile_number FROM sms_receipt WHERE intake_id = ?",
				String.class, intakeId);
		assertThat(receipt).startsWith("v1:").doesNotContain(LOCAL);
		assertThat(PiiFixtures.reveal(first, receipt)).isEqualTo(LOCAL);

		List<String> indexes = jdbc.queryForList("SELECT DISTINCT index_name FROM information_schema.statistics "
				+ "WHERE table_schema = DATABASE() AND table_name = 'farmer'", String.class);
		assertThat(indexes).contains("idx_farmer_mobile_number_hash").doesNotContain("idx_farmer_mobile_number");
		assertThat(jdbc.queryForObject("SELECT is_nullable FROM information_schema.columns "
				+ "WHERE table_schema = DATABASE() AND table_name = 'farmer' AND column_name = 'mobile_number_hash'",
				String.class)).isEqualTo("NO");
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1", Integer.class))
				.isEqualTo(21);
	}

	// Given a database where the backfill already ran
	// When the backfill runs again
	// Then nothing changes: ciphertext is not re-encrypted (idempotent)
	@Test
	void reqFuncPdpa4_givenAlreadyBackfilledRows_whenRunAgain_thenNothingChanges() throws Exception {
		String center = db.center();
		String farmer = legacyFarmer(center, LOCAL);
		String intakeId = legacyReceipt(farmer, center, LOCAL);
		flyway(null, true).migrate();
		Map<String, Object> before = farmerRow(farmer);
		String receiptBefore = jdbc.queryForObject("SELECT farmer_mobile_number FROM sms_receipt WHERE intake_id = ?",
				String.class, intakeId);

		try (Connection connection = dataSource.getConnection()) {
			migration().backfill(connection);
		}

		assertThat(farmerRow(farmer)).isEqualTo(before);
		assertThat(jdbc.queryForObject("SELECT farmer_mobile_number FROM sms_receipt WHERE intake_id = ?",
				String.class, intakeId)).isEqualTo(receiptBefore);
	}

	// Given two legacy Farmers whose numbers are different strings but the same number after normalisation
	// When the rest of the migrations run
	// Then V17 aborts before writing anything, the error names the Farmer ids and no number, and the rows are unchanged
	@Test
	void reqFuncPdpa4_givenCollidingLegacyNumbers_whenMigrating_thenAbortsBeforeWritingAndNamesOnlyIds() {
		String center = db.center();
		String first = legacyFarmer(center, LOCAL);
		String second = legacyFarmer(center, INTERNATIONAL);
		String third = legacyFarmer(center, OTHER);
		legacyReceipt(first, center, LOCAL);

		assertThatThrownBy(() -> flyway(null, true).migrate()).isInstanceOf(FlywayException.class)
				.satisfies(e -> {
					String message = fullMessage(e);
					assertThat(message).contains(first, second).doesNotContain(third);
					assertThat(message).doesNotContain(LOCAL, INTERNATIONAL, OTHER, "712345678");
				});

		assertThat(jdbc.queryForObject("SELECT mobile_number FROM farmer WHERE farmer_id = ?", String.class, first))
				.isEqualTo(LOCAL);
		assertThat(jdbc.queryForObject("SELECT mobile_number FROM farmer WHERE farmer_id = ?", String.class, second))
				.isEqualTo(INTERNATIONAL);
		assertThat(jdbc.queryForObject("SELECT mobile_number FROM farmer WHERE farmer_id = ?", String.class, third))
				.isEqualTo(OTHER);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM farmer WHERE mobile_number_hash IS NOT NULL",
				Integer.class)).isZero();
		assertThat(jdbc.queryForObject("SELECT farmer_mobile_number FROM sms_receipt LIMIT 1", String.class))
				.isEqualTo(LOCAL);
	}

	// Given a Farmer that already has a hash and a legacy Farmer whose number normalises to the same value
	// When the backfill runs
	// Then it aborts naming both ids and writes nothing
	@Test
	void reqFuncPdpa4_givenLegacyNumberCollidingWithExistingHash_whenBackfilling_thenAbortsWithoutWriting()
			throws Exception {
		String center = db.center();
		String done = legacyFarmer(center, OTHER);
		String legacy = legacyFarmer(center, INTERNATIONAL);
		flyway("16", true).migrate();
		jdbc.update("UPDATE farmer SET mobile_number = ?, mobile_number_hash = ? WHERE farmer_id = ?",
				PiiFixtures.cipher(done, LOCAL), PiiFixtures.hash(LOCAL), done);

		try (Connection connection = dataSource.getConnection()) {
			assertThatThrownBy(() -> migration().backfill(connection)).isInstanceOf(IllegalStateException.class)
					.hasMessageContaining(done).hasMessageContaining(legacy)
					.satisfies(e -> assertThat(e.getMessage()).doesNotContain(LOCAL, INTERNATIONAL, "712345678"));
		}

		assertThat(jdbc.queryForObject("SELECT mobile_number FROM farmer WHERE farmer_id = ?", String.class, legacy))
				.isEqualTo(INTERNATIONAL);
		assertThat(jdbc.queryForObject("SELECT mobile_number_hash FROM farmer WHERE farmer_id = ?", String.class,
				legacy)).isNull();
	}

	// Given a database where V16 is applied but the backfill did not run
	// When V18 is applied
	// Then it fails (a NULL hash remains), which is intended
	@Test
	void reqFuncPdpa4_givenNullHashRemains_whenApplyingV18_thenFails() {
		legacyFarmer(db.center(), LOCAL);
		flyway("16", false).migrate();

		assertThatThrownBy(() -> flyway("18", false).migrate()).isInstanceOf(FlywayException.class);
	}

	private static String fullMessage(Throwable e) {
		StringBuilder all = new StringBuilder();
		for (Throwable t = e; t != null; t = t.getCause()) {
			all.append(t.getMessage()).append('\n');
		}
		return all.toString();
	}
}
