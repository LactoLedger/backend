package lk.lactoledger.farmer;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.auth.PhoneType;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

/**
 * Access to Farmers (SRS Appendix B.1). The CallerScope decides the SQL (ADR-0005, G3). The SQL strings are fixed
 * constants; only values are bound, by name. Nothing here reads or writes ledger_balance (Invariant 3: only the Ledger
 * module writes it, and the database default applies on insert), the bank columns or the Farmer Portal credential column.
 */
@Repository
public class FarmerRepository {

	private static final String COLUMNS = "farmer_id, collection_center_id, mobile_number, phone_type, "
			+ "consent_signature_captured, consent_timestamp";

	private static final String INSERT = "INSERT INTO farmer (farmer_id, collection_center_id, mobile_number, "
			+ "phone_type, contact_details) VALUES (:farmerId, :scopeId, :mobileNumber, :phoneType, :contactDetails)";
	private static final String FIND_BY_CENTER = "SELECT " + COLUMNS
			+ " FROM farmer WHERE farmer_id = :farmerId AND collection_center_id = :scopeId";
	private static final String FIND_BY_FARMER = "SELECT " + COLUMNS
			+ " FROM farmer WHERE farmer_id = :farmerId AND farmer_id = :scopeId";
	/** First writer wins (ADR-0006 D6): the WHERE clause makes a second capture change nothing. */
	private static final String CAPTURE_CONSENT = "UPDATE farmer SET consent_signature_captured = TRUE, "
			+ "consent_timestamp = :now WHERE farmer_id = :farmerId AND collection_center_id = :scopeId "
			+ "AND consent_signature_captured = FALSE";
	/** All three bank columns in one statement, so a replacement is atomic. */
	private static final String UPDATE_BANK_DETAILS = "UPDATE farmer SET bank_name = :bankName, "
			+ "bank_account_number = :accountNumber, bank_account_holder_name = :holderName "
			+ "WHERE farmer_id = :farmerId AND collection_center_id = :scopeId";
	/** Only whether a value exists: the ciphertext itself is never loaded. */
	private static final String BANK_ELIGIBILITY = "SELECT bank_account_number IS NOT NULL AS bank_on_file FROM farmer "
			+ "WHERE farmer_id = :farmerId AND ";
	private static final String UPDATE_PHONE_TYPE = "UPDATE farmer SET phone_type = :phoneType "
			+ "WHERE farmer_id = :farmerId AND collection_center_id = :scopeId";

	private static final RowMapper<Farmer> ROW = (rs, n) -> new Farmer(rs.getString("farmer_id"),
			rs.getString("collection_center_id"), rs.getString("mobile_number"),
			PhoneType.valueOf(rs.getString("phone_type")), rs.getBoolean("consent_signature_captured"),
			rs.getObject("consent_timestamp", LocalDateTime.class));

	private final JdbcClient jdbc;

	public FarmerRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Registers a Farmer at the caller's own Collection Center with consent not yet captured.
	 *
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 * @throws DuplicateMobileNumberException when the mobile number is already registered
	 */
	public Farmer insert(CallerScope scope, NewFarmer farmer) {
		String centerId = centerId(scope);
		String farmerId = UUID.randomUUID().toString();
		try {
			jdbc.sql(INSERT).param("farmerId", farmerId).param("scopeId", centerId)
					.param("mobileNumber", farmer.mobileNumber()).param("phoneType", farmer.phoneType().name())
					.param("contactDetails", farmer.contactDetails()).update();
		}
		catch (DuplicateKeyException duplicate) {
			// 409 discloses that the number exists, possibly at another center; accepted, ADR-0006 D7.
			throw new DuplicateMobileNumberException();
		}
		return new Farmer(farmerId, centerId, farmer.mobileNumber(), farmer.phoneType(), false, null);
	}

	/** Empty when the Farmer does not exist or is outside the scope; the two cases are indistinguishable. */
	public Optional<Farmer> findById(CallerScope scope, String farmerId) {
		return switch (scope) {
			case CenterScope center -> jdbc.sql(FIND_BY_CENTER).param("farmerId", farmerId)
					.param("scopeId", center.collectionCenterId()).query(ROW).optional();
			case FarmerScope farmer -> jdbc.sql(FIND_BY_FARMER).param("farmerId", farmerId)
					.param("scopeId", farmer.farmerId()).query(ROW).optional();
			case AggregateScope aggregate -> throw new AccessDeniedException(
					"Aggregator Management has no access to individual records");
		};
	}

	/**
	 * @return the number of rows changed: 1 for the first capture, 0 when already captured, missing or out of scope
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public int markConsentCaptured(CallerScope scope, String farmerId, LocalDateTime now) {
		return jdbc.sql(CAPTURE_CONSENT).param("now", now).param("farmerId", farmerId)
				.param("scopeId", centerId(scope)).update();
	}

	/**
	 * Replaces the bank details of a Farmer of the caller's center. With Connector/J's default
	 * (useAffectedRows=false) the count is rows MATCHED, so 0 means missing or out of scope, never "same values".
	 *
	 * @param protectedAccountNumber the output of BankAccountProtector.protect, never the plaintext
	 * @return the number of rows matched
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public int updateBankDetails(CallerScope scope, String farmerId, String bankName, String protectedAccountNumber,
			String holderName) {
		// TBD-16: plaintext length/format validation and key rotation are open; ADR-0006 D3
		return jdbc.sql(UPDATE_BANK_DETAILS).param("bankName", bankName).param("accountNumber", protectedAccountNumber)
				.param("holderName", holderName).param("farmerId", farmerId).param("scopeId", centerId(scope)).update();
	}

	/** Empty when the Farmer does not exist or is outside the scope; true when bank details are on file. */
	public Optional<Boolean> findBankEligibility(CallerScope scope, String farmerId) {
		return switch (scope) {
			case CenterScope center -> jdbc.sql(BANK_ELIGIBILITY + "collection_center_id = :scopeId")
					.param("farmerId", farmerId).param("scopeId", center.collectionCenterId())
					.query((rs, n) -> rs.getBoolean("bank_on_file")).optional();
			case FarmerScope farmer -> jdbc.sql(BANK_ELIGIBILITY + "farmer_id = :scopeId")
					.param("farmerId", farmerId).param("scopeId", farmer.farmerId())
					.query((rs, n) -> rs.getBoolean("bank_on_file")).optional();
			case AggregateScope aggregate -> throw new AccessDeniedException(
					"Aggregator Management has no access to individual records");
		};
	}

	/** Changes phone_type and nothing else. @return rows matched (see updateBankDetails) */
	public int updatePhoneType(CallerScope scope, String farmerId, PhoneType phoneType) {
		return jdbc.sql(UPDATE_PHONE_TYPE).param("phoneType", phoneType.name()).param("farmerId", farmerId)
				.param("scopeId", centerId(scope)).update();
	}

	private static String centerId(CallerScope scope) {
		if (scope instanceof CenterScope center) {
			return center.collectionCenterId();
		}
		throw new AccessDeniedException("Only a Collection Center caller may change Farmers");
	}
}
