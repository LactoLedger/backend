package lk.lactoledger.notification;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import lk.lactoledger.common.security.PiiProtector;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Persistence of SMS Receipts (SRS Appendix B.7, Invariant 3). Fixed SQL, named parameters (ADR-0006 D4).
 * <p>
 * Package-private on purpose. It runs on an async thread with no caller, so it cannot take a CallerScope. Being
 * package-private means nothing outside lk.lactoledger.notification can call it, which the compiler enforces.
 * ADR-0005 G3 targets caller-facing methods, so this class is not added to the exempt sets of
 * DataLayerAuthorizationArchTest (ADR-0009 will record it).
 */
@Repository
class SmsReceiptRepository {

	private static final String EXISTS = "SELECT COUNT(*) FROM sms_receipt WHERE intake_id = :intakeId";
	private static final String INSERT = "INSERT INTO sms_receipt (sms_receipt_id, intake_id, farmer_mobile_number, "
			+ "volume_liters, lr_clr, fat_percent, snf_percent, accumulated_ledger_balance, delivery_timestamp) "
			+ "VALUES (:id, :intakeId, :mobile, :volume, :lr, :fat, :snf, :balance, :deliveredAt)";

	private final JdbcClient jdbc;
	private final Clock clock;
	private final PiiProtector pii;

	SmsReceiptRepository(JdbcClient jdbc, Clock clock, PiiProtector pii) {
		this.jdbc = jdbc;
		this.clock = clock;
		this.pii = pii;
	}

	boolean existsForIntake(String intakeId) {
		return jdbc.sql(EXISTS).param("intakeId", intakeId).query(Integer.class).single() > 0;
	}

	/**
	 * The number is stored as ciphertext bound to the Farmer id (ADR-0015 D1). Nothing reads the column back: the SMS
	 * itself is addressed from the event.
	 * <p>
	 * False when a receipt already exists for the Intake (idx_sms_receipt_intake, Invariant 3); true otherwise.
	 */
	boolean insert(SmsReceiptRow row) {
		try {
			jdbc.sql(INSERT).param("id", UUID.randomUUID().toString()).param("intakeId", row.intakeId())
					.param("mobile", pii.protect(row.farmerId(), row.mobileNumber())).param("volume", row.volumeLiters()).param("lr", row.lr())
					.param("fat", row.fatPercent()).param("snf", row.snf()).param("balance", row.accumulatedBalance())
					.param("deliveredAt", LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)).update();
			return true;
		}
		catch (DuplicateKeyException e) {
			return false;
		}
	}
}
