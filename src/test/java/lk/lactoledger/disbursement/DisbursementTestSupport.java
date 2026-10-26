package lk.lactoledger.disbursement;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import lk.lactoledger.auth.AuthenticatedPrincipal;
import lk.lactoledger.auth.Role;
import lk.lactoledger.common.security.JwtAuthentication;
import lk.lactoledger.db.DbFixtures;
import lk.lactoledger.db.PiiFixtures;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Test-only helpers for the committed-data Disbursement integration tests: a Collection Center Admin (a real staff row, so
 * the initiating_staff_id foreign key holds, and a security context per thread), Farmers, INITIATED Disbursements,
 * counts, the stored-file listing and cleanup, because these tests commit real transactions and the shared container
 * must stay empty for the schema tests. Fake values only.
 */
public final class DisbursementTestSupport {

	public static final String PDF_TEXT = "%PDF-1.4 fake proof body 0123456789";

	private final JdbcTemplate jdbc;
	private final DbFixtures db;
	private final List<String> centers = new ArrayList<>();
	private final List<String> farmers = new ArrayList<>();
	private final List<String> staff = new ArrayList<>();

	public DisbursementTestSupport(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
		this.db = new DbFixtures(jdbc);
	}

	public String center() {
		String id = db.center();
		centers.add(id);
		return id;
	}

	/** An Admin staff row; the hash may be a real BCrypt hash when the test logs in. */
	public String admin(String centerId, String passwordHash) {
		String id = db.staffWithLogin(centerId, "admin-" + UUID.randomUUID().toString().substring(0, 12), "ADMIN",
				passwordHash);
		staff.add(id);
		return id;
	}

	/** A Staff (not Admin) row, for the 403 case. */
	public String staffMember(String centerId, String passwordHash) {
		String id = db.staffWithLogin(centerId, "staff-" + UUID.randomUUID().toString().substring(0, 12), "STAFF",
				passwordHash);
		staff.add(id);
		return id;
	}

	public String username(String staffId) {
		return jdbc.queryForObject("SELECT username FROM collection_center_staff WHERE staff_id = ?", String.class,
				staffId);
	}

	public String farmer(String centerId, String balance, boolean bankDetails) {
		String id = db.farmerWithBalance(centerId, balance);
		farmers.add(id);
		if (bankDetails) {
			jdbc.update("UPDATE farmer SET bank_name = ?, bank_account_number = 'v1:fake', "
					+ "bank_account_holder_name = ? WHERE farmer_id = ?", PiiFixtures.cipher(id, "Test Bank"),
					PiiFixtures.cipher(id, "Test Holder"), id);
		}
		return id;
	}

	/** A Farmer whose balance is backed by one INTAKE_INCREASE entry, so the Ledger audit can say consistent. */
	public String farmerBackedByLedger(String centerId, String balance, boolean bankDetails) {
		String id = farmer(centerId, balance, bankDetails);
		String intake = db.intake(id, centerId);
		db.ledger(id, "INTAKE_INCREASE", balance, balance, intake, null);
		return id;
	}

	/** An INITIATED Disbursement inserted by SQL (the creation path is covered by DisbursementIntegrationTest). */
	public String initiated(String farmerId, String staffId, String amount, String method) {
		return db.disbursement(farmerId, staffId, amount, "INITIATED", method, null);
	}

	/** Acts as this Admin in the current thread; call it in EACH worker thread. */
	public static void actAsAdmin(String staffId, String centerId) {
		SecurityContextHolder.getContext().setAuthentication(new JwtAuthentication(
				new AuthenticatedPrincipal(staffId, Role.COLLECTION_CENTER_ADMIN, centerId, null)));
	}

	public static void clearSecurity() {
		SecurityContextHolder.clearContext();
	}

	public BigDecimal balance(String farmerId) {
		return jdbc.queryForObject("SELECT ledger_balance FROM farmer WHERE farmer_id = ?", BigDecimal.class,
				farmerId);
	}

	public int entryCount(String farmerId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entry WHERE farmer_id = ?", Integer.class, farmerId);
	}

	/** Applies an unrelated Intake increase through the Ledger module, in the caller's security context. */
	public void applyIntake(org.springframework.transaction.support.TransactionOperations tx,
			lk.lactoledger.ledger.LedgerService ledger, String centerId, String farmerId, String amount) {
		String intake = db.intake(farmerId, centerId);
		tx.executeWithoutResult(status -> {
			var locked = ledger.lockLedger(new lk.lactoledger.auth.CallerScope.CenterScope(centerId), farmerId);
			ledger.applyIntakeIncrease(locked, intake, new BigDecimal(amount));
		});
	}

	public int disbursementCount(String farmerId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM disbursement WHERE farmer_id = ?", Integer.class, farmerId);
	}

	public String status(String disbursementId) {
		return jdbc.queryForObject("SELECT status FROM disbursement WHERE disbursement_id = ?", String.class,
				disbursementId);
	}

	public String fileRef(String disbursementId) {
		return jdbc.queryForObject("SELECT proof_of_payment_file_ref FROM disbursement WHERE disbursement_id = ?",
				String.class, disbursementId);
	}

	/** The names of the files currently in the storage directory. */
	public static Set<String> storedFiles(Path dir) {
		try (Stream<Path> files = Files.list(dir)) {
			return files.map(f -> f.getFileName().toString()).collect(Collectors.toSet());
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Files that appeared since the snapshot. */
	public static Set<String> newFiles(Path dir, Set<String> before) {
		Set<String> now = storedFiles(dir);
		now.removeAll(before);
		return now;
	}

	public void cleanUp() {
		for (String farmer : farmers) {
			jdbc.update("DELETE FROM ledger_entry WHERE farmer_id = ?", farmer);
			// Reversal rows first: they reference their originals through a self-referencing foreign key.
			jdbc.update("DELETE FROM disbursement WHERE farmer_id = ? AND reversal_of_disbursement_id IS NOT NULL", farmer);
			jdbc.update("DELETE FROM disbursement WHERE farmer_id = ?", farmer);
			jdbc.update("DELETE FROM milk_intake_record WHERE farmer_id = ?", farmer);
			jdbc.update("DELETE FROM farmer WHERE farmer_id = ?", farmer);
		}
		staff.forEach(s -> jdbc.update("DELETE FROM collection_center_staff WHERE staff_id = ?", s));
		centers.forEach(c -> jdbc.update("DELETE FROM collection_center WHERE collection_center_id = ?", c));
		farmers.clear();
		staff.clear();
		centers.clear();
		clearSecurity();
	}
}
