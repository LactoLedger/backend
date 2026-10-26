package lk.lactoledger.db;

import lk.lactoledger.common.security.AesGcmPiiProtector;
import lk.lactoledger.common.security.HmacMobileNumberIndex;
import lk.lactoledger.common.security.MobileNumberIndex;
import lk.lactoledger.common.security.PiiProperties;
import lk.lactoledger.common.security.PiiProtector;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The one place where tests create the stored form of a mobile number (ADR-0015 D1): the ciphertext for
 * {@code farmer.mobile_number} and {@code sms_receipt.farmer_mobile_number}, and the hash for
 * {@code farmer.mobile_number_hash}. The keys are fake and equal the ones in {@link FakeApplicationEnvironment}, so a
 * row built here can be read by the application context and the other way round.
 */
public final class PiiFixtures {

	/** Fake test key (base64 of 32 ASCII bytes). Never a real key. */
	public static final String ENCRYPTION_KEY = "MDEyMzQ1Njc4OUFCQ0RFRkdISUpLTE1OT1BRUlNUVVY=";
	/** Fake test key, different from {@link #ENCRYPTION_KEY}. Never a real key. */
	public static final String BLIND_INDEX_KEY = "VlVUU1JRUE9OTUxLSklIR0ZFRENCQTk4NzY1NDMyMTA=";

	private static final PiiProperties PROPERTIES = new PiiProperties(ENCRYPTION_KEY, BLIND_INDEX_KEY);
	private static final PiiProtector PROTECTOR = new AesGcmPiiProtector(PROPERTIES);
	private static final MobileNumberIndex INDEX = new HmacMobileNumberIndex(PROPERTIES);

	private PiiFixtures() {
	}

	public static PiiProperties properties() {
		return PROPERTIES;
	}

	public static PiiProtector protector() {
		return PROTECTOR;
	}

	public static MobileNumberIndex index() {
		return INDEX;
	}

	/** The value stored in {@code mobile_number} / {@code farmer_mobile_number} for this Farmer. */
	public static String cipher(String farmerId, String mobileNumber) {
		return PROTECTOR.protect(farmerId, mobileNumber);
	}

	/** The value stored in {@code mobile_number_hash}. */
	public static String hash(String mobileNumber) {
		return INDEX.hash(mobileNumber);
	}

	/** The plaintext behind a stored value. */
	public static String reveal(String farmerId, String stored) {
		return PROTECTOR.reveal(farmerId, stored);
	}

	/** The plaintext mobile number of a Farmer row, read through the real columns. */
	public static String mobileOf(JdbcTemplate jdbc, String farmerId) {
		return reveal(farmerId,
				jdbc.queryForObject("SELECT mobile_number FROM farmer WHERE farmer_id = ?", String.class, farmerId));
	}

	/** The id of the Farmer whose number is this one (through the hash), or null. */
	public static String farmerIdOf(JdbcTemplate jdbc, String mobileNumber) {
		return jdbc.query("SELECT farmer_id FROM farmer WHERE mobile_number_hash = ?",
				(rs, n) -> rs.getString(1), hash(mobileNumber)).stream().findFirst().orElse(null);
	}

	/** The ciphertext to store as the SMS Receipt number of this Intake (the Farmer id is reached through the Intake). */
	public static String receiptCipher(JdbcTemplate jdbc, String intakeId, String mobileNumber) {
		String farmerId = jdbc.queryForObject("SELECT farmer_id FROM milk_intake_record WHERE intake_id = ?",
				String.class, intakeId);
		return cipher(farmerId, mobileNumber);
	}
}
