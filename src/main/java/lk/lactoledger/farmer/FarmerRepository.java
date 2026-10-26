package lk.lactoledger.farmer;

import java.sql.ResultSet;
import java.sql.SQLException;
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
import lk.lactoledger.common.security.MobileNumberIndex;
import lk.lactoledger.common.security.PiiProtector;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

/**
 * Access to Farmers (SRS Appendix B.1). The CallerScope decides the SQL (ADR-0005, G3). The SQL strings are fixed
 * constants; only values are bound, by name. Nothing here reads or writes ledger_balance (Invariant 3: only the Ledger
 * module writes it, and the database default applies on insert), the bank account number column or the Farmer Portal
 * credential column; the bank account number comes in already protected through {@code updateBankDetails} and is read
 * back only by {@link FarmerExportReader}.
 * <p>
 * The mobile number is stored as ciphertext bound to the Farmer id, next to a keyed hash that carries the unique index
 * (ADR-0015 D1, REQ-FUNC-PDPA.4). Every read decrypts it here, so records, services, events and responses still carry
 * the plaintext number. Search is an exact match on the hash; there is no prefix search and no sort by mobile number.
 * <p>
 * {@code contact_details}, {@code bank_name} and {@code bank_account_holder_name} are stored the same way (ADR-0015
 * D19): protected on insert and update, revealed on every read, NULL staying NULL. The bank account number stays under
 * the bank key and is not handled here.
 */
@Repository
public class FarmerRepository {

	private static final String COLUMNS = "farmer_id, collection_center_id, mobile_number, phone_type, "
			+ "consent_signature_captured, consent_timestamp, erased_at";

	private static final String INSERT = "INSERT INTO farmer (farmer_id, collection_center_id, mobile_number, "
			+ "mobile_number_hash, phone_type, contact_details) "
			+ "VALUES (:farmerId, :scopeId, :mobileNumber, :mobileNumberHash, :phoneType, :contactDetails)";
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
	/** Exact match on the blind index of the normalised number (ADR-0015 D1); at most one Farmer can match. */
	private static final String SEARCH_EXACT = " AND mobile_number_hash = :mobileNumberHash";
	private static final String PAGING = " LIMIT :limit OFFSET :offset";
	private static final String DETAIL = "SELECT farmer_id, collection_center_id, mobile_number, phone_type, "
			+ "contact_details, consent_signature_captured, consent_timestamp, bank_name, "
			+ "bank_account_holder_name, bank_account_number IS NOT NULL AS bank_on_file FROM farmer "
			+ "WHERE farmer_id = :farmerId AND collection_center_id = :scopeId";
	/** The Farmer Portal profile (ADR-0014 D4): exactly these columns, no ids, bank, balance or credential. */
	private static final String PROFILE = "SELECT farmer_id, mobile_number, phone_type, contact_details, "
			+ "consent_signature_captured, consent_timestamp FROM farmer WHERE farmer_id = :scopeId";
	/** Locking read for a Data Subject request: serialises two creates for the same Farmer (ADR-0015 D5). */
	private static final String LOCK_ERASED = "SELECT erased_at IS NOT NULL AS erased FROM farmer "
			+ "WHERE farmer_id = :farmerId AND collection_center_id = :scopeId FOR UPDATE";
	/** The personal fields of ADR-0015 D3, except the Portal credential, which stays with the login repository. */
	private static final String PSEUDONYMISE = "UPDATE farmer SET mobile_number = :mobileNumber, "
			+ "mobile_number_hash = :mobileNumberHash, contact_details = NULL, bank_name = NULL, "
			+ "bank_account_number = NULL, bank_account_holder_name = NULL, erased_at = :erasedAt "
			+ "WHERE farmer_id = :farmerId AND collection_center_id = :scopeId AND erased_at IS NULL";
	private static final String EXPORT = "SELECT farmer_id, mobile_number, phone_type, contact_details, "
			+ "consent_timestamp, bank_name, bank_account_number, bank_account_holder_name, erased_at FROM farmer "
			+ "WHERE farmer_id = :farmerId AND collection_center_id = :scopeId";
	private static final String UPDATE_CONTACT_DETAILS = "UPDATE farmer SET contact_details = :contactDetails "
			+ "WHERE farmer_id = :farmerId AND collection_center_id = :scopeId";

	private final JdbcClient jdbc;
	private final PiiProtector pii;
	private final MobileNumberIndex mobileIndex;
	private final RowMapper<FarmerListItem> listRow = (rs, n) -> new FarmerListItem(rs.getString("farmer_id"),
			mobile(rs), PhoneType.valueOf(rs.getString("phone_type")),
			rs.getBoolean("consent_signature_captured") && rs.getObject("consent_timestamp") != null,
			rs.getBoolean("bank_on_file"), rs.getObject("created_at", LocalDateTime.class));
	private final RowMapper<FarmerDetail> detailRow = (rs, n) -> {
		PhoneType phoneType = PhoneType.valueOf(rs.getString("phone_type"));
		LocalDateTime consentTimestamp = rs.getObject("consent_timestamp", LocalDateTime.class);
		boolean consent = rs.getBoolean("consent_signature_captured");
		return new FarmerDetail(rs.getString("farmer_id"), rs.getString("collection_center_id"), mobile(rs),
				phoneType, revealed(rs, "contact_details"), consent, consentTimestamp,
				consent && consentTimestamp != null, revealed(rs, "bank_name"),
				revealed(rs, "bank_account_holder_name"), rs.getBoolean("bank_on_file"),
				phoneType == PhoneType.SMARTPHONE);
	};
	private final RowMapper<FarmerProfile> profileRow = (rs, n) -> new FarmerProfile(mobile(rs),
			PhoneType.valueOf(rs.getString("phone_type")), revealed(rs, "contact_details"),
			rs.getBoolean("consent_signature_captured"), rs.getObject("consent_timestamp", LocalDateTime.class));
	private final RowMapper<Farmer> row = (rs, n) -> new Farmer(rs.getString("farmer_id"),
			rs.getString("collection_center_id"), mobile(rs), PhoneType.valueOf(rs.getString("phone_type")),
			rs.getBoolean("consent_signature_captured"), rs.getObject("consent_timestamp", LocalDateTime.class),
			rs.getObject("erased_at", LocalDateTime.class));

	public FarmerRepository(JdbcClient jdbc, PiiProtector pii, MobileNumberIndex mobileIndex) {
		this.jdbc = jdbc;
		this.pii = pii;
		this.mobileIndex = mobileIndex;
	}

	/** The plaintext mobile number of the current row, decrypted with the row's own Farmer id (ADR-0015 D1). */
	private String mobile(ResultSet rs) throws SQLException {
		return pii.reveal(rs.getString("farmer_id"), rs.getString("mobile_number"));
	}

	/** A protected text column of the current row, revealed with the row's own Farmer id; NULL stays NULL (D19). */
	private String revealed(ResultSet rs, String column) throws SQLException {
		String stored = rs.getString(column);
		return stored == null ? null : pii.reveal(rs.getString("farmer_id"), stored);
	}

	private String protectedText(String farmerId, String plaintext) {
		return plaintext == null ? null : pii.protect(farmerId, plaintext);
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
					.param("mobileNumber", pii.protect(farmerId, farmer.mobileNumber()))
					.param("mobileNumberHash", mobileIndex.hash(farmer.mobileNumber()))
					.param("phoneType", farmer.phoneType().name())
					.param("contactDetails", protectedText(farmerId, farmer.contactDetails())).update();
		}
		catch (DuplicateKeyException duplicate) {
			// 409 discloses that the number exists, possibly at another center; accepted, ADR-0006 D7. The unique
			// index is on the hash (ADR-0015 D1).
			throw new DuplicateMobileNumberException();
		}
		return new Farmer(farmerId, centerId, farmer.mobileNumber(), farmer.phoneType(), false, null);
	}

	/** Empty when the Farmer does not exist or is outside the scope; the two cases are indistinguishable. */
	public Optional<Farmer> findById(CallerScope scope, String farmerId) {
		return switch (scope) {
			case CenterScope center -> jdbc.sql(FIND_BY_CENTER).param("farmerId", farmerId)
					.param("scopeId", center.collectionCenterId()).query(row).optional();
			case FarmerScope farmer -> jdbc.sql(FIND_BY_FARMER).param("farmerId", farmerId)
					.param("scopeId", farmer.farmerId()).query(row).optional();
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
	 * @param bankName plaintext, protected here (ADR-0015 D19)
	 * @param protectedAccountNumber the output of BankAccountProtector.protect, never the plaintext
	 * @param holderName plaintext, protected here (ADR-0015 D19)
	 * @return the number of rows matched
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public int updateBankDetails(CallerScope scope, String farmerId, String bankName, String protectedAccountNumber,
			String holderName) {
		// TBD-16: plaintext length/format validation and key rotation are open; ADR-0006 D3
		return jdbc.sql(UPDATE_BANK_DETAILS).param("bankName", protectedText(farmerId, bankName))
				.param("accountNumber", protectedAccountNumber).param("holderName", protectedText(farmerId, holderName))
				.param("farmerId", farmerId).param("scopeId", centerId(scope)).update();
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
	 * One page of the caller's own center's Farmers. {@code search} is an optional, already validated mobile number
	 * (null for none), matched exactly through its hash (ADR-0015 D1); sort and order choose fixed SQL, never text
	 * from the caller.
	 *
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public Page<FarmerListItem> findPage(CallerScope scope, String search, FarmerSortField sort, SortDirection order,
			int page, int limit) {
		String centerId = centerId(scope);
		boolean searching = search != null && !search.isEmpty();
		String filter = searching ? SEARCH_EXACT : "";
		JdbcClient.StatementSpec rows = jdbc.sql(LIST_SELECT + filter + orderBy(sort, order) + PAGING)
				.param("scopeId", centerId).param("limit", limit).param("offset", (long) (page - 1) * limit);
		JdbcClient.StatementSpec count = jdbc.sql(LIST_COUNT + filter).param("scopeId", centerId);
		if (searching) {
			String hash = mobileIndex.hash(search);
			rows = rows.param("mobileNumberHash", hash);
			count = count.param("mobileNumberHash", hash);
		}
		List<FarmerListItem> items = rows.query(listRow).list();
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
		return jdbc.sql(DETAIL).param("farmerId", farmerId).param("scopeId", centerId(scope)).query(detailRow)
				.optional();
	}

	/**
	 * The calling Farmer's own profile. Empty when the Farmer no longer exists.
	 *
	 * @throws AccessDeniedException when the scope is not a FarmerScope
	 */
	public Optional<FarmerProfile> findProfile(CallerScope scope) {
		if (scope instanceof FarmerScope farmer) {
			return jdbc.sql(PROFILE).param("scopeId", farmer.farmerId()).query(profileRow).optional();
		}
		throw new AccessDeniedException("The profile is for a Farmer only");
	}

	/**
	 * Locks the Farmer row and says whether the Farmer was erased. Empty when the Farmer does not exist or is outside
	 * the caller's center; the two cases are indistinguishable (ADR-0005 G5).
	 *
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public Optional<Boolean> lockAndReadErased(CallerScope scope, String farmerId) {
		return jdbc.sql(LOCK_ERASED).param("farmerId", farmerId).param("scopeId", centerId(scope))
				.query((rs, n) -> rs.getBoolean("erased")).optional();
	}

	/**
	 * Erasure of a Farmer's personal fields (ADR-0015 D3, TBD-33 option (b)): the number becomes the given placeholder
	 * and its hash, the contact and bank fields become NULL, and {@code erased_at} is set. Matches only a Farmer of the
	 * caller's center who is not yet erased.
	 *
	 * @param protectedPlaceholder the output of PiiProtector.protect for the placeholder text
	 * @return the number of rows changed: 1, or 0 when the Farmer is missing, out of scope or already erased
	 * @throws AccessDeniedException when the scope is not a Collection Center scope
	 */
	public int pseudonymise(CallerScope scope, String farmerId, String protectedPlaceholder, String placeholderHash,
			LocalDateTime erasedAt) {
		return jdbc.sql(PSEUDONYMISE).param("mobileNumber", protectedPlaceholder)
				.param("mobileNumberHash", placeholderHash).param("erasedAt", erasedAt).param("farmerId", farmerId)
				.param("scopeId", centerId(scope)).update();
	}

	/**
	 * The profile fields of the ACCESS export (ADR-0015 D6). Package-private on purpose: it carries the stored account
	 * number, which only {@link FarmerExportReader} may reveal.
	 */
	Optional<FarmerExportRow> findExportRow(CallerScope scope, String farmerId) {
		return jdbc.sql(EXPORT).param("farmerId", farmerId).param("scopeId", centerId(scope)).query((rs, n) -> {
			return new FarmerExportRow(rs.getString("farmer_id"), mobile(rs),
					PhoneType.valueOf(rs.getString("phone_type")), revealed(rs, "contact_details"),
					rs.getObject("consent_timestamp", LocalDateTime.class), revealed(rs, "bank_name"),
					rs.getString("bank_account_number"), revealed(rs, "bank_account_holder_name"),
					rs.getObject("erased_at", LocalDateTime.class));
		}).optional();
	}

	/** Changes contact_details and nothing else. @return rows matched (see updateBankDetails) */
	public int updateContactDetails(CallerScope scope, String farmerId, String contactDetails) {
		return jdbc.sql(UPDATE_CONTACT_DETAILS).param("contactDetails", protectedText(farmerId, contactDetails))
				.param("farmerId", farmerId).param("scopeId", centerId(scope)).update();
	}

	private static String orderBy(FarmerSortField sort, SortDirection order) {
		return switch (sort) {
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
