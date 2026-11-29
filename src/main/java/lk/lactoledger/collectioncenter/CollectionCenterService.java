package lk.lactoledger.collectioncenter;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import lk.lactoledger.auth.AdminOnlyActions;
import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.CallerScope.CenterScope;
import lk.lactoledger.auth.RequiresCollectionCenterAdmin;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.auth.StaffRole;
import lk.lactoledger.auth.UsernameLoginRequest;
import lk.lactoledger.auth.WithinBcryptLimit;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.Page;
import lk.lactoledger.common.PageParams;
import lk.lactoledger.common.ResourceNotFoundException;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creation of Collection Centers and of their Staff/Admin accounts (REQ-FUNC-FARMCC.5 and .6; ADR-0006 D5 and
 * addendum 2). Both actions are Admin-only (TBD-07, partly decided). Two locks, as ADR-0005 G4 says: the role
 * annotation here and the CallerScope check inside the repository.
 */
@Service
public class CollectionCenterService {

	static final int MAX_NAME = 150;
	static final int MAX_REGION = 100;
	/** Assumption, TBD-23: the SRS sets no password policy. */
	static final int MIN_PASSWORD_CHARACTERS = 8;

	private static final Pattern USERNAME = Pattern.compile(UsernameLoginRequest.USERNAME_PATTERN);

	private final CollectionCenterRepository centers;
	private final StaffAccountRepository staffAccounts;
	private final StaffDirectoryRepository directory;
	private final PasswordEncoder encoder;

	public CollectionCenterService(CollectionCenterRepository centers, StaffAccountRepository staffAccounts,
			StaffDirectoryRepository directory, PasswordEncoder encoder) {
		this.centers = centers;
		this.staffAccounts = staffAccounts;
		this.directory = directory;
		this.encoder = encoder;
	}

	/**
	 * Creates a Collection Center with a name and a region, nothing else (REQ-FUNC-FARMCC.5, .8). Duplicate names are
	 * allowed: Appendix B.2 has no unique constraint.
	 *
	 * @throws InvalidRequestException when the name (at most 150 characters) or region (at most 100) is blank or too long
	 */
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.CREATE_COLLECTION_CENTER)
	public CollectionCenter createCollectionCenter(CallerScope scope, String name, String region) {
		return centers.insert(scope, requiredText(name, MAX_NAME), requiredText(region, MAX_REGION));
	}

	/**
	 * Creates a Staff or Admin account at the caller's own Collection Center (REQ-FUNC-FARMCC.6). The password is hashed
	 * here, before the insert and with no transaction open, so the slow BCrypt hash never holds a database connection
	 * (ADR-0005, H4); hence no @Transactional.
	 *
	 * @throws ResourceNotFoundException when the path center is not the caller's own (indistinguishable from unknown)
	 * @throws InvalidRequestException when the username, password or role is invalid
	 * @throws DuplicateUsernameException when the username is already in use
	 */
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.CREATE_STAFF_ACCOUNT)
	public StaffAccountView createStaffAccount(CallerScope scope, String collectionCenterId, String username,
			String password, StaffRole role) {
		CenterScope center = requireCenterScope(scope);
		requireOwnCenter(center, collectionCenterId);
		requireValidAccount(username, password, role);
		String hash = encoder.encode(password);
		String staffId = staffAccounts.insert(scope, new NewStaffAccount(username, role, hash));
		return new StaffAccountView(staffId, username, role, center.collectionCenterId());
	}

	private static CenterScope requireCenterScope(CallerScope scope) {
		if (!(scope instanceof CenterScope center)) {
			throw new AccessDeniedException("Only a Collection Center caller may create a Staff/Admin account");
		}
		return center;
	}

	private static void requireOwnCenter(CenterScope center, String collectionCenterId) {
		if (collectionCenterId == null || !collectionCenterId.equals(center.collectionCenterId())) {
			throw new ResourceNotFoundException();
		}
	}

	private static void requireValidAccount(String username, String password, StaffRole role) {
		if (username == null || !USERNAME.matcher(username).matches() || !acceptablePassword(password) || role == null) {
			throw new InvalidRequestException();
		}
	}

	/**
	 * The Collection Centers visible to the caller: only the own center (REQ-FUNC-AUTH.3), so the total is 1.
	 *
	 * @throws InvalidRequestException when page or limit is invalid
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	public Page<CollectionCenter> listCollectionCenters(CallerScope scope, int page, int limit) {
		PageParams params = PageParams.of(page, limit);
		return centers.findPage(scope, params.page(), params.limit());
	}

	/** @throws ResourceNotFoundException when the id is not the caller's own center (indistinguishable from unknown) */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	public CollectionCenter getCollectionCenter(CallerScope scope, String collectionCenterId) {
		return centers.findById(scope, collectionCenterId).orElseThrow(ResourceNotFoundException::new);
	}

	/**
	 * Sets the Disbursement cadence of the caller's own center (REQ-FUNC-DISB.11, Rule 5; ADR-0013 D1). Existing
	 * Disbursements keep their own frequency_context. Order: own center (404), value present (400), update.
	 *
	 * @throws ResourceNotFoundException when the path center is not the caller's own (indistinguishable from unknown)
	 * @throws InvalidRequestException when the frequency is missing
	 */
	// TBD-07: Admin-only is an ASSUMPTION (SET_DISBURSEMENT_FREQUENCY).
	@RequiresCollectionCenterAdmin(action = AdminOnlyActions.SET_DISBURSEMENT_FREQUENCY)
	@Transactional
	public CollectionCenter setDisbursementFrequency(CallerScope scope, String collectionCenterId,
			DisbursementFrequency frequency) {
		requireOwnCenter(scope, collectionCenterId);
		if (frequency == null) {
			throw new InvalidRequestException();
		}
		centers.updateDisbursementFrequency(scope, frequency);
		return centers.findById(scope, collectionCenterId).orElseThrow(ResourceNotFoundException::new);
	}

	private static void requireOwnCenter(CallerScope scope, String collectionCenterId) {
		if (!(scope instanceof CenterScope center) || !center.collectionCenterId().equals(collectionCenterId)) {
			throw new ResourceNotFoundException();
		}
	}

	/**
	 * The Disbursement cadence of the caller's own center (REQ-FUNC-DISB.11, Rule 5). Read by the Disbursement service.
	 *
	 * @throws ResourceNotFoundException when the caller's center does not exist
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional(readOnly = true)
	public DisbursementFrequency findDisbursementFrequency(CallerScope scope) {
		return centers.findDisbursementFrequency(scope).orElseThrow(ResourceNotFoundException::new);
	}

	/**
	 * The Staff/Admin accounts of the caller's own center, by username. No hash or password is ever read.
	 *
	 * @throws ResourceNotFoundException when the path center is not the caller's own, before anything is read
	 * @throws InvalidRequestException when page or limit is invalid
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	public Page<StaffAccountView> listStaffAccounts(CallerScope scope, String collectionCenterId, int page, int limit) {
		if (!(scope instanceof CenterScope center) || collectionCenterId == null
				|| !collectionCenterId.equals(center.collectionCenterId())) {
			throw new ResourceNotFoundException();
		}
		PageParams params = PageParams.of(page, limit);
		return directory.findPage(scope, collectionCenterId, params.page(), params.limit());
	}

	/** At least 8 characters (assumption, TBD-23) and at most 72 UTF-8 bytes (BCrypt limit). */
	private static boolean acceptablePassword(String password) {
		return password != null && !password.isBlank()
				&& password.codePointCount(0, password.length()) >= MIN_PASSWORD_CHARACTERS
				&& password.getBytes(StandardCharsets.UTF_8).length <= WithinBcryptLimit.MAX_BYTES;
	}

	private static String requiredText(String value, int max) {
		if (value == null || value.isBlank()) {
			throw new InvalidRequestException();
		}
		String stripped = value.strip();
		if (stripped.codePointCount(0, stripped.length()) > max) {
			throw new InvalidRequestException();
		}
		return stripped;
	}
}
