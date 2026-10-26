package lk.lactoledger.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import lk.lactoledger.common.security.PiiProtector;
import lk.lactoledger.migration.V17__encrypt_farmer_mobile_numbers;
import lk.lactoledger.migration.V21__encrypt_farmer_contact_and_bank_text;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * ADR-0015 D19, D21 on a real MySQL: a database migrated to V19 gets legacy plaintext rows, then V20 (widen) and the
 * Java V21 run through Flyway itself. Each test uses a database of its own inside the shared container. Plain JUnit, no
 * Spring context; the keys are fake ({@link PiiFixtures}). Fake Farmer data only.
 * Traceability (SRS Appendix F): REQ-FUNC-PDPA.4, REQ-NF-SEC-3.1, TC-WB-PDPA-01.
 */
class FarmerTextBackfillMigrationTest {

	/** 255 characters, a mix of 1-, 2-, 3- and 4-byte characters. */
	private static final String LONG_UNICODE = ("aé€" + new String(Character.toChars(0x1F600))).repeat(63)
			+ "abc";
	/** Free text that looks like a stored value: V21 must still encrypt it (D21). */
	private static final String LOOKS_ENCRYPTED = "v1:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";

	private JdbcTemplate jdbc;
	private DataSource dataSource;
	private DbFixtures db;

	@BeforeEach
	void createDatabaseMigratedToV19() {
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
		flyway("19", PiiFixtures.protector()).migrate();
		jdbc = new JdbcTemplate(dataSource);
		db = new DbFixtures(jdbc);
	}

	private Flyway flyway(String target, PiiProtector forV21) {
		var config = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").javaMigrations(
				new V17__encrypt_farmer_mobile_numbers(PiiFixtures.protector(), PiiFixtures.index()),
				new V21__encrypt_farmer_contact_and_bank_text(forV21));
		if (target != null) {
			config.target(target);
		}
		return config.load();
	}

	/** A Farmer as V19 stored it: protected number and hash, plaintext contact and bank text. */
	private String legacyFarmer(String centerId, String contact, String bankName, String holder) {
		String id = DbFixtures.id();
		String mobile = "M" + id.substring(0, 12);
		jdbc.update("INSERT INTO farmer (farmer_id, collection_center_id, mobile_number, mobile_number_hash, "
				+ "phone_type, contact_details, bank_name, bank_account_holder_name) "
				+ "VALUES (?, ?, ?, ?, 'FEATURE_PHONE', ?, ?, ?)", id, centerId, PiiFixtures.cipher(id, mobile),
				PiiFixtures.hash(mobile), contact, bankName, holder);
		return id;
	}

	private List<Map<String, Object>> snapshot() {
		return jdbc.queryForList("SELECT farmer_id, contact_details, bank_name, bank_account_holder_name, "
				+ "bank_account_number FROM farmer ORDER BY farmer_id");
	}

	// Given a V19 database with legacy rows: a contact text that starts with "v1:", a NULL contact with bank text, a
	//       255-character Unicode contact, a row with everything NULL, and a bank account number under the bank key
	// When Flyway applies V20 and the Java V21
	// Then every value is ciphertext that decrypts to the original, NULL stays NULL, the account number is untouched
	//      and the three columns have the V20 widths
	@Test
	void reqFuncPdpa4_givenLegacyRowsAtV19_whenMigratedToLatest_thenEveryValueDecryptsToTheOriginal() {
		String center = db.center();
		String startsWithPrefix = legacyFarmer(center, LOOKS_ENCRYPTED, "Fake Bank", "A. Holder");
		String nullContact = legacyFarmer(center, null, "Other Bank", null);
		String longContact = legacyFarmer(center, LONG_UNICODE, null, null);
		String allNull = legacyFarmer(center, null, null, null);
		jdbc.update("UPDATE farmer SET bank_account_number = 'v1:keptAsIs' WHERE farmer_id = ?", startsWithPrefix);
		assertThat(LONG_UNICODE.codePointCount(0, LONG_UNICODE.length())).isEqualTo(255);

		flyway(null, PiiFixtures.protector()).migrate();

		assertThat(PiiFixtures.farmerText(jdbc, startsWithPrefix, "contact_details")).isEqualTo(LOOKS_ENCRYPTED);
		assertThat(PiiFixtures.farmerText(jdbc, startsWithPrefix, "bank_name")).isEqualTo("Fake Bank");
		assertThat(PiiFixtures.farmerText(jdbc, startsWithPrefix, "bank_account_holder_name")).isEqualTo("A. Holder");
		assertThat(PiiFixtures.farmerText(jdbc, nullContact, "contact_details")).isNull();
		assertThat(PiiFixtures.farmerText(jdbc, nullContact, "bank_name")).isEqualTo("Other Bank");
		assertThat(PiiFixtures.farmerText(jdbc, nullContact, "bank_account_holder_name")).isNull();
		assertThat(PiiFixtures.farmerText(jdbc, longContact, "contact_details")).isEqualTo(LONG_UNICODE);
		assertThat(jdbc.queryForMap("SELECT contact_details, bank_name, bank_account_holder_name FROM farmer "
				+ "WHERE farmer_id = ?", allNull).values()).containsOnlyNulls();
		for (String id : List.of(startsWithPrefix, longContact)) {
			String stored = jdbc.queryForObject("SELECT contact_details FROM farmer WHERE farmer_id = ?", String.class,
					id);
			assertThat(stored).startsWith("v1:").isNotEqualTo(LONG_UNICODE).isNotEqualTo(LOOKS_ENCRYPTED);
		}
		assertThat(jdbc.queryForObject("SELECT bank_account_number FROM farmer WHERE farmer_id = ?", String.class,
				startsWithPrefix)).isEqualTo("v1:keptAsIs");
		for (String column : List.of("contact_details", "bank_name", "bank_account_holder_name")) {
			long width = jdbc.queryForObject("SELECT character_maximum_length FROM information_schema.columns "
					+ "WHERE table_schema = DATABASE() AND table_name = 'farmer' AND column_name = ?", Long.class,
					column);
			assertThat(width).isEqualTo("contact_details".equals(column) ? 1536 : 640);
		}
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1", Integer.class))
				.isEqualTo(21);
	}

	// Given 520 legacy rows (more than one write batch) and a protector that fails on its 510th call
	// When V21 runs through Flyway
	// Then the migration fails, V21 is not recorded, and EVERY row is unchanged (the first batch was rolled back too)
	@Test
	void reqFuncPdpa4_givenFailurePartWay_whenV21Runs_thenEveryRowIsUnchanged() {
		String center = db.center();
		for (int i = 0; i < 520; i++) {
			legacyFarmer(center, "Fake address " + i, null, null);
		}
		List<Map<String, Object>> before = snapshot();
		AtomicInteger calls = new AtomicInteger();
		PiiProtector failing = new PiiProtector() {
			@Override
			public String protect(String farmerId, String plaintext) {
				if (calls.incrementAndGet() == 510) {
					throw new IllegalStateException("forced failure");
				}
				return PiiFixtures.protector().protect(farmerId, plaintext);
			}

			@Override
			public String reveal(String farmerId, String stored) {
				return PiiFixtures.protector().reveal(farmerId, stored);
			}
		};

		assertThatThrownBy(() -> flyway(null, failing).migrate()).isInstanceOf(FlywayException.class);

		assertThat(calls.get()).isEqualTo(510);
		assertThat(snapshot()).isEqualTo(before);
		assertThat(jdbc.queryForObject(
				"SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1 AND version = '21'", Integer.class))
				.isZero();
	}

	// Given a database where V21 already ran
	// When it runs again by hand
	// Then it encrypts again (no "already encrypted" test on text, D21): the value is wrapped twice, which is why
	//      Flyway must run it exactly once
	@Test
	void reqFuncPdpa4_givenValuesAlreadyEncrypted_whenRunByHandAgain_thenTheyAreEncryptedAgain() throws Exception {
		String farmer = legacyFarmer(db.center(), "Fake address", null, null);
		flyway(null, PiiFixtures.protector()).migrate();
		String once = jdbc.queryForObject("SELECT contact_details FROM farmer WHERE farmer_id = ?", String.class,
				farmer);

		try (Connection connection = dataSource.getConnection()) {
			new V21__encrypt_farmer_contact_and_bank_text(PiiFixtures.protector()).backfill(connection);
		}

		String twice = jdbc.queryForObject("SELECT contact_details FROM farmer WHERE farmer_id = ?", String.class,
				farmer);
		assertThat(twice).isNotEqualTo(once);
		assertThat(PiiFixtures.reveal(farmer, twice)).isEqualTo(once);
	}
}
