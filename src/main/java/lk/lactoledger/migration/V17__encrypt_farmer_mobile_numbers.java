package lk.lactoledger.migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import lk.lactoledger.common.security.MobileNumberIndex;
import lk.lactoledger.common.security.PiiProtector;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.stereotype.Component;

/**
 * V17: the data step of ADR-0015 D1 (ADR-0015 D9, ASSUMPTION). Encrypts every plaintext {@code farmer.mobile_number}
 * and fills {@code farmer.mobile_number_hash}, then encrypts every plaintext {@code sms_receipt.farmer_mobile_number}.
 * <p>
 * This is the one Java migration of the project, a recorded exception to the SQL-first rule of ADR-0001: the keys live
 * in the application, so SQL cannot do it. It is registered as a Spring bean, because Spring Boot's Flyway
 * configuration passes every {@code JavaMigration} bean to Flyway, and it uses the same {@link PiiProtector} and
 * {@link MobileNumberIndex} as the application, so it imports no {@code javax.crypto}. It lives outside
 * {@code db/migration} so that Flyway's classpath scan does not also instantiate it without its dependencies.
 * <p>
 * Idempotent: only rows with a NULL hash whose number does not start with {@code v1:} are touched, and receipts whose
 * number does not start with {@code v1:}. Pass 1 computes every hash and stops on a collision (two legacy numbers that
 * normalise to the same value, or one equal to an existing hash) BEFORE writing anything; the error lists Farmer ids
 * only. Pass 2 writes. No number, hash or ciphertext is ever logged or put in a message.
 * <p>
 * Rollback (manual, never executed by Flyway): back up the database first. The reverse is decrypt-and-restore with
 * the same two keys: reveal each {@code mobile_number} and each {@code farmer_mobile_number} and write the plaintext
 * back, then clear {@code mobile_number_hash}. Without the keys there is no way back. The pilot database is empty
 * (ADR-0001), so the risk is mainly in developer databases.
 */
@Component
public class V17__encrypt_farmer_mobile_numbers extends BaseJavaMigration {

	private final PiiProtector pii;
	private final MobileNumberIndex index;

	public V17__encrypt_farmer_mobile_numbers(PiiProtector pii, MobileNumberIndex index) {
		this.pii = pii;
		this.index = index;
	}

	@Override
	public void migrate(Context context) throws Exception {
		backfill(context.getConnection());
	}

	/** The whole backfill on one connection; public so a test can run it against a V16 schema. */
	public void backfill(Connection connection) throws SQLException {
		backfillFarmers(connection);
		backfillSmsReceipts(connection);
	}

	private void backfillFarmers(Connection connection) throws SQLException {
		Map<String, String> plaintextById = readLegacyFarmers(connection);
		// Pass 1: every hash, and the collision check, before anything is written.
		Map<String, String> hashById = hashAll(plaintextById);
		Map<String, List<String>> idsByHash = idsByHash(hashById);
		TreeSet<String> colliding = new TreeSet<>(duplicatesAmongRows(idsByHash));
		colliding.addAll(clashesWithExisting(idsByHash, readExistingHashes(connection)));
		if (!colliding.isEmpty()) {
			throw new IllegalStateException("Mobile numbers of these Farmer ids collide after normalisation; nothing was "
					+ "changed. Fix them by hand and run the migration again: " + colliding);
		}
		// Pass 2: write.
		writeFarmers(connection, plaintextById, hashById);
	}

	private Map<String, String> readLegacyFarmers(Connection connection) throws SQLException {
		Map<String, String> plaintextById = new LinkedHashMap<>();
		try (PreparedStatement select = connection.prepareStatement("SELECT farmer_id, mobile_number FROM farmer "
				+ "WHERE mobile_number_hash IS NULL AND mobile_number NOT LIKE 'v1:%'");
				ResultSet rows = select.executeQuery()) {
			while (rows.next()) {
				plaintextById.put(rows.getString(1), rows.getString(2));
			}
		}
		return plaintextById;
	}

	/** Hash to the Farmer id that already holds it. */
	private Map<String, String> readExistingHashes(Connection connection) throws SQLException {
		Map<String, String> farmerIdByHash = new HashMap<>();
		try (PreparedStatement select = connection.prepareStatement("SELECT farmer_id, mobile_number_hash FROM farmer "
				+ "WHERE mobile_number_hash IS NOT NULL"); ResultSet rows = select.executeQuery()) {
			while (rows.next()) {
				farmerIdByHash.put(rows.getString(2), rows.getString(1));
			}
		}
		return farmerIdByHash;
	}

	private Map<String, String> hashAll(Map<String, String> plaintextById) {
		Map<String, String> hashById = new LinkedHashMap<>();
		plaintextById.forEach((id, number) -> hashById.put(id, index.hash(number)));
		return hashById;
	}

	private static Map<String, List<String>> idsByHash(Map<String, String> hashById) {
		Map<String, List<String>> idsByHash = new HashMap<>();
		hashById.forEach((id, hash) -> idsByHash.computeIfAbsent(hash, h -> new ArrayList<>()).add(id));
		return idsByHash;
	}

	/** Farmer ids among the legacy rows that share a hash with another legacy row. */
	private static Set<String> duplicatesAmongRows(Map<String, List<String>> idsByHash) {
		Set<String> duplicates = new TreeSet<>();
		for (List<String> ids : idsByHash.values()) {
			if (ids.size() > 1) {
				duplicates.addAll(ids);
			}
		}
		return duplicates;
	}

	/** Farmer ids (legacy and existing) whose hash is already held by another Farmer. */
	private static Set<String> clashesWithExisting(Map<String, List<String>> idsByHash,
			Map<String, String> existingFarmerIdByHash) {
		Set<String> clashes = new TreeSet<>();
		for (Map.Entry<String, String> existing : existingFarmerIdByHash.entrySet()) {
			List<String> legacyIds = idsByHash.get(existing.getKey());
			if (legacyIds != null) {
				clashes.add(existing.getValue());
				clashes.addAll(legacyIds);
			}
		}
		return clashes;
	}

	private void writeFarmers(Connection connection, Map<String, String> plaintextById, Map<String, String> hashById)
			throws SQLException {
		try (PreparedStatement update = connection.prepareStatement("UPDATE farmer SET mobile_number = ?, "
				+ "mobile_number_hash = ? WHERE farmer_id = ?")) {
			for (Map.Entry<String, String> entry : plaintextById.entrySet()) {
				update.setString(1, pii.protect(entry.getKey(), entry.getValue()));
				update.setString(2, hashById.get(entry.getKey()));
				update.setString(3, entry.getKey());
				update.addBatch();
			}
			update.executeBatch();
		}
	}

	private void backfillSmsReceipts(Connection connection) throws SQLException {
		// The Farmer id (the associated data) is reached through the Milk Intake Record.
		Map<String, String[]> byReceipt = new LinkedHashMap<>();
		try (PreparedStatement select = connection.prepareStatement("SELECT r.sms_receipt_id, m.farmer_id, "
				+ "r.farmer_mobile_number FROM sms_receipt r JOIN milk_intake_record m ON m.intake_id = r.intake_id "
				+ "WHERE r.farmer_mobile_number NOT LIKE 'v1:%'"); ResultSet rows = select.executeQuery()) {
			while (rows.next()) {
				byReceipt.put(rows.getString(1), new String[] { rows.getString(2), rows.getString(3) });
			}
		}
		writeSmsReceipts(connection, byReceipt);
	}

	private void writeSmsReceipts(Connection connection, Map<String, String[]> farmerAndNumberByReceipt)
			throws SQLException {
		try (PreparedStatement update = connection
				.prepareStatement("UPDATE sms_receipt SET farmer_mobile_number = ? WHERE sms_receipt_id = ?")) {
			for (Map.Entry<String, String[]> entry : farmerAndNumberByReceipt.entrySet()) {
				update.setString(1, pii.protect(entry.getValue()[0], entry.getValue()[1]));
				update.setString(2, entry.getKey());
				update.addBatch();
			}
			update.executeBatch();
		}
	}
}
