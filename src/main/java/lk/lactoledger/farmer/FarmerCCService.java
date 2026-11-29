package lk.lactoledger.farmer;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

import lk.lactoledger.auth.CallerScope;
import lk.lactoledger.auth.PhoneType;
import lk.lactoledger.auth.RequiresCollectionCenterRole;
import lk.lactoledger.common.InvalidRequestException;
import lk.lactoledger.common.Page;
import lk.lactoledger.common.PageParams;
import lk.lactoledger.common.ResourceNotFoundException;
import lk.lactoledger.common.security.BankAccountProtector;
import lk.lactoledger.pdpa.FarmerAlreadyErasedException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Farmer registration and the consent gate (REQ-FUNC-FARMCC.1, .2, .7; REQ-FUNC-PDPA.2; ADR-0006 D1, D6, D7). Two
 * locks, as ADR-0005 G4 says: the role annotation here and the CallerScope check inside the repository.
 */
@Service
public class FarmerCCService {

	static final int MAX_MOBILE_NUMBER = 20;
	static final int MAX_CONTACT_DETAILS = 255;
	static final int MAX_BANK_NAME = 100;
	static final int MAX_ACCOUNT_NUMBER = 50;
	static final int MAX_HOLDER_NAME = 100;
	/**
	 * VARCHAR(255) holds "v1:" + base64(iv || ciphertext || tag) only up to 150 plaintext bytes; 50 characters can need
	 * 200 bytes in UTF-8, so the byte size is bounded as well (TBD-16: the plaintext rules are otherwise open).
	 */
	static final int MAX_ACCOUNT_NUMBER_BYTES = 150;
	static final int MASK_MIN_LENGTH = 8;
	static final int VISIBLE_TAIL = 4;

	private final FarmerRepository repository;
	private final Clock clock;
	private final BankAccountProtector protector;

	public FarmerCCService(FarmerRepository repository, Clock clock, BankAccountProtector protector) {
		this.repository = repository;
		this.clock = clock;
		this.protector = protector;
	}

	/**
	 * Registers a Farmer at the caller's own Collection Center, consent not yet captured. Input is trimmed; lengths
	 * are checked on the trimmed value, in characters as MySQL counts them.
	 *
	 * @throws MobileNumberRequiredException when the mobile number is null, empty or only whitespace
	 * @throws InvalidRequestException when phoneType is null, the mobile number is longer than 20 or the contact
	 *         details are longer than 255
	 * @throws DuplicateMobileNumberException when the mobile number is already registered
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional
	public Farmer registerFarmer(CallerScope scope, String mobileNumber, PhoneType phoneType, String contactDetails) {
		// The SRS defines no mobile number format (REQ-FUNC-FARMCC.7): only required, at most 20 characters, unique.
		String mobile = requiredMobile(mobileNumber);
		String contact = contactOrNull(contactDetails);
		requireValid(phoneType, mobile, contact);
		return repository.insert(scope, new NewFarmer(mobile, phoneType, contact));
	}

	private static String requiredMobile(String mobileNumber) {
		if (mobileNumber == null || mobileNumber.isBlank()) {
			throw new MobileNumberRequiredException();
		}
		return mobileNumber.strip();
	}

	private static String contactOrNull(String contactDetails) {
		return contactDetails == null || contactDetails.isBlank() ? null : contactDetails.strip();
	}

	private static void requireValid(PhoneType phoneType, String mobile, String contact) {
		if (phoneType == null || tooLong(mobile, MAX_MOBILE_NUMBER) || tooLong(contact, MAX_CONTACT_DETAILS)) {
			throw new InvalidRequestException();
		}
	}

	/**
	 * Records the physical-signature consent with the server clock (REQ-FUNC-FARMCC.2, REQ-FUNC-PDPA.2). First writer
	 * wins; a repeat call returns the stored record unchanged (idempotent).
	 *
	 * @throws ResourceNotFoundException when the Farmer is missing or belongs to another Collection Center
	 * @throws FarmerAlreadyErasedException when the Farmer was erased (ADR-0015 D20)
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional
	public Farmer recordConsent(CallerScope scope, String farmerId) {
		refuseErased(scope, farmerId);
		// DATETIME has no fractional seconds; truncate so the stored value equals the clock reading.
		LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
		repository.markConsentCaptured(scope, farmerId, now);
		// Zero rows changed means missing, out of scope or already captured; the re-read tells them apart.
		return repository.findById(scope, farmerId).orElseThrow(ResourceNotFoundException::new);
	}

	/**
	 * The consent gate. Epic 5 must call this before creating a Milk Intake Record (REQ-FUNC-FARMCC.2).
	 *
	 * @throws FarmerNotRegisteredException when the Farmer does not exist, belongs to another Collection Center or has
	 *         not completed consent; the three causes are indistinguishable
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional(readOnly = true)
	public RegisteredFarmer requireRegisteredFarmer(CallerScope scope, String farmerId) {
		// An erased Farmer (ADR-0015 D16) is refused like a Farmer without consent: no Intake, no SMS to the placeholder.
		Farmer farmer = repository.findById(scope, farmerId).filter(Farmer::registrationComplete)
				.filter(f -> !f.erased()).orElseThrow(FarmerNotRegisteredException::new);
		return new RegisteredFarmer(farmer.farmerId(), farmer.collectionCenterId(), farmer.mobileNumber());
	}

	/**
	 * Adds or replaces the bank details of a Farmer of the caller's center (REQ-FUNC-FARMCC.3). All three values are
	 * stripped and required; the account number is encrypted before it reaches the repository. Replacing is atomic;
	 * removing is not offered. Not gated on consent (open question for the project owner, ADR-0006 D3 addendum).
	 *
	 * @throws InvalidRequestException when a value is null, blank or too long
	 * @throws ResourceNotFoundException when the Farmer is missing or belongs to another Collection Center
	 * @throws FarmerAlreadyErasedException when the Farmer was erased (ADR-0015 D20)
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional
	public BankDetailsView addBankDetails(CallerScope scope, String farmerId, String bankName, String accountNumber,
			String accountHolderName) {
		String bank = requiredText(bankName, MAX_BANK_NAME);
		String account = requiredText(accountNumber, MAX_ACCOUNT_NUMBER);
		String holder = requiredText(accountHolderName, MAX_HOLDER_NAME);
		// No format rule for the account number: the SRS defines none (TBD-16).
		if (account.getBytes(StandardCharsets.UTF_8).length > MAX_ACCOUNT_NUMBER_BYTES) {
			throw new InvalidRequestException();
		}
		refuseErased(scope, farmerId);
		String stored = protector.protect(farmerId, account);
		if (repository.updateBankDetails(scope, farmerId, bank, stored, holder) == 0) {
			throw new ResourceNotFoundException();
		}
		return new BankDetailsView(farmerId, bank, mask(account), holder, true);
	}

	/**
	 * True only when bank account details are on file (Rule 5). A Farmer without them is eligible for Cash
	 * Disbursement only. Consumed by the Disbursement module (REQ-FUNC-DISB.2, Epic 8).
	 *
	 * @throws ResourceNotFoundException when the Farmer is missing or belongs to another Collection Center
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional(readOnly = true)
	public boolean isBankEligible(CallerScope scope, String farmerId) {
		return repository.findBankEligibility(scope, farmerId).orElseThrow(ResourceNotFoundException::new);
	}

	/**
	 * Changes the phone type (REQ-FUNC-FARMCC.4). Setting the same value is a successful no-op. Changing it never
	 * affects SMS Receipt eligibility (Rule 4) and neither issues nor clears Farmer Portal credentials (TBD-20 open).
	 *
	 * @throws InvalidRequestException when newType is null
	 * @throws ResourceNotFoundException when the Farmer is missing or belongs to another Collection Center
	 * @throws FarmerAlreadyErasedException when the Farmer was erased (ADR-0015 D20)
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional
	public PhoneTypeView updatePhoneType(CallerScope scope, String farmerId, PhoneType newType) {
		if (newType == null) {
			throw new InvalidRequestException();
		}
		refuseErased(scope, farmerId);
		// Zero rows means missing or out of scope when the driver counts matched rows; if it were configured to count
		// changed rows, a same-value update would also be 0, so the re-read keeps that case from becoming a 404.
		if (repository.updatePhoneType(scope, farmerId, newType) == 0 && repository.findById(scope, farmerId).isEmpty()) {
			throw new ResourceNotFoundException();
		}
		return new PhoneTypeView(farmerId, newType, newType == PhoneType.SMARTPHONE);
	}

	/**
	 * One page of the caller's own center's Farmers (REQ-NF-PERF-1.4, Appendix E.3). {@code search} is an optional
	 * mobile number (at most 20 characters after stripping), matched exactly after normalisation (ADR-0015 D1: the
	 * number is encrypted, so there is no prefix search); sort is createdAt (the only and default value), order is asc
	 * or desc (default).
	 *
	 * @throws InvalidRequestException when page, limit, search, sort or order is invalid
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional(readOnly = true)
	public Page<FarmerListItem> listFarmers(CallerScope scope, String search, String sort, String order, int page,
			int limit) {
		PageParams params = PageParams.of(page, limit);
		String number = search == null || search.isBlank() ? null : search.strip();
		if (tooLong(number, MAX_MOBILE_NUMBER)) {
			throw new InvalidRequestException();
		}
		return repository.findPage(scope, number, FarmerSortField.parse(sort), SortDirection.parse(order),
				params.page(), params.limit());
	}

	/** @throws ResourceNotFoundException when the Farmer is missing or belongs to another Collection Center */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional(readOnly = true)
	public FarmerDetail getFarmer(CallerScope scope, String farmerId) {
		return repository.findDetail(scope, farmerId).orElseThrow(ResourceNotFoundException::new);
	}

	/**
	 * Replaces the contact details of a Farmer of the caller's center; blank or null clears them (assumption from
	 * "profile management" in SRS 3.2, ADR-0006 addendum 4). Changes no other column.
	 *
	 * @throws InvalidRequestException when the value is longer than 255 characters
	 * @throws ResourceNotFoundException when the Farmer is missing or belongs to another Collection Center
	 * @throws FarmerAlreadyErasedException when the Farmer was erased (ADR-0015 D20)
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional
	public FarmerDetail updateContactDetails(CallerScope scope, String farmerId, String contactDetails) {
		String contact = contactDetails == null || contactDetails.isBlank() ? null : contactDetails.strip();
		if (tooLong(contact, MAX_CONTACT_DETAILS)) {
			throw new InvalidRequestException();
		}
		refuseErased(scope, farmerId);
		// As in updatePhoneType: zero rows may mean "unchanged", so the re-read decides between that and "not found".
		repository.updateContactDetails(scope, farmerId, contact);
		return repository.findDetail(scope, farmerId).orElseThrow(ResourceNotFoundException::new);
	}

	/**
	 * The one check for "this Farmer may still be changed or paid" (ADR-0015 D20): the Disbursement module calls it
	 * before it creates a Disbursement. It locks the Farmer row, so an erasure cannot slip in between the check and the
	 * write of the same transaction.
	 *
	 * @throws ResourceNotFoundException when the Farmer is missing or belongs to another Collection Center
	 * @throws FarmerAlreadyErasedException when the Farmer was erased
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional
	public void requireNotErased(CallerScope scope, String farmerId) {
		refuseErased(scope, farmerId);
	}

	/**
	 * Takes the Farmer row lock and nothing else: no erased check, no write (ADR-0015 D28). A transaction that is about to
	 * lock a Disbursement row calls it first, so the Farmer row is always locked before a Disbursement or Ledger row. The
	 * Farmer row is the one {@code LedgerService.lockLedger} locks.
	 *
	 * @throws ResourceNotFoundException when the Farmer is missing or belongs to another Collection Center
	 */
	// TBD-07: Staff and Admin identical until decided.
	@RequiresCollectionCenterRole
	@Transactional
	public void lockFarmer(CallerScope scope, String farmerId) {
		repository.lockAndReadErased(scope, farmerId).orElseThrow(ResourceNotFoundException::new);
	}

	private void refuseErased(CallerScope scope, String farmerId) {
		if (repository.lockAndReadErased(scope, farmerId).orElseThrow(ResourceNotFoundException::new)) {
			throw new FarmerAlreadyErasedException();
		}
	}

	/**
	 * Assumption, ADR-0006 D3 addendum: the last four characters when the number has at least eight, otherwise
	 * nothing of it. The fixed-width prefix does not reveal the length.
	 */
	static String mask(String accountNumber) {
		int length = accountNumber.codePointCount(0, accountNumber.length());
		if (length < MASK_MIN_LENGTH) {
			return "****";
		}
		return "****" + accountNumber.substring(accountNumber.offsetByCodePoints(0, length - VISIBLE_TAIL));
	}

	private static String requiredText(String value, int max) {
		if (value == null || value.isBlank()) {
			throw new InvalidRequestException();
		}
		String stripped = value.strip();
		if (tooLong(stripped, max)) {
			throw new InvalidRequestException();
		}
		return stripped;
	}

	private static boolean tooLong(String value, int max) {
		return value != null && value.codePointCount(0, value.length()) > max;
	}
}
