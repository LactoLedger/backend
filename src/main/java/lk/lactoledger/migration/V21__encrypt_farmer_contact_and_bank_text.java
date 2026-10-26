package lk.lactoledger.migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import lk.lactoledger.common.security.PiiProtector;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.stereotype.Component;

/**
 * V21: the data step of ADR-0015 D19 (ASSUMPTION). Encrypts {@code farmer.contact_details}, {@code farmer.bank_name}
 * and {@code farmer.bank_account_holder_name} with the {@link PiiProtector}, the Farmer id as associated data. A NULL
 * stays NULL. The bank account number column is not touched: it stays under the bank key.
 * <p>
 * Registered as a Spring bean in the same way as the V17 data step, so it imports no
 * {@code javax.crypto}, and it lives outside {@code db/migration} for the same reason.
 * <p>
 * NOT idempotent on purpose (ADR-0015 D21): it encrypts EVERY non-NULL value, with no "already encrypted" test on the
 * text, because free text can legitimately start with {@code v1:}. Safety comes from Flyway: it runs the migration once,
 * in one transaction, so a failure part-way rolls every row back and the migration stays unapplied. Rows are written in
 * batches; no value, ciphertext or Farmer id is ever logged or put in a message.
 * <p>
 * Rollback (manual, never executed by Flyway): back up the database first. The reverse is decrypt-and-restore with the
 * same {@code PII_ENCRYPTION_KEY}: reveal each of the three columns per Farmer and write the plaintext back, then the
 * reverse of V20. Without the key there is no way back. The pilot database is empty (ADR-0001), so the risk is mainly in
 * developer databases.
 */
@Component
public class V21__encrypt_farmer_contact_and_bank_text extends BaseJavaMigration {

	static final int BATCH_SIZE = 500;

	private final PiiProtector pii;

	public V21__encrypt_farmer_contact_and_bank_text(PiiProtector pii) {
		this.pii = pii;
	}

	@Override
	public void migrate(Context context) throws Exception {
		backfill(context.getConnection());
	}

	/** The whole backfill on one connection; public so a test can run it against a V20 schema. */
	public void backfill(Connection connection) throws SQLException {
		List<String[]> rows = new ArrayList<>();
		try (PreparedStatement select = connection.prepareStatement("SELECT farmer_id, contact_details, bank_name, "
				+ "bank_account_holder_name FROM farmer WHERE contact_details IS NOT NULL OR bank_name IS NOT NULL "
				+ "OR bank_account_holder_name IS NOT NULL"); ResultSet result = select.executeQuery()) {
			while (result.next()) {
				rows.add(new String[] { result.getString(1), result.getString(2), result.getString(3),
						result.getString(4) });
			}
		}
		try (PreparedStatement update = connection.prepareStatement("UPDATE farmer SET contact_details = ?, "
				+ "bank_name = ?, bank_account_holder_name = ? WHERE farmer_id = ?")) {
			int pending = 0;
			for (String[] row : rows) {
				update.setString(1, protect(row[0], row[1]));
				update.setString(2, protect(row[0], row[2]));
				update.setString(3, protect(row[0], row[3]));
				update.setString(4, row[0]);
				update.addBatch();
				if (++pending == BATCH_SIZE) {
					update.executeBatch();
					pending = 0;
				}
			}
			if (pending > 0) {
				update.executeBatch();
			}
		}
	}

	private String protect(String farmerId, String plaintext) {
		return plaintext == null ? null : pii.protect(farmerId, plaintext);
	}
}
