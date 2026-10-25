package lk.lactoledger.farmer;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.AggregateScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.CallerScope.FarmerScope;
import lk.lactoledger.auth.PhoneType;
import lk.lactoledger.common.Page;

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

	private static final String LIST_SELECT = "SELECT farmer_id, mobile_number, phone_type, "
			+ "consent_signature_captured, consent_timestamp, bank_account_number IS NOT NULL AS bank_on_file, "
			+ "created_at FROM farmer WHERE collection_center_id = :scopeId";
	private static final String LIST_COUNT = "SELECT COUNT(*) FROM farmer WHERE collection_center_id = :scopeId";
	/** Prefix match: the bound value is the escaped prefix plus '%'; the backslash is the escape character. */
	private static final String SEARCH_PREFIX = " AND mobile_number LIKE :prefix ESCAPE '\\\\'";
	private static final String PAGING = " LIMIT :limit OFFSET :offset";
	private static final String DETAIL = "SELECT farmer_id, collection_center_id, mobile_number, phone_type, "
			+ "contact_details, consent_signature_captured, consent_timestamp, bank_name, "
			+ "bank_account_holder_name, bank_account_number IS NOT NULL AS bank_on_file FROM farmer "
			+ "WHERE farmer_id = :farmerId AND collection_center_id = :scopeId";
	/** The Farmer Portal profile (ADR-0014 D4): exactly these columns, no ids, bank, balance or credential. */
	private static final String PROFILE = "SELECT mobile_number, phone_type, contact_details, "
			+ "consent_signature_captured, consent_timestamp FROM farmer WHERE farmer_id = :scopeId";
	private static final String UPDATE_CONTACT_DETAILS = "UPDATE farmer SET contact_details = :contactDetails "
			+ "WHERE farmer_id = :farmerId AND collection_center_id = :scopeId";

	private static final RowMapper<FarmerListItem> LIST_ROW = (rs, n) -> new FarmerListItem(rs.getString("farmer_id"),
			rs.getString("mobile_number"), PhoneType.valueOf(rs.getString("phone_type")),
			rs.getBoolean("consent_signature_captured") && rs.getObject("consent_timestamp") != null,
			rs.getBoolean("bank_on_file"), rs.getObject("created_at", LocalDateTime.class));
	private static final RowMapper<FarmerDetail> DETAIL_ROW = (rs, n) -> {
		PhoneType phoneType = PhoneType.valueOf(rs.getString("phone_type"));
		LocalDateTime consentTimestamp = rs.getObject("consent_timestamp", LocalDateTime.class);
		boolean consent = rs.getBoolean("consent_signature_captured");
		return new FarmerDetail(rs.getString("farmer_id"), rs.getString("collection_center_id"),
				rs.getString("mobile_number"), phoneType, rs.getString("contact_details"), consent, consentTimestamp,
				consent && consentTimestamp != null, rs.getString("bank_name"),
				rs.getString("bank_account_holder_name"), rs.getBoolean("bank_on_file"),
				phoneType == PhoneType.SMARTPHONE);
	};

	private static final RowMapper<FarmerProfile> PROFILE_ROW = (rs, n) -> new FarmerProfile(
			rs.getString("mobile_number"), PhoneType.valueOf(rs.getString("phone_type")),
			rs.getString("contact_details"), rs.getBoolean("consent_signature_captured"),
			rs.getObject("consent_timestamp", LocalDateTime.class));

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

	/**
	 * One page of the caller's own center's Farmers. {@code search} is an optional, already validated prefix of the
	 * mobile number (null for none); sort and order choose fixed SQL, never text from the caller.
	 *
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public Page<FarmerListItem> findPage(CallerScope scope, String search, FarmerSortField sort, SortDirection order,
			int page, int limit) {
		String centerId = centerId(scope);
		boolean searching = search != null && !search.isEmpty();
		String filter = searching ? SEARCH_PREFIX : "";
		JdbcClient.StatementSpec rows = jdbc.sql(LIST_SELECT + filter + orderBy(sort, order) + PAGING)
				.param("scopeId", centerId).param("limit", limit).param("offset", (long) (page - 1) * limit);
		JdbcClient.StatementSpec count = jdbc.sql(LIST_COUNT + filter).param("scopeId", centerId);
		if (searching) {
			String prefix = escapeLike(search) + "%";
			rows = rows.param("prefix", prefix);
			count = count.param("prefix", prefix);
		}
		List<FarmerListItem> items = rows.query(LIST_ROW).list();
		long total = count.query(Long.class).single();
		return new Page<>(items, total, page, limit);
	}

	/**
	 * The detail view of a Farmer of the caller's center. Reads only whether bank details exist, never the account
	 * number, and never the ledger balance or the Portal credential column.
	 *
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public Optional<FarmerDetail> findDetail(CallerScope scope, String farmerId) {
		return jdbc.sql(DETAIL).param("farmerId", farmerId).param("scopeId", centerId(scope)).query(DETAIL_ROW)
				.optional();
	}

	/**
	 * The calling Farmer's own profile. Empty when the Farmer no longer exists.
	 *
	 * @throws AccessDeniedException when the scope is not a FarmerScope
	 */
	public Optional<FarmerProfile> findProfile(CallerScope scope) {
		if (scope instanceof FarmerScope farmer) {
			return jdbc.sql(PROFILE).param("scopeId", farmer.farmerId()).query(PROFILE_ROW).optional();
		}
		throw new AccessDeniedException("The profile is for a Farmer only");
	}

	/** Changes contact_details and nothing else. @return rows matched (see updateBankDetails) */
	public int updateContactDetails(CallerScope scope, String farmerId, String contactDetails) {
		return jdbc.sql(UPDATE_CONTACT_DETAILS).param("contactDetails", contactDetails).param("farmerId", farmerId)
				.param("scopeId", centerId(scope)).update();
	}

	/** Escapes the LIKE wildcards and the escape character, so a prefix only ever matches itself. */
	static String escapeLike(String prefix) {
		return prefix.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

	private static String orderBy(FarmerSortField sort, SortDirection order) {
		return switch (sort) {
			case MOBILE_NUMBER -> order == SortDirection.ASC ? " ORDER BY mobile_number ASC, farmer_id ASC"
					: " ORDER BY mobile_number DESC, farmer_id ASC";
			case CREATED_AT -> order == SortDirection.ASC ? " ORDER BY created_at ASC, farmer_id ASC"
					: " ORDER BY created_at DESC, farmer_id ASC";
		};
	}

	private static String centerId(CallerScope scope) {
		if (scope instanceof CenterScope center) {
			return center.collectionCenterId();
		}
		throw new AccessDeniedException("Only a Collection Center caller may change Farmers");
	}
}
